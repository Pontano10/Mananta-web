package es.mananta.donativos;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.pdf.DocumentoPdf;
import es.mananta.comun.seguridad.LimitadorPeticiones;
import es.mananta.donativos.api.ConfiguracionDonativos;
import es.mananta.donativos.api.DatosConfiguracionDonativos;
import es.mananta.donativos.api.MedioDonativo;
import es.mananta.donativos.api.RegimenDonativos;
import es.mananta.donativos.api.ResumenCertificados;
import es.mananta.donativos.api.TipoDonativo;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.DatosEntidad;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.tesoreria.DonativosLibroService;

/**
 * Certificado anual de donativos (S41), por año natural: uno por donante con sus donativos vigentes del año, en PDF,
 * o todos en un ZIP. El texto depende del régimen que configure la entidad (art. 24 de la Ley 49/2002); si no está
 * acogida, sale un justificante sin mención fiscal. Cada descarga se audita y se limita por usuario.
 */
@Service
public class CertificadosService {

    static final int DESCARGAS_POR_MINUTO = 10;
    static final int MAX_DONANTES_ZIP = 2000;
    /** ZIP de certificados por minuto y entidad (cada uno puede llevar hasta 2.000 PDF). */
    static final int ZIPS_POR_MINUTO = 2;

    private final JdbcClient jdbc;
    private final DonantesService donantes;
    private final EntidadService entidades;
    private final ServicioFicheros ficheros;
    private final DonativosLibroService libro;
    private final LimitadorPeticiones limitador;
    private final Auditor auditor;

    CertificadosService(JdbcClient jdbc, DonantesService donantes, EntidadService entidades, ServicioFicheros ficheros,
            DonativosLibroService libro, LimitadorPeticiones limitador, Auditor auditor) {
        this.jdbc = jdbc;
        this.donantes = donantes;
        this.entidades = entidades;
        this.ficheros = ficheros;
        this.libro = libro;
        this.limitador = limitador;
        this.auditor = auditor;
    }

    /** Fichero generado para descargar. */
    public record Descarga(byte[] contenido, String nombre) {
    }

    // --- Configuración ----------------------------------------------------------------------------

    record Config(RegimenDonativos regimen, String destino, String localidad, String firmante, String cargo,
            String contactoNombre, String contactoTelefono, long version) {
    }

    Optional<Config> config(UUID entidad) {
        return jdbc.sql("""
                SELECT regimen, destino, localidad_firma, firmante_nombre, firmante_cargo, contacto_nombre,
                       contacto_telefono, version
                  FROM donativos_configuracion WHERE entidad_id = :e""")
                .param("e", entidad)
                .query((rs, n) -> new Config(RegimenDonativos.valueOf(rs.getString(1)), rs.getString(2),
                        rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7),
                        rs.getLong(8)))
                .optional();
    }

    @Transactional(readOnly = true)
    public ConfiguracionDonativos configuracion() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        boolean cif = tieneCif(entidad);
        return config(entidad)
                .map(c -> new ConfiguracionDonativos(c.regimen(), c.destino(), c.localidad(), c.firmante(), c.cargo(),
                        c.contactoNombre(), c.contactoTelefono(), cif, cif, c.version()))
                .orElseGet(() -> new ConfiguracionDonativos(null, TextosDonativos.texto("destino.defecto"), null, null,
                        null, null, null, cif, false, 0));
    }

    private boolean tieneCif(UUID entidad) {
        return entidades.detalle(entidad).map(e -> e.datos().cif() != null && !e.datos().cif().isBlank())
                .orElse(false);
    }

    @Transactional
    public ConfiguracionDonativos guardarConfiguracion(DatosConfiguracionDonativos datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Optional<Config> actual = config(entidad);
        long version = actual.map(Config::version).orElse(0L);
        if (datos.version() != version) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado esta configuración. Recarga la página y vuelve a intentarlo.");
        }
        int filas;
        if (actual.isEmpty()) {
            try {
                filas = jdbc.sql("""
                        INSERT INTO donativos_configuracion (entidad_id, regimen, destino, localidad_firma,
                               firmante_nombre, firmante_cargo, contacto_nombre, contacto_telefono)
                        VALUES (:e, :r, :d, :l, :f, :c, :cn, :ct)""")
                        .param("e", entidad).param("r", datos.regimen().name()).param("d", datos.destino().strip())
                        .param("l", datos.localidadFirma().strip()).param("f", datos.firmanteNombre().strip())
                        .param("c", datos.firmanteCargo().strip()).param("cn", opcional(datos.contactoNombre()))
                        .param("ct", opcional(datos.contactoTelefono())).update();
            } catch (DuplicateKeyException e) {
                filas = 0;
            }
        } else {
            filas = jdbc.sql("""
                    UPDATE donativos_configuracion SET regimen = :r, destino = :d, localidad_firma = :l,
                           firmante_nombre = :f, firmante_cargo = :c, contacto_nombre = :cn,
                           contacto_telefono = :ct, version = version + 1
                     WHERE entidad_id = :e AND version = :v""")
                    .param("e", entidad).param("r", datos.regimen().name()).param("d", datos.destino().strip())
                    .param("l", datos.localidadFirma().strip()).param("f", datos.firmanteNombre().strip())
                    .param("c", datos.firmanteCargo().strip()).param("cn", opcional(datos.contactoNombre()))
                    .param("ct", opcional(datos.contactoTelefono())).param("v", version).update();
        }
        if (filas == 0) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado esta configuración. Recarga la página y vuelve a intentarlo.");
        }
        auditor.registrar("donativos.configurar", "donativos_configuracion", entidad,
                Map.of("regimen", datos.regimen().name()));
        return configuracion();
    }

    private static String opcional(String valor) {
        return valor == null || valor.isBlank() ? null : valor.strip();
    }

    // --- Resumen del año ----------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public ResumenCertificados resumen(Integer anio) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        int elegido = anio == null ? libro.hoy().getYear() : anio;
        DonativosService.comprobarAnio(elegido);
        List<ResumenCertificados.Fila> filas = new ArrayList<>();
        for (Grupo g : grupos(entidad, elegido, null, Integer.MAX_VALUE)) {
            filas.add(new ResumenCertificados.Fila(g.donante(), g.nombre(), DonantesService.enmascarar(g.nif()),
                    g.donativos(), g.total()));
        }
        BigDecimal total = filas.stream().map(ResumenCertificados.Fila::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean configurada = config(entidad).isPresent() && tieneCif(entidad);
        return new ResumenCertificados(elegido, configurada, filas, total);
    }

    private record Grupo(UUID donante, String nombre, String nif, long donativos, BigDecimal total) {
    }

    private List<Grupo> grupos(UUID entidad, int anio, UUID donante, int limite) {
        return jdbc.sql("""
                SELECT d.id, d.nombre, d.apellido1, d.apellido2, d.nif_cifrado, count(*), SUM(x.importe)
                  FROM donativo x JOIN donante d ON d.entidad_id = x.entidad_id AND d.id = x.donante_id
                 WHERE x.entidad_id = :e AND x.estado = 'VIGENTE' AND x.fecha BETWEEN :ini AND :fin
                   AND (CAST(:d AS UUID) IS NULL OR d.id = :d)
                 GROUP BY d.id, d.nombre, d.apellido1, d.apellido2, d.nif_cifrado
                 ORDER BY lower(concat_ws(' ', d.nombre, d.apellido1, d.apellido2)), d.id
                 LIMIT :l""")
                .param("e", entidad).param("ini", LocalDate.of(anio, 1, 1)).param("fin", LocalDate.of(anio, 12, 31))
                .param("d", donante).param("l", limite)
                .query((rs, n) -> new Grupo(rs.getObject(1, UUID.class),
                        DonantesService.nombreCompleto(rs.getString(2), rs.getString(3), rs.getString(4)),
                        donantesNif(rs.getString(5)), rs.getLong(6), rs.getBigDecimal(7)))
                .list();
    }

    private String donantesNif(String cifrado) {
        return donantes.descifrar(cifrado);
    }

    // --- Certificados -----------------------------------------------------------------------------

    /** Certificado de un donante en un año. 404 si el donante no es de la entidad o no tiene donativos ese año. */
    @Transactional
    public Descarga certificado(int anio, UUID donanteId) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        DonativosService.comprobarAnio(anio);
        limitar();
        Preparado p = preparar(entidad);
        DonantesService.Donante donante = donantes.buscar(entidad, donanteId)
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        List<Linea> lineas = lineas(entidad, anio, donanteId);
        if (lineas.isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO, "Este donante no tiene donativos en ese año.");
        }
        byte[] pdf = generar(p, anio, donante, lineas, libro.hoy());
        auditor.registrar("donativos.certificado", "donante", donanteId, Map.of("anio", String.valueOf(anio)));
        return new Descarga(pdf, nombrePdf(anio, donante));
    }

    /** Todos los certificados de un año en un ZIP (un PDF por donante). */
    @Transactional
    public Descarga zip(int anio) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        DonativosService.comprobarAnio(anio);
        limitar();
        if (!limitador.permitir("donativos-zip:" + entidad, ZIPS_POR_MINUTO)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        Preparado p = preparar(entidad);
        List<Grupo> grupos = grupos(entidad, anio, null, MAX_DONANTES_ZIP + 1);
        if (grupos.isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO, "No hay donativos en ese año.");
        }
        if (grupos.size() > MAX_DONANTES_ZIP) {
            throw new ExcepcionNegocio(CodigoError.LIMITE_ALCANZADO,
                    "Hay demasiados donantes para un solo fichero. Descarga los certificados uno a uno.");
        }
        LocalDate hoy = libro.hoy();
        List<UUID> ids = grupos.stream().map(Grupo::donante).toList();
        Map<UUID, DonantesService.Donante> datos = donantes.buscarVarios(entidad, ids);
        Map<UUID, List<Linea>> todas = lineasDelAnio(entidad, anio);
        try (ByteArrayOutputStream salida = new ByteArrayOutputStream();
                ZipOutputStream zip = new ZipOutputStream(salida)) {
            Map<String, Integer> usados = new LinkedHashMap<>();
            for (Grupo g : grupos) {
                DonantesService.Donante donante = datos.get(g.donante());
                byte[] pdf = generar(p, anio, donante, todas.getOrDefault(g.donante(), List.of()), hoy);
                String nombre = nombrePdf(anio, donante);
                int veces = usados.merge(nombre, 1, Integer::sum);
                if (veces > 1) {
                    nombre = nombre.replace(".pdf", "-" + veces + ".pdf");
                }
                zip.putNextEntry(new ZipEntry(nombre));
                zip.write(pdf);
                zip.closeEntry();
            }
            zip.finish();
            auditor.registrar("donativos.certificados_zip", "donativos_configuracion", entidad,
                    Map.of("anio", String.valueOf(anio), "donantes", grupos.size()));
            return new Descarga(salida.toByteArray(), TextosDonativos.texto("nombre.zip", String.valueOf(anio)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void limitar() {
        UUID usuario = ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        if (!limitador.permitir("donativos-certificado:" + usuario, DESCARGAS_POR_MINUTO)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
    }

    private record Preparado(EntidadDetalle entidad, Config config, byte[] logo) {
    }

    private Preparado preparar(UUID entidad) {
        Config c = config(entidad).orElseThrow(() -> new ExcepcionNegocio(CodigoError.CONFIGURACION_INCOMPLETA));
        EntidadDetalle e = entidades.detalle(entidad).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        if (e.datos().cif() == null || e.datos().cif().isBlank()) {
            throw new ExcepcionNegocio(CodigoError.CONFIGURACION_INCOMPLETA,
                    "Falta el CIF de la entidad. Añádelo en Configuración antes de sacar certificados.");
        }
        return new Preparado(e, c, logo(e));
    }

    private record Linea(LocalDate fecha, TipoDonativo tipo, BigDecimal importe, MedioDonativo medio,
            String descripcion, String documento) {
    }

    /** Líneas de todos los donantes de un año en una sola consulta (para el ZIP). */
    private Map<UUID, List<Linea>> lineasDelAnio(UUID entidad, int anio) {
        Map<UUID, List<Linea>> porDonante = new java.util.HashMap<>();
        jdbc.sql("""
                SELECT donante_id, fecha, tipo, importe, medio, descripcion, documento FROM donativo
                 WHERE entidad_id = :e AND estado = 'VIGENTE' AND fecha BETWEEN :ini AND :fin
                 ORDER BY fecha, creado, id""")
                .param("e", entidad).param("ini", LocalDate.of(anio, 1, 1)).param("fin", LocalDate.of(anio, 12, 31))
                .query(rs -> {
                    porDonante.computeIfAbsent(rs.getObject("donante_id", UUID.class), k -> new java.util.ArrayList<>())
                            .add(linea(rs));
                });
        return porDonante;
    }

    private static Linea linea(java.sql.ResultSet rs) throws java.sql.SQLException {
        String medio = rs.getString("medio");
        return new Linea(rs.getObject("fecha", LocalDate.class), TipoDonativo.valueOf(rs.getString("tipo")),
                rs.getBigDecimal("importe"), medio == null ? null : MedioDonativo.valueOf(medio),
                rs.getString("descripcion"), rs.getString("documento"));
    }

    private List<Linea> lineas(UUID entidad, int anio, UUID donante) {
        return jdbc.sql("""
                SELECT fecha, tipo, importe, medio, descripcion, documento FROM donativo
                 WHERE entidad_id = :e AND donante_id = :d AND estado = 'VIGENTE' AND fecha BETWEEN :ini AND :fin
                 ORDER BY fecha, creado, id""")
                .param("e", entidad).param("d", donante).param("ini", LocalDate.of(anio, 1, 1))
                .param("fin", LocalDate.of(anio, 12, 31))
                .query((rs, n) -> linea(rs))
                .list();
    }

    private static String nombrePdf(int anio, DonantesService.Donante donante) {
        String base = java.text.Normalizer.normalize(donante.nombreCompleto(), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replaceAll("[^A-Za-z0-9]+", "-").replaceAll("(^-|-$)", "")
                .toLowerCase(TextosDonativos.ES);
        if (base.length() > 60) {
            base = base.substring(0, 60);
        }
        return TextosDonativos.texto("nombre.pdf", String.valueOf(anio), base.isEmpty() ? "donante" : base);
    }

    static byte[] generar(Preparado p, int anio, DonantesService.Donante donante, List<Linea> lineas, LocalDate hoy) {
        DatosEntidad e = p.entidad().datos();
        Config c = p.config();
        boolean acogida = c.regimen() != RegimenDonativos.NO_ACOGIDA;
        String textoAnio = String.valueOf(anio);
        DocumentoPdf.Membrete membrete = new DocumentoPdf.Membrete(e.nombre(),
                TextosDonativos.texto("membrete.cif", e.cif()), p.logo());
        List<DocumentoPdf.Bloque> bloques = new ArrayList<>();
        String domicilioEntidad = domicilio(e.direccion(), e.codigoPostal(), e.localidad());
        bloques.add(new DocumentoPdf.Texto(TextosDonativos.texto("intro", c.firmante(), c.cargo(), e.nombre(), e.cif(),
                domicilioEntidad == null ? "" : TextosDonativos.texto("intro.domicilio", domicilioEntidad))));
        bloques.add(new DocumentoPdf.Texto(TextosDonativos.texto("certifica")));
        bloques.add(new DocumentoPdf.Texto(TextosDonativos.texto("regimen." + c.regimen().name(), e.nombre())));
        bloques.add(new DocumentoPdf.Seccion(TextosDonativos.texto("seccion.donante")));
        List<DocumentoPdf.Dato> datos = new ArrayList<>();
        datos.add(new DocumentoPdf.Dato(TextosDonativos.texto("dato.nombre"), donante.nombreCompleto()));
        datos.add(new DocumentoPdf.Dato(TextosDonativos.texto("dato.nif"), donante.nif()));
        String domicilioDonante = domicilio(donante.domicilio(), donante.codigoPostal(), donante.localidad());
        if (domicilioDonante != null) {
            datos.add(new DocumentoPdf.Dato(TextosDonativos.texto("dato.domicilio"), domicilioDonante));
        }
        bloques.add(new DocumentoPdf.Datos(datos));
        bloques.add(new DocumentoPdf.Seccion(TextosDonativos.texto("seccion.donativos", textoAnio)));
        BigDecimal total = BigDecimal.ZERO;
        for (Linea l : lineas) {
            total = total.add(l.importe());
            String importe = TextosDonativos.importe(l.importe());
            if (l.tipo() == TipoDonativo.DINERARIO) {
                bloques.add(new DocumentoPdf.Texto(TextosDonativos.texto("linea.dinerario", TextosDonativos.fecha(l.fecha()),
                        TextosDonativos.texto("medio." + l.medio().name()), importe)));
            } else {
                bloques.add(new DocumentoPdf.Texto(TextosDonativos.texto("linea.especie", TextosDonativos.fecha(l.fecha()),
                        l.descripcion(), importe)));
                if (l.documento() != null) {
                    bloques.add(new DocumentoPdf.Texto(TextosDonativos.texto("linea.documento", l.documento())));
                }
            }
        }
        bloques.add(new DocumentoPdf.Datos(List.of(new DocumentoPdf.Dato(TextosDonativos.texto("dato.total"),
                TextosDonativos.texto("importe", TextosDonativos.importe(total))))));
        if (acogida) {
            bloques.add(new DocumentoPdf.Texto(TextosDonativos.texto("irrevocable")));
        }
        bloques.add(new DocumentoPdf.Texto(TextosDonativos.texto("destino", e.nombre(), c.destino())));
        bloques.add(new DocumentoPdf.Texto(TextosDonativos.texto("expide", c.localidad(), TextosDonativos.fechaLarga(hoy))));
        bloques.add(new DocumentoPdf.Firmas(List.of(c.firmante() + " · " + c.cargo())));
        String titulo = TextosDonativos.texto(acogida ? "titulo.certificado" : "titulo.justificante", textoAnio);
        return DocumentoPdf.generar(new DocumentoPdf.Documento(membrete, titulo, null, bloques,
                TextosDonativos.texto("pie", e.nombre()), TextosDonativos.texto("pagina")));
    }

    private static String domicilio(String direccion, String cp, String localidad) {
        String lugar = java.util.stream.Stream.of(cp, localidad).filter(x -> x != null && !x.isBlank())
                .collect(java.util.stream.Collectors.joining(" "));
        String completo = java.util.stream.Stream.of(direccion, lugar).filter(x -> x != null && !x.isBlank())
                .collect(java.util.stream.Collectors.joining(", "));
        return completo.isEmpty() ? null : completo;
    }

    private byte[] logo(EntidadDetalle entidad) {
        if (entidad.logoFicheroId() == null) {
            return null;
        }
        return ficheros.paraAdjuntar(entidad.logoFicheroId()).map(f -> {
            try (InputStream entrada = f.abrir().get()) {
                return entrada.readAllBytes();
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }).orElse(null);
    }
}
