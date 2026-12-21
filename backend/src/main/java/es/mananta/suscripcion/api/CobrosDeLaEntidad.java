package es.mananta.suscripcion.api;

import java.util.List;

/**
 * Lo que ve una entidad de su cobro (S39): su mandato (el vigente o el último), el acreedor y sus últimas cuotas.
 */
public record CobrosDeLaEntidad(MandatoEntidad mandato, String acreedorNombre, String acreedorIdentificador,
        List<CuotaEntidad> cuotas) {
}
