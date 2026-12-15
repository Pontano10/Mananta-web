package es.mananta.censo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.UsuariosEntidadService;
import es.mananta.acceso.api.EstadoAccesoHermano;
import es.mananta.censo.api.EstadoMandato;
import es.mananta.censo.api.FiltroCenso;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Exportación del censo a Excel (S18) con los mismos filtros que la lista. Lleva lo que la ficha enseña con
 * {@code CENSO:VER}; la cuenta, siempre enmascarada (D-S18-3). Solo escribe celdas de texto, número o fecha,
 * nunca fórmulas. Cada exportación queda en la auditoría con los filtros (sin el texto buscado, que puede
 * ser un DNI) y el número de filas.
 */
@Service
public class ExportacionCensoService {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final int LOTE = 1_000;
    private static final String FORMATO_FECHA = "dd/mm/yyyy";

    private final HermanoService servicioHermanos;
    private final HermanoRepository hermanos;
    private final CategoriaCuotaRepository categorias;
    private final MandatoSepaRepository mandatos;
    private final UsuariosEntidadService accesos;
    private final Auditor auditor;

    ExportacionCensoService(HermanoService servicioHermanos, HermanoRepository hermanos,
            CategoriaCuotaRepository categorias, MandatoSepaRepository mandatos, UsuariosEntidadService accesos,
            Auditor auditor) {
        this.servicioHermanos = servicioHermanos;
        this.hermanos = hermanos;
        this.categorias = categorias;
        this.mandatos = mandatos;
        this.accesos = accesos;
        this.auditor = auditor;
    }

    /** Nombre del fichero que se descarga. */
    public static String nombreFichero() {
        return "censo-" + LocalDate.now(MADRID) + ".xlsx";
    }

    /** Máximo de fichas por exportación (S19). */
    static final int MAXIMO_FILAS = 5_000;
    /** Exportaciones por minuto y persona (S19). */
    static final int EXPORTACIONES_POR_MINUTO = 10;
    static final String ACCION = "censo.exportar";

    /** Excel con los filtros de la lista (S18, S19). Queda auditado. */
    @Transactional
    public byte[] exportar(FiltroCenso filtro) {
        Datos datos = cargar(filtro, false);
        byte[] fichero = escribir(datos.lista(), datos.categorias(), datos.pagadores(), datos.vigentes(), datos.accesos());
        auditar(filtro, "EXCEL", datos.lista().size(), Map.of());
        return fichero;
    }

    /** Lo que hace falta para escribir cualquier formato. */
    record Datos(List<Hermano> lista, Map<UUID, String> categorias, Map<UUID, Hermano> pagadores,
            Map<UUID, MandatoSepa> vigentes, Map<UUID, EstadoAccesoHermano> accesos) {
    }

    /**
     * Comprueba el límite de peticiones y de filas y carga las fichas del filtro con sus datos
     * relacionados. {@code 429} si se pasa del límite por minuto; {@code 422 demasiadas_filas} si son más
     * de 5.000; con {@code exigirFilas}, {@code 422 listado_vacio} si no hay ninguna.
     */
    Datos cargar(FiltroCenso filtro, boolean exigirFilas) {
        ContextoEntidad.entidadActivaObligatoria();
        filtro.validado();
        if (auditor.contarRecientes(ACCION, Duration.ofMinutes(1)) >= EXPORTACIONES_POR_MINUTO) {
            auditor.registrarDenegado(ACCION, "censo", null, Map.of("motivo", "limite_por_minuto"));
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        long total = servicioHermanos.contar(filtro);
        if (total > MAXIMO_FILAS) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_FILAS,
                    "Salen más de 5.000 hermanos. Afina los filtros para sacar menos de una vez.");
        }
        if (exigirFilas && total == 0) {
            throw new ExcepcionNegocio(CodigoError.LISTADO_VACIO);
        }
        List<Hermano> lista = servicioHermanos.paraExportar(filtro);
        List<UUID> ids = lista.stream().map(Hermano::getId).toList();
        Map<UUID, String> nombresCategoria = new HashMap<>();
        categorias.findAll().forEach(c -> nombresCategoria.put(c.getId(), c.getNombre()));
        Map<UUID, Hermano> pagadores = new HashMap<>();
        Map<UUID, MandatoSepa> vigentes = new HashMap<>();
        Map<UUID, EstadoAccesoHermano> estadosAcceso = new HashMap<>();
        List<UUID> idsPagador = lista.stream().map(Hermano::getPagadorId).filter(Objects::nonNull).distinct().toList();
        for (List<UUID> lote : lotes(idsPagador)) {
            hermanos.findAllById(lote).forEach(h -> pagadores.put(h.getId(), h));
        }
        for (List<UUID> lote : lotes(ids)) {
            mandatos.findByHermanoIdInAndEstado(lote, EstadoMandato.VIGENTE).forEach(m -> vigentes.put(m.getHermanoId(), m));
            estadosAcceso.putAll(accesos.estadosDeAcceso(lote));
        }
        return new Datos(lista, nombresCategoria, pagadores, vigentes, estadosAcceso);
    }

    /** Apunte {@code censo.exportar}: formato, filtros (sin el texto buscado) y filas. Nunca datos personales. */
    void auditar(FiltroCenso filtro, String formato, int filas, Map<String, Object> extra) {
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("formato", formato);
        detalle.putAll(filtro.paraAuditoria());
        detalle.putAll(extra);
        detalle.put("filas", filas);
        auditor.registrar(ACCION, "censo", null, detalle);
    }

    private static byte[] escribir(List<Hermano> lista, Map<UUID, String> categorias, Map<UUID, Hermano> pagadores,
            Map<UUID, MandatoSepa> vigentes, Map<UUID, EstadoAccesoHermano> accesos) {
        LocalDate hoy = LocalDate.now(MADRID);
        List<Columna> columnas = List.of(
                texto("columna.numero", h -> h.getNumero()),
                texto("columna.nombre", Hermano::getNombre),
                texto("columna.apellido1", Hermano::getApellido1),
                texto("columna.apellido2", Hermano::getApellido2),
                texto("columna.dni", Hermano::getDni),
                texto("columna.fechaNacimiento", Hermano::getFechaNacimiento),
                texto("columna.sexo", h -> h.getSexo() == null ? null : TextosCenso.texto("valor.sexo." + h.getSexo())),
                texto("exportacion.estado", h -> TextosCenso.texto("valor.estado." + h.getEstado())),
                texto("columna.fechaAlta", Hermano::getFechaAlta),
                texto("exportacion.fechaBaja", Hermano::getFechaBaja),
                texto("exportacion.antiguedad",
                        h -> CalculoAntiguedad.antiguedad(h.getFechaAntiguedad(), h.getFechaBaja(), hoy).anios()),
                texto("columna.email", Hermano::getEmail),
                texto("columna.telefono", Hermano::getTelefono),
                texto("columna.direccion", Hermano::getDireccion),
                texto("columna.codigoPostal", Hermano::getCodigoPostal),
                texto("columna.localidad", Hermano::getLocalidad),
                texto("columna.provincia", Hermano::getProvincia),
                texto("columna.categoria", h -> categorias.get(h.getCategoriaCuotaId())),
                texto("columna.numeroPagador", h -> numeroPagador(pagadores.get(h.getPagadorId()))),
                texto("exportacion.pagador", h -> nombre(pagadores.get(h.getPagadorId()))),
                texto("exportacion.iban", h -> h.ibanFinal() == null ? null : "**** " + h.ibanFinal()),
                texto("columna.referenciaMandato", h -> vigentes.containsKey(h.getId())
                        ? vigentes.get(h.getId()).getReferencia() : null),
                texto("exportacion.estadoMandato", h -> vigentes.containsKey(h.getId())
                        ? TextosCenso.texto("valor.mandato." + vigentes.get(h.getId()).getEstado()) : null),
                texto("exportacion.acceso", h -> TextosCenso.texto("valor.acceso."
                        + accesos.getOrDefault(h.getId(), EstadoAccesoHermano.SIN_ACCESO))),
                texto("columna.observaciones", Hermano::getObservaciones));

        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try {
            Workbook libro = new Workbook(salida, "Mananta", "1.0");
            Worksheet hoja = libro.newWorksheet(TextosCenso.texto("exportacion.hoja"));
            for (int c = 0; c < columnas.size(); c++) {
                String titulo = TextosCenso.texto(columnas.get(c).clave());
                hoja.value(0, c, titulo);
                hoja.style(0, c).bold().fillColor("DDEBF7").set();
                hoja.width(c, Math.max(12, Math.min(40, titulo.length() + 4)));
            }
            hoja.freezePane(0, 1);
            int fila = 1;
            for (Hermano h : lista) {
                for (int c = 0; c < columnas.size(); c++) {
                    Object valor = columnas.get(c).valor().apply(h);
                    if (valor instanceof LocalDate fecha) {
                        hoja.value(fila, c, fecha);
                        hoja.style(fila, c).format(FORMATO_FECHA).set();
                    } else if (valor instanceof Number numero) {
                        hoja.value(fila, c, numero);
                    } else if (valor != null) {
                        hoja.value(fila, c, valor.toString());
                    }
                }
                fila++;
            }
            libro.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return salida.toByteArray();
    }

    static Integer numeroPagador(Hermano pagador) {
        return pagador == null ? null : pagador.getNumero();
    }

    static String nombre(Hermano h) {
        if (h == null) {
            return null;
        }
        return String.join(" ", h.getNombre(), h.getApellido1(), h.getApellido2() == null ? "" : h.getApellido2())
                .strip();
    }

    private static <T> List<List<T>> lotes(List<T> lista) {
        List<List<T>> lotes = new ArrayList<>();
        for (int i = 0; i < lista.size(); i += LOTE) {
            lotes.add(lista.subList(i, Math.min(lista.size(), i + LOTE)));
        }
        return lotes;
    }

    private record Columna(String clave, Function<Hermano, Object> valor) {
    }

    private static Columna texto(String clave, Function<Hermano, Object> valor) {
        return new Columna(clave, valor);
    }
}
