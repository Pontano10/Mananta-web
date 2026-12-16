package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * Lo que crea (o ha creado) una generación de recibos.
 *
 * @param recibos              recibos nuevos
 * @param yaExistian           plazos que ya tenían recibo y no se tocan
 * @param noPagan              hermanos activos cuya categoría tiene cuota 0
 * @param categoriasSinImporte categorías con hermanos que no tienen cuota en el ejercicio (no se puede generar)
 */
public record ResumenGeneracion(int ejercicio, int hastaMes, int recibos, BigDecimal total, int yaExistian,
        int noPagan, List<String> categoriasSinImporte) {
}
