package es.mananta.donativos;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.ContactosCensoService;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.LimitadorPeticiones;
import es.mananta.comun.validacion.Identificadores;
import es.mananta.donativos.api.DatosFicheroModelo182;
import es.mananta.donativos.api.NaturalezaDonante;
import es.mananta.donativos.api.RegimenDonativos;
import es.mananta.donativos.api.RevisionModelo182;
import es.mananta.donativos.api.TipoDeclaracion182;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.tesoreria.DonativosLibroService;

/**
 * Modelo 182 de la entidad activa (S42): revisión previa de un año natural (registros, errores y avisos) y fichero
 * para presentar en la Sede de la AEAT. El fichero lleva los NIF en claro: no se guarda (solo su huella en el
 * historial), se audita y se limita por usuario.
 */
@Service
public class Modelo182Service {

    static final int GENERACIONES_POR_MINUTO = 10;
    private static final int EDAD_REPRESENTANTE = 14;
    /** Lo más que cabe en el importe de un registro de tipo 2 (13 posiciones, 2 decimales). */
    static final BigDecimal IMPORTE_MAXIMO = new BigDecimal("99999999999.99");

    private final JdbcClient jdbc;
    private final DonantesService donantes;
    private final CertificadosService certificados;
    private final EntidadService entidades;
    private final ContactosCensoService censo;
    private final DonativosLibroService libro;
    private final LimitadorPeticiones limitador;
    private final Auditor auditor;

    Modelo182Service(JdbcClient jdbc, DonantesService donantes, CertificadosService certificados,
            EntidadService entidades, ContactosCensoService censo, DonativosLibroService libro,
            LimitadorPeticiones limitador, Auditor auditor) {
        this.jdbc = jdbc;
        this.donantes = donantes;
        this.certificados = certificados;
        this.entidades = entidades;
        this.censo = censo;
        this.libro = libro;
        this.limitador = limitador;
        this.auditor = auditor;
    }

    /** Códigos estables de errores y avisos (el frontend los traduce). */
    static final class Codigos {
        static final String SIN_REGIMEN = "sin_regimen";
        static final String NO_ACOGIDA = "no_acogida";
        static final String SIN_CIF = "sin_cif";
        static final String SIN_CONTACTO = "sin_contacto";
        static final String SIN_DONATIVOS = "sin_donativos";
        static final String SIN_CODIGO_POSTAL = "sin_codigo_postal";
        static final String PROVINCIA_NO_VALIDA = "provincia_no_valida";
        static final String NIF_NO_VALIDO = "nif_no_valido";
        static final String ANIO_EN_CURSO = "anio_en_curso";
        static final String MENOR_14 = "menor_14";
        static final String NATURALEZA_NIF = "naturaleza_nif";
        static final String YA_GENERADO = "ya_generado";
        static final String IMPORTE_EXCESIVO = "importe_excesivo";

        private Codigos() {
        }
    }

    /** Lo que sale de los datos de un año: base de la revisión y del fichero. */
    private record Calculo(int anio, RegimenDonativos regimen, String nifEntidad, String denominacion,
            String contactoNombre, String contactoTelefono, List<Donante182> donantes,
            List<RevisionModelo182.Incidencia> errores, List<RevisionModelo182.Incidencia> avisos) {
    }

    /** Un donante con lo que necesita el fichero (NIF en claro). */
    private record Donante182(UUID id, UUID hermanoId, NaturalezaDonante naturaleza, String nombre, String nombre182,
            String nif, String provincia, BigDecimal dinerario, BigDecimal especie, BigDecimal porcentaje,
            boolean recurrente) {
    }

    @Transactional(readOnly = true)
    public RevisionModelo182 revision(Integer anio) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        LocalDate hoy = libro.hoy();
        int elegido = anio == null ? hoy.getYear() - 1 : anio;
        comprobarAnio(elegido, hoy);
        Calculo c = calcular(entidad, elegido, hoy);
        List<RevisionModelo182.Generacion> historial = historial(entidad, elegido);
        List<RevisionModelo182.Incidencia> avisos = new ArrayList<>(c.avisos());
        if (!historial.isEmpty()) {
            avisos.add(new RevisionModelo182.Incidencia(Codigos.YA_GENERADO, null, null));
        }
        List<RevisionModelo182.Fila> filas = c.donantes().stream()
                .map(d -> new RevisionModelo182.Fila(d.id(), d.nombre(), DonantesService.enmascarar(d.nif()),
                        d.naturaleza(), d.provincia(), d.dinerario(), d.especie(), d.porcentaje(), d.recurrente()))
                .toList();
        BigDecimal dinerario = c.donantes().stream().map(Donante182::dinerario).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal especie = c.donantes().stream().map(Donante182::especie).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new RevisionModelo182(elegido, c.regimen(), c.nifEntidad(), c.denominacion(), filas, dinerario, especie,
                declarados(c).size(), c.errores(), avisos, c.errores().isEmpty(),
                justificantePropuesto(elegido, historial.size()), historial);
    }

    /** Fichero del modelo 182 de un año. 422 {@code modelo182_con_errores} si la revisión tiene errores. */
    @Transactional
    public CertificadosService.Descarga fichero(int anio, DatosFicheroModelo182 datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        UUID usuario = ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        LocalDate hoy = libro.hoy();
        comprobarAnio(anio, hoy);
        boolean sustitutiva = datos.tipo() == TipoDeclaracion182.SUSTITUTIVA;
        String anterior = sustitutiva ? datos.justificanteAnterior() : null;
        if (sustitutiva && anterior == null) {
            throw ExcepcionNegocio.campoInvalido("justificanteAnterior",
                    "Indica el justificante de la declaración que se sustituye.");
        }
        if (sustitutiva && anterior.equals(datos.justificante())) {
            throw ExcepcionNegocio.campoInvalido("justificanteAnterior",
                    "El justificante nuevo tiene que ser distinto del de la declaración que se sustituye.");
        }
        Integer otroAnio = jdbc.sql("""
                SELECT anio FROM modelo182_generacion WHERE entidad_id = :e AND justificante = :j AND anio <> :a
                 LIMIT 1""")
                .param("e", entidad).param("j", datos.justificante()).param("a", anio).query(Integer.class)
                .optional().orElse(null);
        if (otroAnio != null) {
            throw ExcepcionNegocio.campoInvalido("justificante",
                    "Ese justificante ya se usó para el modelo 182 de " + otroAnio + ".");
        }
        Calculo c = calcular(entidad, anio, hoy);
        if (!c.errores().isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.MODELO182_CON_ERRORES);
        }
        if (!limitador.permitir("donativos-modelo182:" + usuario, GENERACIONES_POR_MINUTO)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        List<FicheroModelo182.Declarado> registros = declarados(c);
        FicheroModelo182.Declarante declarante = new FicheroModelo182.Declarante(anio, c.nifEntidad(), c.denominacion(),
                c.contactoTelefono(), c.contactoNombre(), datos.justificante(), sustitutiva, anterior);
        byte[] contenido = FicheroModelo182.generar(declarante, registros);
        BigDecimal importe = registros.stream().map(FicheroModelo182.Declarado::importe)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        jdbc.sql("""
                INSERT INTO modelo182_generacion (id, entidad_id, anio, justificante, tipo, justificante_anterior,
                       registros, importe, sha256, generado_por)
                VALUES (:id, :e, :a, :j, :t, :ja, :r, :i, :h, :u)""")
                .param("id", UUID.randomUUID()).param("e", entidad).param("a", anio).param("j", datos.justificante())
                .param("t", datos.tipo().name()).param("ja", anterior).param("r", registros.size()).param("i", importe)
                .param("h", sha256(contenido)).param("u", usuario).update();
        auditor.registrar("donativos.modelo182", "donativos_configuracion", entidad,
                Map.of("anio", String.valueOf(anio), "justificante", datos.justificante(), "tipo", datos.tipo().name(),
                        "registros", registros.size()));
        return new CertificadosService.Descarga(contenido,
                TextosDonativos.texto("nombre.modelo182", String.valueOf(anio), datos.justificante()));
    }

    static void comprobarAnio(int anio, LocalDate hoy) {
        if (anio < FicheroModelo182.PRIMER_ANIO || anio > hoy.getYear()) {
            throw ExcepcionNegocio.campoInvalido("anio",
                    "El modelo 182 se genera para años desde 2024 hasta el actual.");
        }
    }

    // --- Cálculo ---------------------------------------------------------------------------------

    private Calculo calcular(UUID entidad, int anio, LocalDate hoy) {
        List<RevisionModelo182.Incidencia> errores = new ArrayList<>();
        List<RevisionModelo182.Incidencia> avisos = new ArrayList<>();
        Optional<CertificadosService.Config> config = certificados.config(entidad);
        RegimenDonativos regimen = config.map(CertificadosService.Config::regimen).orElse(null);
        if (regimen == null) {
            errores.add(general(Codigos.SIN_REGIMEN));
        } else if (regimen == RegimenDonativos.NO_ACOGIDA) {
            errores.add(general(Codigos.NO_ACOGIDA));
        }
        EntidadDetalle e = entidades.detalle(entidad).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        String cif = Identificadores.normalizar(e.datos().cif());
        if (cif == null || !Identificadores.esNifValido(cif)) {
            errores.add(general(Codigos.SIN_CIF));
        }
        String contacto = config.map(CertificadosService.Config::contactoNombre).orElse(null);
        String telefono = config.map(CertificadosService.Config::contactoTelefono).orElse(null);
        if (contacto == null || contacto.isBlank() || telefono == null) {
            errores.add(general(Codigos.SIN_CONTACTO));
        }
        if (anio == hoy.getYear()) {
            avisos.add(general(Codigos.ANIO_EN_CURSO));
        }
        List<Donante182> lista = donantes(entidad, anio);
        if (lista.isEmpty()) {
            errores.add(general(Codigos.SIN_DONATIVOS));
        }
        List<UUID> hermanos = lista.stream().map(Donante182::hermanoId).filter(Objects::nonNull).toList();
        Map<UUID, LocalDate> nacimientos = censo.fechasNacimiento(hermanos);
        LocalDate finAnio = LocalDate.of(anio, 12, 31);
        for (Donante182 d : lista) {
            if (!Identificadores.esNifValido(d.nif())) {
                errores.add(deDonante(Codigos.NIF_NO_VALIDO, d));
            } else if ((d.naturaleza() == NaturalezaDonante.FISICA) != Identificadores.esDniONieValido(d.nif())) {
                avisos.add(deDonante(Codigos.NATURALEZA_NIF, d));
            }
            if (d.provincia() == null) {
                errores.add(deDonante(Codigos.SIN_CODIGO_POSTAL, d));
            } else if (!provinciaValida(d.provincia())) {
                errores.add(deDonante(Codigos.PROVINCIA_NO_VALIDA, d));
            }
            if (d.dinerario().compareTo(IMPORTE_MAXIMO) > 0 || d.especie().compareTo(IMPORTE_MAXIMO) > 0) {
                errores.add(deDonante(Codigos.IMPORTE_EXCESIVO, d));
            }
            LocalDate nacimiento = d.hermanoId() == null ? null : nacimientos.get(d.hermanoId());
            if (nacimiento != null && Period.between(nacimiento, finAnio).getYears() < EDAD_REPRESENTANTE) {
                avisos.add(deDonante(Codigos.MENOR_14, d));
            }
        }
        return new Calculo(anio, regimen, cif, e.datos().nombre(), contacto, telefono, lista, errores, avisos);
    }

    static boolean provinciaValida(String provincia) {
        if (provincia == null || !provincia.matches("[0-9]{2}")) {
            return false;
        }
        int n = Integer.parseInt(provincia);
        return n >= 1 && n <= 52;
    }

    private static RevisionModelo182.Incidencia general(String codigo) {
        return new RevisionModelo182.Incidencia(codigo, null, null);
    }

    private static RevisionModelo182.Incidencia deDonante(String codigo, Donante182 d) {
        return new RevisionModelo182.Incidencia(codigo, d.id(), d.nombre());
    }

    /** Donantes con donativos vigentes en el año, con lo donado ese año y los dos anteriores (recurrencia). */
    private List<Donante182> donantes(UUID entidad, int anio) {
        return jdbc.sql("""
                SELECT d.id, d.hermano_id, d.naturaleza, d.nombre, d.apellido1, d.apellido2, d.nif_cifrado,
                       d.provincia,
                       SUM(CASE WHEN x.fecha >= :ini AND x.tipo = 'DINERARIO' THEN x.importe ELSE 0 END) AS dinerario,
                       SUM(CASE WHEN x.fecha >= :ini AND x.tipo = 'ESPECIE' THEN x.importe ELSE 0 END) AS especie,
                       SUM(CASE WHEN x.fecha BETWEEN :ini1 AND :fin1 THEN x.importe ELSE 0 END) AS anterior,
                       SUM(CASE WHEN x.fecha < :ini1 THEN x.importe ELSE 0 END) AS dos_antes
                  FROM donativo x JOIN donante d ON d.entidad_id = x.entidad_id AND d.id = x.donante_id
                 WHERE x.entidad_id = :e AND x.estado = 'VIGENTE' AND x.fecha BETWEEN :ini2 AND :fin
                 GROUP BY d.id, d.hermano_id, d.naturaleza, d.nombre, d.apellido1, d.apellido2, d.nif_cifrado,
                       d.provincia
                HAVING SUM(CASE WHEN x.fecha >= :ini THEN x.importe ELSE 0 END) > 0
                 ORDER BY lower(concat_ws(' ', d.nombre, d.apellido1, d.apellido2)), d.id""")
                .param("e", entidad).param("ini", LocalDate.of(anio, 1, 1)).param("fin", LocalDate.of(anio, 12, 31))
                .param("ini1", LocalDate.of(anio - 1, 1, 1)).param("fin1", LocalDate.of(anio - 1, 12, 31))
                .param("ini2", LocalDate.of(anio - 2, 1, 1))
                .query((rs, n) -> {
                    NaturalezaDonante naturaleza = NaturalezaDonante.valueOf(rs.getString("naturaleza"));
                    String nombre = rs.getString("nombre");
                    String apellido1 = rs.getString("apellido1");
                    String apellido2 = rs.getString("apellido2");
                    String provincia = rs.getString("provincia");
                    BigDecimal dinerario = rs.getBigDecimal("dinerario");
                    BigDecimal especie = rs.getBigDecimal("especie");
                    BigDecimal total = dinerario.add(especie);
                    boolean recurrente = FicheroModelo182.recurrente(total, rs.getBigDecimal("anterior"),
                            rs.getBigDecimal("dos_antes"));
                    String nombre182 = naturaleza == NaturalezaDonante.FISICA
                            ? DonantesService.nombreCompleto(apellido1, apellido2, nombre)
                            : nombre;
                    return new Donante182(rs.getObject("id", UUID.class), rs.getObject("hermano_id", UUID.class),
                            naturaleza, DonantesService.nombreCompleto(nombre, apellido1, apellido2), nombre182,
                            donantes.descifrar(rs.getString("nif_cifrado")),
                            provincia, dinerario, especie,
                            FicheroModelo182.porcentaje(naturaleza, total, recurrente), recurrente);
                })
                .list();
    }

    /** Registros de tipo 2: uno por donante y tipo (dinerario y en especie). */
    private static List<FicheroModelo182.Declarado> declarados(Calculo c) {
        List<FicheroModelo182.Declarado> registros = new ArrayList<>();
        for (Donante182 d : c.donantes()) {
            if (d.dinerario().signum() > 0) {
                registros.add(new FicheroModelo182.Declarado(d.nif(), d.nombre182(), d.provincia(), d.porcentaje(),
                        d.dinerario(), false, d.naturaleza(), d.recurrente()));
            }
            if (d.especie().signum() > 0) {
                registros.add(new FicheroModelo182.Declarado(d.nif(), d.nombre182(), d.provincia(), d.porcentaje(),
                        d.especie(), true, d.naturaleza(), d.recurrente()));
            }
        }
        return registros;
    }

    // --- Historial -------------------------------------------------------------------------------

    private List<RevisionModelo182.Generacion> historial(UUID entidad, int anio) {
        return jdbc.sql("""
                SELECT generado, justificante, tipo, justificante_anterior, registros, importe
                  FROM modelo182_generacion WHERE entidad_id = :e AND anio = :a ORDER BY generado DESC, id""")
                .param("e", entidad).param("a", anio)
                .query((rs, n) -> new RevisionModelo182.Generacion(
                        rs.getObject("generado", OffsetDateTime.class).toInstant(), rs.getString("justificante"),
                        TipoDeclaracion182.valueOf(rs.getString("tipo")), rs.getString("justificante_anterior"),
                        rs.getInt("registros"), rs.getBigDecimal("importe")))
                .list();
    }

    /** 182 + año + número de orden de 6 cifras (lo puede cambiar quien lo genera). */
    static String justificantePropuesto(int anio, int generados) {
        return "182" + anio + "%06d".formatted(generados + 1);
    }

    private static String sha256(byte[] contenido) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenido));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
