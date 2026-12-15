package es.mananta.censo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.api.EstadoAccesoHermano;
import es.mananta.censo.api.ColumnaListado;
import es.mananta.censo.api.FiltroAcceso;
import es.mananta.censo.api.FiltroCenso;
import es.mananta.censo.api.FiltroEstado;
import es.mananta.censo.api.RecuentoCenso;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.pdf.EtiquetasPdf;
import es.mananta.comun.pdf.TablaPdf;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadResumen;

/**
 * Listado PDF y etiquetas del censo (S19), con los mismos filtros que la lista. Cada uno queda en la
 * auditoría {@code censo.exportar} con su formato. El PDF nunca lleva IBAN; el DNI solo si se elige su
 * columna.
 */
@Service
public class ListadosCensoService {

    /** Longitud máxima del título del listado. */
    public static final int MAXIMO_TITULO = 100;
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final ExportacionCensoService exportacion;
    private final HermanoService hermanos;
    private final EntidadService entidades;

    ListadosCensoService(ExportacionCensoService exportacion, HermanoService hermanos, EntidadService entidades) {
        this.exportacion = exportacion;
        this.hermanos = hermanos;
        this.entidades = entidades;
    }

    public static String nombreListado() {
        return "listado-" + LocalDate.now(MADRID) + ".pdf";
    }

    public static String nombreEtiquetas() {
        return "etiquetas-" + LocalDate.now(MADRID) + ".pdf";
    }

    /** Cuántos salen con el filtro, cuántos no tienen dirección y cuántas etiquetas saldrían. */
    @Transactional(readOnly = true)
    public RecuentoCenso recuento(FiltroCenso filtro, boolean porFamilia) {
        long total = hermanos.contar(filtro);
        if (total > ExportacionCensoService.MAXIMO_FILAS) {
            return new RecuentoCenso(total, null, null, ExportacionCensoService.MAXIMO_FILAS);
        }
        List<Hermano> lista = hermanos.paraExportar(filtro);
        long sinDireccion = lista.stream().filter(h -> !conDireccion(h)).count();
        return new RecuentoCenso(total, sinDireccion, (long) paraEtiquetas(lista, porFamilia).size(),
                ExportacionCensoService.MAXIMO_FILAS);
    }

    /**
     * Listado en tabla con las columnas elegidas (de 1 a 8, sin repetir), vertical hasta 5 y apaisado
     * desde 6. Sin título, «Listado de hermanos».
     */
    @Transactional
    public byte[] listado(FiltroCenso filtro, List<ColumnaListado> columnas, String titulo) {
        List<ColumnaListado> elegidas = columnas == null || columnas.isEmpty() ? ColumnaListado.POR_DEFECTO : columnas;
        if (elegidas.size() > ColumnaListado.MAXIMO || new HashSet<>(elegidas).size() != elegidas.size()) {
            throw ExcepcionNegocio.campoInvalido("columnas", "Elige entre 1 y 8 columnas, sin repetir ninguna.");
        }
        String tituloListado = titulo == null || titulo.isBlank() ? TextosCenso.texto("listado.tituloPorDefecto")
                : titulo.strip();
        if (tituloListado.length() > MAXIMO_TITULO) {
            throw ExcepcionNegocio.campoInvalido("titulo", "El título no puede pasar de 100 caracteres.");
        }
        ExportacionCensoService.Datos datos = exportacion.cargar(filtro, true);
        LocalDate hoy = LocalDate.now(MADRID);
        List<TablaPdf.Columna> columnasPdf = elegidas.stream()
                .map(c -> new TablaPdf.Columna(TextosCenso.texto("listado.columna." + c), c.peso()))
                .toList();
        List<List<String>> filas = new ArrayList<>(datos.lista().size());
        for (Hermano h : datos.lista()) {
            filas.add(elegidas.stream().map(c -> valor(c, h, datos, hoy)).toList());
        }
        byte[] pdf = TablaPdf.generar(
                new TablaPdf.Cabecera(nombreEntidad(), tituloListado, detalle(filtro, datos), TextosCenso.texto("pdf.pie")),
                columnasPdf, filas, elegidas.size() >= ColumnaListado.APAISADO_DESDE);
        exportacion.auditar(filtro, "PDF", datos.lista().size(), Map.of(
                "columnas", elegidas.stream().map(Enum::name).collect(Collectors.joining(","))));
        return pdf;
    }

    /**
     * Etiquetas para sobres de los hermanos con dirección, desde la posición {@code inicio} (1–24) de la
     * primera hoja. Con {@code porFamilia}, quien tiene pagador no lleva etiqueta si la lleva su pagador.
     */
    @Transactional
    public byte[] etiquetas(FiltroCenso filtro, int inicio, boolean porFamilia) {
        if (inicio < 1 || inicio > EtiquetasPdf.POR_HOJA) {
            throw ExcepcionNegocio.campoInvalido("inicio", "Elige una posición de la hoja entre 1 y 24.");
        }
        ExportacionCensoService.Datos datos = exportacion.cargar(filtro, true);
        List<Hermano> conEtiqueta = paraEtiquetas(datos.lista(), porFamilia);
        if (conEtiqueta.isEmpty()) {
            throw ExcepcionNegocio.campoInvalido("direccion",
                    "Ninguno de los hermanos que salen tiene dirección: no hay etiquetas que imprimir.");
        }
        List<List<String>> etiquetas = conEtiqueta.stream().map(ListadosCensoService::lineasEtiqueta).toList();
        byte[] pdf = EtiquetasPdf.generar(TextosCenso.texto("etiquetas.titulo"), etiquetas, inicio);
        long sinDireccion = datos.lista().stream().filter(h -> !conDireccion(h)).count();
        exportacion.auditar(filtro, "ETIQUETAS", conEtiqueta.size(),
                Map.of("inicio", inicio, "porFamilia", porFamilia, "sinDireccion", sinDireccion));
        return pdf;
    }

    /** Los que llevan etiqueta: con dirección y, por familia, sin pagador que ya lleve la suya. */
    static List<Hermano> paraEtiquetas(List<Hermano> lista, boolean porFamilia) {
        List<Hermano> conDireccion = lista.stream().filter(ListadosCensoService::conDireccion).toList();
        if (!porFamilia) {
            return conDireccion;
        }
        Set<UUID> conEtiqueta = conDireccion.stream().map(Hermano::getId).collect(Collectors.toSet());
        return conDireccion.stream()
                .filter(h -> h.getPagadorId() == null || !conEtiqueta.contains(h.getPagadorId()))
                .toList();
    }

    static boolean conDireccion(Hermano h) {
        return h.getDireccion() != null && !h.getDireccion().isBlank();
    }

    static List<String> lineasEtiqueta(Hermano h) {
        List<String> lineas = new ArrayList<>();
        lineas.add(ExportacionCensoService.nombre(h));
        lineas.add(h.getDireccion());
        String poblacion = String.join(" ", vacio(h.getCodigoPostal()), vacio(h.getLocalidad())).strip();
        if (!poblacion.isEmpty()) {
            lineas.add(poblacion);
        }
        String provincia = vacio(h.getProvincia()).strip();
        if (!provincia.isEmpty() && !provincia.equalsIgnoreCase(vacio(h.getLocalidad()).strip())) {
            lineas.add(provincia);
        }
        return lineas;
    }

    private static String valor(ColumnaListado columna, Hermano h, ExportacionCensoService.Datos datos, LocalDate hoy) {
        return switch (columna) {
            case NUMERO -> Integer.toString(h.getNumero());
            case NOMBRE -> apellidosYNombre(h);
            case DNI -> h.getDni();
            case FECHA_NACIMIENTO -> fecha(h.getFechaNacimiento());
            case EDAD -> h.getFechaNacimiento() == null ? null
                    : Integer.toString(Period.between(h.getFechaNacimiento(), hoy).getYears());
            case FECHA_ALTA -> fecha(h.getFechaAlta());
            case ANTIGUEDAD -> Integer.toString(
                    CalculoAntiguedad.antiguedad(h.getFechaAntiguedad(), h.getFechaBaja(), hoy).anios());
            case ESTADO -> TextosCenso.texto("valor.estado." + h.getEstado());
            case CATEGORIA -> datos.categorias().get(h.getCategoriaCuotaId());
            case TELEFONO -> h.getTelefono();
            case EMAIL -> h.getEmail();
            case DIRECCION -> direccion(h);
            case PAGADOR -> {
                Hermano pagador = datos.pagadores().get(h.getPagadorId());
                yield pagador == null ? null : pagador.getNumero() + " · " + ExportacionCensoService.nombre(pagador);
            }
            case ACCESO -> TextosCenso.texto("valor.acceso."
                    + datos.accesos().getOrDefault(h.getId(), EstadoAccesoHermano.SIN_ACCESO));
        };
    }

    private static String apellidosYNombre(Hermano h) {
        String apellidos = String.join(" ", h.getApellido1(), vacio(h.getApellido2())).strip();
        return apellidos + ", " + h.getNombre();
    }

    private static String direccion(Hermano h) {
        Set<String> partes = new LinkedHashSet<>();
        for (String parte : new String[] {h.getDireccion(),
                String.join(" ", vacio(h.getCodigoPostal()), vacio(h.getLocalidad())).strip(), h.getProvincia()}) {
            if (parte != null && !parte.isBlank()) {
                partes.add(parte.strip());
            }
        }
        return partes.isEmpty() ? null : String.join(", ", partes);
    }

    /** «Sacado el 15/12/2026 a las 19:30 · 42 hermanos · Estado: Alta · Edad: de 65 a 80 años · …». */
    private String detalle(FiltroCenso filtro, ExportacionCensoService.Datos datos) {
        LocalDateTime ahora = LocalDateTime.now(MADRID);
        List<String> partes = new ArrayList<>();
        partes.add(TextosCenso.texto("pdf.generado").formatted(ahora.format(FECHA), ahora.format(HORA)));
        partes.add(TextosCenso.texto("pdf.total").formatted(datos.lista().size()));
        if (!filtro.buscar().isEmpty()) {
            partes.add(TextosCenso.texto("filtro.busqueda"));
        }
        if (filtro.estado() != FiltroEstado.TODOS) {
            partes.add(TextosCenso.texto("filtro.estado." + filtro.estado()));
        }
        if (filtro.categoria() != null) {
            partes.add(TextosCenso.texto("filtro.categoria").formatted(
                    datos.categorias().getOrDefault(filtro.categoria(), "?")));
        }
        rango(partes, "filtro.antiguedad", filtro.antiguedadDesde(), filtro.antiguedadHasta());
        rango(partes, "filtro.edad", filtro.edadDesde(), filtro.edadHasta());
        if (filtro.acceso() != FiltroAcceso.TODOS) {
            partes.add(TextosCenso.texto("filtro.acceso." + filtro.acceso()));
        }
        return String.join(" · ", partes);
    }

    private static void rango(List<String> partes, String clave, Integer desde, Integer hasta) {
        if (desde != null && hasta != null) {
            partes.add(TextosCenso.texto(clave + ".entre").formatted(desde, hasta));
        } else if (desde != null) {
            partes.add(TextosCenso.texto(clave + ".desde").formatted(desde));
        } else if (hasta != null) {
            partes.add(TextosCenso.texto(clave + ".hasta").formatted(hasta));
        }
    }

    private String nombreEntidad() {
        UUID id = ContextoEntidad.entidadActivaObligatoria();
        return entidades.buscar(id).map(EntidadResumen::nombre).orElse("");
    }

    private static String fecha(LocalDate fecha) {
        return fecha == null ? null : fecha.format(FECHA);
    }

    private static String vacio(String texto) {
        return texto == null ? "" : texto;
    }
}
