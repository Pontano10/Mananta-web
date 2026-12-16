package es.mananta.secretaria;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.text.Collator;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.unit.DataSize;

import es.mananta.calendario.api.TipoActoResumen;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ContenidoFichero;
import es.mananta.comun.ficheros.FicheroInfo;
import es.mananta.comun.ficheros.PoliticaFicheros;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.ficheros.TipoFichero;
import es.mananta.comun.html.SaneadorHtml;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.pdf.DocumentoPdf;
import es.mananta.comun.pdf.LibroPdf;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.secretaria.api.ActaDetalle;
import es.mananta.secretaria.api.ActaResumen;
import es.mananta.secretaria.api.Asistencia;
import es.mananta.secretaria.api.ConvocatoriaDetalle;
import es.mananta.secretaria.api.DatosActa;
import es.mananta.secretaria.api.DatosAprobacion;
import es.mananta.secretaria.api.DatosReunion;
import es.mananta.secretaria.api.DiligenciaVista;
import es.mananta.secretaria.api.EstadoActa;
import es.mananta.secretaria.api.EstadoConvocatoria;
import es.mananta.secretaria.api.PaginaActas;
import es.mananta.secretaria.api.PendienteActa;
import tools.jackson.databind.json.JsonMapper;

/**
 * Actas de las convocatorias celebradas (S25): redactar, aprobar (número, foto de los datos y PDF definitivo),
 * diligencias, borrar borradores, PDF y libro de actas del año. Un acta aprobada no cambia: lo impide este
 * servicio ({@code 409 acta_aprobada}) y un trigger en la base de datos.
 */
@Service
public class ActasService {

    static final PoliticaFicheros POLITICA = new PoliticaFicheros("actas", DataSize.ofMegabytes(20),
            Set.of(TipoFichero.PDF));
    static final int TAMANO_PAGINA = 50;
    static final int MAX_CUERPO = 200_000;
    static final int PDF_POR_MINUTO = 20;
    static final int LIBROS_POR_MINUTO = 5;
    private static final String RECURSO = "acta";

    private final ActaRepository actas;
    private final ActaDiligenciaRepository diligencias;
    private final ConvocatoriasService convocatorias;
    private final ConvocatoriaRepository repositorioConvocatorias;
    private final ConvocadoRepository convocados;
    private final EntidadService entidades;
    private final ServicioFicheros ficheros;
    private final JsonMapper json;
    private final Auditor auditor;

    ActasService(ActaRepository actas, ActaDiligenciaRepository diligencias, ConvocatoriasService convocatorias,
            ConvocatoriaRepository repositorioConvocatorias, ConvocadoRepository convocados, EntidadService entidades,
            ServicioFicheros ficheros, JsonMapper json, Auditor auditor) {
        this.actas = actas;
        this.diligencias = diligencias;
        this.convocatorias = convocatorias;
        this.repositorioConvocatorias = repositorioConvocatorias;
        this.convocados = convocados;
        this.entidades = entidades;
        this.ficheros = ficheros;
        this.json = json;
        this.auditor = auditor;
    }

    // --- Consulta --------------------------------------------------------------------------------

    /** Libro de actas: por año y estado (opcionales), de 50 en 50, de la más reciente a la más antigua. */
    @Transactional(readOnly = true)
    public PaginaActas listar(Integer anio, EstadoActa estado, int pagina) {
        ContextoEntidad.entidadActivaObligatoria();
        if (anio != null && (anio < 2000 || anio > 2100)) {
            throw ExcepcionNegocio.campoInvalido("anio", "El año no es válido.");
        }
        int desde = Math.max(pagina, 0);
        Pageable orden = PageRequest.of(desde, TAMANO_PAGINA, Sort.by(Sort.Order.desc("anio"),
                Sort.Order.desc("numero").nullsFirst(), Sort.Order.desc("creado"), Sort.Order.asc("id")));
        Page<Acta> resultado;
        if (anio == null && estado == null) {
            resultado = actas.findAll(orden);
        } else if (anio == null) {
            resultado = actas.findByEstado(estado, orden);
        } else if (estado == null) {
            resultado = actas.findByAnio(anio, orden);
        } else {
            resultado = actas.findByAnioAndEstado(anio, estado, orden);
        }
        Map<UUID, Convocatoria> deLasActas = convocatoriasDe(resultado.getContent());
        Map<UUID, TipoActoResumen> tipos = convocatorias.tipos();
        List<ActaResumen> elementos = resultado.getContent().stream().map(a -> {
            Convocatoria c = deLasActas.get(a.getConvocatoriaId());
            TipoActoResumen tipo = c == null ? null : tipos.get(c.getTipoActoId());
            LocalDate fecha = c == null ? null : c.getPrimera().atZone(ConvocatoriasService.MADRID).toLocalDate();
            return new ActaResumen(a.getId(), a.getConvocatoriaId(), a.getTitulo(), tipo == null ? null : tipo.nombre(),
                    fecha, a.getEstado(), a.getAnio(), a.getNumero(), a.getFechaAprobacion());
        }).toList();
        return new PaginaActas(elementos, desde, TAMANO_PAGINA, resultado.getTotalElements());
    }

    /** Convocatorias celebradas que aún no tienen acta, de la más reciente a la más antigua. */
    @Transactional(readOnly = true)
    public List<PendienteActa> pendientes() {
        ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, TipoActoResumen> tipos = convocatorias.tipos();
        return repositorioConvocatorias.celebradasSinActa().stream().map(c -> {
            TipoActoResumen tipo = tipos.get(c.getTipoActoId());
            return new PendienteActa(c.getId(), c.getTitulo(), tipo == null ? null : tipo.nombre(),
                    c.getPrimera().atZone(ConvocatoriasService.MADRID).toLocalDate());
        }).toList();
    }

    @Transactional(readOnly = true)
    public ActaDetalle detalle(UUID id) {
        return detalle(obligatoria(id));
    }

    /** Id del acta de una convocatoria, si la tiene (para el detalle de la convocatoria). */
    @Transactional(readOnly = true)
    public UUID deLaConvocatoria(UUID convocatoriaId) {
        return actas.findByConvocatoriaId(convocatoriaId).map(Acta::getId).orElse(null);
    }

    // --- Redacción -------------------------------------------------------------------------------

    /**
     * Crea el acta de una convocatoria celebrada, con un apartado por cada punto del orden del día. Sin
     * celebrar, {@code 409 estado_no_valido}; si ya la tiene, {@code 409 ya_tiene_acta}.
     */
    @Transactional
    public ActaDetalle crear(UUID convocatoriaId) {
        Convocatoria c = convocatorias.bloqueada(convocatoriaId);
        if (c.getEstado() != EstadoConvocatoria.CELEBRADA) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        if (actas.existsByConvocatoriaId(convocatoriaId)) {
            throw new ExcepcionNegocio(CodigoError.YA_TIENE_ACTA);
        }
        String titulo = TextosActas.texto("cuerpo.titulo", c.getTitulo());
        if (titulo.length() > 200) {
            titulo = titulo.substring(0, 200);
        }
        StringBuilder cuerpo = new StringBuilder();
        List<String> puntos = convocatorias.textosPuntos(convocatoriaId);
        for (int i = 0; i < puntos.size(); i++) {
            cuerpo.append("<h3>").append(i + 1).append(". ").append(escapar(puntos.get(i))).append("</h3><p></p>");
        }
        int anio = c.getPrimera().atZone(ConvocatoriasService.MADRID).getYear();
        Acta acta = actas.saveAndFlush(new Acta(convocatoriaId, anio, titulo,
                SaneadorHtml.sanear(cuerpo.toString()), ConvocatoriasService.quien()));
        auditor.registrar("acta.crear", RECURSO, acta.getId(), Map.of("convocatoria", convocatoriaId));
        return detalle(acta);
    }

    /** Guarda el borrador. Aprobada, {@code 409 acta_aprobada}; con una versión antigua, {@code 409 conflicto}. */
    @Transactional
    public ActaDetalle guardar(UUID id, DatosActa datos) {
        Acta acta = bloqueada(id);
        exigirBorrador(acta);
        if (acta.getVersion() != datos.version()) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado el acta mientras la editabas. Recarga para ver sus cambios.");
        }
        String cuerpo = SaneadorHtml.sanear(datos.cuerpo());
        if (cuerpo.length() > MAX_CUERPO) {
            throw ExcepcionNegocio.campoInvalido("cuerpo", "El texto del acta es demasiado largo.");
        }
        acta.cambiar(datos.titulo().strip(), cuerpo, datos.incluirAsistentes(), ConvocatoriasService.quien());
        acta = actas.saveAndFlush(acta);
        auditor.registrar("acta.editar", RECURSO, id, Map.of());
        return detalle(acta);
    }

    /**
     * Aprueba el acta: le da el siguiente número del año de la reunión, congela los datos de la reunión y
     * guarda el PDF definitivo. Desde entonces no cambia.
     */
    @Transactional
    public ActaDetalle aprobar(UUID id, DatosAprobacion datos) {
        Acta acta = bloqueada(id);
        exigirBorrador(acta);
        if (SaneadorHtml.textoPlano(acta.getCuerpo()).isBlank()) {
            throw ExcepcionNegocio.campoInvalido("cuerpo", "Escribe el acta antes de aprobarla.");
        }
        Convocatoria c = convocatorias.obligatoria(acta.getConvocatoriaId());
        LocalDate reunion = c.getPrimera().atZone(ConvocatoriasService.MADRID).toLocalDate();
        if (datos.fecha().isAfter(ConvocatoriasService.hoy())) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La fecha de aprobación no puede ser futura.");
        }
        if (datos.fecha().isBefore(reunion)) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La fecha de aprobación no puede ser anterior a la reunión.");
        }
        String aprobadaEn = datos.aprobadaEn() == null || datos.aprobadaEn().isBlank() ? null
                : datos.aprobadaEn().strip();
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        actas.cerrojoNumeracion(entidad + ":" + acta.getAnio());
        int numero = actas.ultimoNumero(acta.getAnio()) + 1;
        EntidadDetalle datosEntidad = entidad();
        DatosReunion reunionCongelada = reunion(c, datosEntidad, acta.isIncluirAsistentes());
        byte[] pdf = PdfActa.generar(new PdfActa.Contenido(acta.getTitulo(), acta.getCuerpo(), reunionCongelada, numero,
                acta.getAnio(), datos.fecha(), aprobadaEn, List.of(), logo(datosEntidad)));
        FicheroInfo fichero = guardarPdf(pdf, numero, acta.getAnio());
        acta.aprobar(numero, datos.fecha(), aprobadaEn, json.writeValueAsString(reunionCongelada), fichero.id(),
                fichero.sha256(), ConvocatoriasService.quien());
        acta = actas.saveAndFlush(acta);
        auditor.registrar("acta.aprobar", RECURSO, id, Map.of("numero", numero + "/" + acta.getAnio(),
                "huella", fichero.sha256()));
        return detalle(acta);
    }

    /** Añade una diligencia a un acta aprobada y regenera su PDF definitivo (la huella anterior queda auditada). */
    @Transactional
    public ActaDetalle anadirDiligencia(UUID id, String texto) {
        Acta acta = bloqueada(id);
        if (!acta.aprobada()) {
            throw new ExcepcionNegocio(CodigoError.ESTADO_NO_VALIDO);
        }
        String limpio = texto.strip();
        diligencias.saveAndFlush(new ActaDiligencia(id, limpio, ConvocatoriasService.quien()));
        String anterior = acta.getPdfHuella();
        byte[] pdf = PdfActa.generar(contenidoAprobada(acta));
        FicheroInfo fichero = guardarPdf(pdf, acta.getNumero(), acta.getAnio());
        acta.cambiarPdf(fichero.id(), fichero.sha256(), ConvocatoriasService.quien());
        acta = actas.saveAndFlush(acta);
        auditor.registrar("acta.diligencia", RECURSO, id, Map.of("huellaAnterior", anterior, "huella", fichero.sha256()));
        return detalle(acta);
    }

    /** Borra un borrador. Aprobada, {@code 409 acta_aprobada}. */
    @Transactional
    public void borrar(UUID id) {
        Acta acta = bloqueada(id);
        exigirBorrador(acta);
        actas.delete(acta);
        actas.flush();
        auditor.registrar("acta.borrar", RECURSO, id, Map.of());
    }

    // --- PDF -------------------------------------------------------------------------------------

    /** PDF del acta: el definitivo guardado si está aprobada; si no, uno al momento con la marca «BORRADOR». */
    @Transactional
    public ContenidoFichero pdf(UUID id) {
        Acta acta = obligatoria(id);
        limitar("acta.descargar", PDF_POR_MINUTO, id);
        auditor.registrar("acta.descargar", RECURSO, id, Map.of("definitiva", acta.aprobada()));
        if (acta.aprobada()) {
            return ficheros.abrir(POLITICA, acta.getPdfFicheroId());
        }
        Convocatoria c = convocatorias.obligatoria(acta.getConvocatoriaId());
        EntidadDetalle datosEntidad = entidad();
        byte[] pdf = PdfActa.generar(new PdfActa.Contenido(acta.getTitulo(), acta.getCuerpo(),
                reunion(c, datosEntidad, acta.isIncluirAsistentes()), null, acta.getAnio(), null, null, List.of(),
                logo(datosEntidad)));
        return enMemoria(pdf, TextosActas.texto("nombre.borrador"));
    }

    /**
     * Título con el que un acta aprobada va en un envío (S26): «Acta n.º 3/2026 · título». {@code 404} si no
     * es de la entidad; {@code 422 acta_no_aprobada} si es un borrador.
     */
    @Transactional(readOnly = true)
    public String tituloParaEnvio(UUID id) {
        Acta acta = obligatoria(id);
        if (!acta.aprobada()) {
            throw new ExcepcionNegocio(CodigoError.ACTA_NO_APROBADA);
        }
        return TextosActas.texto("titulo.envio", String.valueOf(acta.getNumero()), String.valueOf(acta.getAnio()),
                acta.getTitulo());
    }

    /** PDF definitivo vigente (con sus diligencias) para un enlace de envío (S26); vacío si ya no se puede servir. */
    @Transactional
    java.util.Optional<ContenidoFichero> pdfParaEnlace(UUID id) {
        return actas.findById(id).filter(Acta::aprobada).map(acta -> {
            auditor.registrar("acta.descargar", RECURSO, id, Map.of("definitiva", true, "origen", "ENLACE"));
            return ficheros.abrir(POLITICA, acta.getPdfFicheroId());
        });
    }

    /** Libro de actas de un año: portada con índice y los PDF definitivos de las actas aprobadas, por número. */
    @Transactional
    public ContenidoFichero libro(int anio) {
        ContextoEntidad.entidadActivaObligatoria();
        if (anio < 2000 || anio > 2100) {
            throw ExcepcionNegocio.campoInvalido("anio", "El año no es válido.");
        }
        List<Acta> aprobadas = actas.findByAnioAndEstadoOrderByNumero(anio, EstadoActa.APROBADA);
        if (aprobadas.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("anio", "No hay actas aprobadas de ese año.");
        }
        limitar("acta.libro", LIBROS_POR_MINUTO, null);
        Map<UUID, Convocatoria> deLasActas = convocatoriasDe(aprobadas);
        Map<UUID, TipoActoResumen> tipos = convocatorias.tipos();
        List<LibroPdf.Entrada> entradas = new ArrayList<>();
        for (Acta acta : aprobadas) {
            Convocatoria c = deLasActas.get(acta.getConvocatoriaId());
            TipoActoResumen tipo = tipos.get(c.getTipoActoId());
            String texto = TextosActas.texto("libro.textoEntrada", String.valueOf(acta.getNumero()),
                    String.valueOf(anio), TextosActas.fechaCorta(c.getPrimera().atZone(ConvocatoriasService.MADRID)
                            .toLocalDate()), tipo == null ? c.getTitulo() : tipo.nombre());
            entradas.add(new LibroPdf.Entrada(texto, leer(acta.getPdfFicheroId())));
        }
        EntidadDetalle datosEntidad = entidad();
        String cif = datosEntidad.datos().cif();
        byte[] libro = LibroPdf.generar(new DocumentoPdf.Membrete(datosEntidad.datos().nombre(),
                cif == null || cif.isBlank() ? null : TextosActas.texto("membrete.cif", cif), logo(datosEntidad)),
                TextosActas.texto("libro.titulo", String.valueOf(anio)),
                TextosActas.texto("libro.detalle", String.valueOf(anio), String.valueOf(aprobadas.size())),
                TextosActas.texto("libro.entrada"), TextosActas.texto("pagina"), entradas);
        auditor.registrar("acta.libro", RECURSO, null, Map.of("anio", anio, "actas", aprobadas.size()));
        return enMemoria(libro, TextosActas.texto("nombre.libro", String.valueOf(anio)));
    }

    // --- Apoyo -----------------------------------------------------------------------------------

    private ActaDetalle detalle(Acta acta) {
        DatosReunion reunion;
        if (acta.aprobada()) {
            reunion = json.readValue(acta.getDatosReunion(), DatosReunion.class);
        } else {
            reunion = reunion(convocatorias.obligatoria(acta.getConvocatoriaId()), entidad(), acta.isIncluirAsistentes());
        }
        List<DiligenciaVista> lista = diligencias.findByActaIdOrderByCreado(acta.getId()).stream()
                .map(d -> new DiligenciaVista(d.getId(), d.getTexto(), d.getCreado())).toList();
        return new ActaDetalle(acta.getId(), acta.getConvocatoriaId(), acta.getTitulo(), acta.getCuerpo(),
                acta.isIncluirAsistentes(), acta.getEstado(), acta.getAnio(), acta.getNumero(), acta.getFechaAprobacion(),
                acta.getAprobadaEn(), acta.getAprobadaMomento(), acta.getPdfHuella(), reunion, lista, acta.getVersion(),
                acta.getCreado(), acta.getActualizado());
    }

    /** Datos de la reunión al momento: de la convocatoria, su asistencia y la entidad. */
    private DatosReunion reunion(Convocatoria c, EntidadDetalle entidad, boolean conNombres) {
        ConvocatoriaDetalle d = convocatorias.detalle(c);
        List<String> presentes = new ArrayList<>();
        List<String> excusados = new ArrayList<>();
        if (conNombres) {
            for (Convocado v : convocados.deLaConvocatoria(c.getId())) {
                if (v.getAsistencia() == Asistencia.PRESENTE) {
                    presentes.add(v.getNombre());
                } else if (v.getAsistencia() == Asistencia.EXCUSADO) {
                    excusados.add(v.getNombre());
                }
            }
            Collator orden = Collator.getInstance(TextosActas.ES);
            presentes.sort(orden);
            excusados.sort(orden);
        }
        ZonedDateTime primera = c.getPrimera().atZone(ConvocatoriasService.MADRID);
        return new DatosReunion(entidad.datos().nombre(), entidad.datos().cif(), entidad.tipo(),
                d.tipoActo() == null ? null : d.tipoActo().nombre(), c.getTitulo(), primera.toLocalDate(),
                primera.toLocalTime(), ConvocatoriasService.horaSegunda(c), c.getLugar(), d.puntos(),
                d.quorum().convocados(), d.quorum().presentes(), d.quorum().excusados(),
                c.getEstado() == EstadoConvocatoria.CELEBRADA ? d.quorum().resultado() : null,
                List.copyOf(presentes), List.copyOf(excusados));
    }

    private PdfActa.Contenido contenidoAprobada(Acta acta) {
        DatosReunion reunion = json.readValue(acta.getDatosReunion(), DatosReunion.class);
        List<PdfActa.Diligencia> lista = diligencias.findByActaIdOrderByCreado(acta.getId()).stream()
                .map(d -> new PdfActa.Diligencia(d.getCreado(), d.getTexto())).toList();
        return new PdfActa.Contenido(acta.getTitulo(), acta.getCuerpo(), reunion, acta.getNumero(), acta.getAnio(),
                acta.getFechaAprobacion(), acta.getAprobadaEn(), lista, logo(entidad()));
    }

    private EntidadDetalle entidad() {
        return entidades.detalle(ContextoEntidad.entidadActivaObligatoria())
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    /** Contenido del logotipo de la entidad, o {@code null} si no tiene o no se puede leer. */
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

    private byte[] leer(UUID ficheroId) {
        return ficheros.paraAdjuntar(ficheroId).map(f -> {
            try (InputStream entrada = f.abrir().get()) {
                return entrada.readAllBytes();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }).orElseThrow(() -> new IllegalStateException("Falta el PDF de un acta aprobada"));
    }

    private FicheroInfo guardarPdf(byte[] pdf, int numero, int anio) {
        return ficheros.guardar(POLITICA, TextosActas.texto("nombre.aprobada", String.valueOf(numero),
                String.valueOf(anio)), new ByteArrayInputStream(pdf));
    }

    private static ContenidoFichero enMemoria(byte[] pdf, String nombre) {
        FicheroInfo info = new FicheroInfo(null, POLITICA.modulo(), nombre, TipoFichero.PDF.tipoMime(), pdf.length,
                sha256(pdf), Instant.now());
        return new ContenidoFichero(info, new ByteArrayInputStream(pdf));
    }

    static String sha256(byte[] contenido) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenido));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void limitar(String accion, int maximo, UUID id) {
        if (auditor.contarRecientes(accion, Duration.ofMinutes(1)) >= maximo) {
            auditor.registrarDenegado(accion, RECURSO, id, Map.of("motivo", "limite_por_minuto"));
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
    }

    private Map<UUID, Convocatoria> convocatoriasDe(List<Acta> lista) {
        if (lista.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = lista.stream().map(Acta::getConvocatoriaId).toList();
        Map<UUID, Convocatoria> resultado = new java.util.HashMap<>();
        repositorioConvocatorias.findByIdIn(ids).forEach(c -> resultado.put(c.getId(), c));
        return resultado;
    }

    private static void exigirBorrador(Acta acta) {
        if (acta.aprobada()) {
            throw new ExcepcionNegocio(CodigoError.ACTA_APROBADA);
        }
    }

    private Acta obligatoria(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return actas.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private Acta bloqueada(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return actas.bloquear(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static String escapar(String texto) {
        return texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
