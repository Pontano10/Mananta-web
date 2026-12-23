package es.mananta.comun.privacidad;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que un módulo guarda de un hermano, para atender sus derechos (RGPD arts. 15, 17 y 20; S44). El censo recorre
 * todas las implementaciones. Cada método se llama con la entidad activa abierta y dentro de la transacción del censo;
 * las consultas filtran siempre por {@code entidad_id} de la entidad activa (ADR-0003).
 */
public interface DatosPersonalesHermano {

    /** Clave estable de la sección en la exportación (por ejemplo {@code "tesoreria"}). */
    String seccion();

    /** Datos del hermano en este módulo, en claro y listos para JSON; vacío si no hay. */
    Object exportar(UUID hermanoId);

    /**
     * Motivos por los que todavía no se puede suprimir, como códigos estables en minúsculas (por ejemplo
     * {@code "recibos_abiertos"}); el frontend los traduce. Vacío si ninguno.
     */
    default List<String> impedimentos(UUID hermanoId) {
        return List.of();
    }

    /**
     * Fecha de la última operación que obliga a conservar datos (contabilidad, fiscalidad): de ella sale el plazo
     * de conservación tras la supresión.
     */
    default Optional<LocalDate> ultimaOperacion(UUID hermanoId) {
        return Optional.empty();
    }

    /** Borra o desvincula lo que no hay que conservar. Devuelve cuántos registros ha tocado (para la auditoría). */
    default int suprimir(UUID hermanoId) {
        return 0;
    }

    /** Acabado el plazo de conservación, quita lo que aún identifique al hermano. Devuelve cuántos registros. */
    default int anonimizar(UUID hermanoId) {
        return 0;
    }
}
