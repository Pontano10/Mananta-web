package es.mananta.censo.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import es.mananta.comun.error.ExcepcionNegocio;

/**
 * Filtros del censo (S16–S19), comunes a la lista, la exportación a Excel, el listado PDF y las
 * etiquetas. Edad y antigüedad en años cumplidos, ambos extremos incluidos; {@code null} = sin límite.
 */
public record FiltroCenso(String buscar, FiltroEstado estado, UUID categoria, OrdenCenso orden,
        Integer antiguedadDesde, Integer antiguedadHasta, Integer edadDesde, Integer edadHasta, FiltroAcceso acceso) {

    /** Años máximos que admite cada filtro. */
    public static final int MAXIMO_ANIOS = 120;
    /** Longitud máxima del texto buscado. */
    public static final int MAXIMO_BUSCAR = 100;

    public FiltroCenso {
        buscar = buscar == null ? "" : buscar.strip();
        estado = estado == null ? FiltroEstado.TODOS : estado;
        orden = orden == null ? OrdenCenso.NUMERO : orden;
        acceso = acceso == null ? FiltroAcceso.TODOS : acceso;
    }

    /** Sin ningún filtro, por número. */
    public static FiltroCenso todos() {
        return new FiltroCenso(null, null, null, null, null, null, null, null, null);
    }

    /** Solo los filtros de S16–S18. */
    public static FiltroCenso basico(String buscar, FiltroEstado estado, OrdenCenso orden, UUID categoria) {
        return new FiltroCenso(buscar, estado, categoria, orden, null, null, null, null, null);
    }

    /** {@code 422} con el campo afectado si algún filtro no tiene sentido. */
    public FiltroCenso validado() {
        if (buscar.length() > MAXIMO_BUSCAR) {
            throw ExcepcionNegocio.campoInvalido("buscar", "El texto que buscas es demasiado largo.");
        }
        rango("antiguedad", antiguedadDesde, antiguedadHasta);
        rango("edad", edadDesde, edadHasta);
        return this;
    }

    /** ¿Filtra por edad? Entonces quien no tiene fecha de nacimiento no entra. */
    public boolean filtraEdad() {
        return edadDesde != null || edadHasta != null;
    }

    /** Filtros para la auditoría: nunca el texto buscado, solo si había búsqueda. */
    public Map<String, Object> paraAuditoria() {
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("estado", estado);
        detalle.put("orden", orden);
        detalle.put("categoria", categoria == null ? "" : categoria.toString());
        detalle.put("busqueda", !buscar.isEmpty());
        detalle.put("antiguedadDesde", texto(antiguedadDesde));
        detalle.put("antiguedadHasta", texto(antiguedadHasta));
        detalle.put("edadDesde", texto(edadDesde));
        detalle.put("edadHasta", texto(edadHasta));
        detalle.put("acceso", acceso);
        return detalle;
    }

    private static String texto(Integer valor) {
        return valor == null ? "" : valor.toString();
    }

    private static void rango(String campo, Integer desde, Integer hasta) {
        if (fuera(desde)) {
            throw ExcepcionNegocio.campoInvalido(campo + "Desde", "Indica un número de años entre 0 y 120.");
        }
        if (fuera(hasta)) {
            throw ExcepcionNegocio.campoInvalido(campo + "Hasta", "Indica un número de años entre 0 y 120.");
        }
        if (desde != null && hasta != null && desde > hasta) {
            throw ExcepcionNegocio.campoInvalido(campo + "Hasta", "«Hasta» no puede ser menor que «desde».");
        }
    }

    private static boolean fuera(Integer valor) {
        return valor != null && (valor < 0 || valor > MAXIMO_ANIOS);
    }
}
