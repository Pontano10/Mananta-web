package es.mananta.censo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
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
import es.mananta.censo.api.FiltroEstado;
import es.mananta.censo.api.OrdenCenso;
import es.mananta.comun.auditoria.Auditor;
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

    @Transactional
    public byte[] exportar(String buscar, FiltroEstado estado, OrdenCenso orden, UUID categoria) {
        ContextoEntidad.entidadActivaObligatoria();
        List<Hermano> lista = servicioHermanos.paraExportar(buscar, estado, orden, categoria);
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

        byte[] fichero = escribir(lista, nombresCategoria, pagadores, vigentes, estadosAcceso);
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("estado", estado == null ? FiltroEstado.TODOS : estado);
        detalle.put("orden", orden == null ? OrdenCenso.NUMERO : orden);
        detalle.put("categoria", categoria == null ? "" : categoria.toString());
        detalle.put("busqueda", buscar != null && !buscar.isBlank());
        detalle.put("filas", lista.size());
        auditor.registrar("censo.exportar", "censo", null, detalle);
        return fichero;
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

    private static Integer numeroPagador(Hermano pagador) {
        return pagador == null ? null : pagador.getNumero();
    }

    private static String nombre(Hermano h) {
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
