package es.mananta.suscripcion.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import es.mananta.entidad.api.EstadoEntidad;
import es.mananta.entidad.api.TipoEntidad;

/**
 * Resumen de la suscripción de todas las entidades (S38). {@code totalMensual} suma la cuota de las que están
 * {@code ACTIVA}; las que están en prueba se cuentan aparte en {@code totalEnPrueba}.
 */
public record ResumenSuscripciones(List<Fila> entidades, BigDecimal totalMensual, BigDecimal totalEnPrueba) {

    /** Una entidad del resumen. */
    public record Fila(UUID id, String nombre, TipoEntidad tipo, EstadoEntidad estado, CuotaMensual cuota) {
    }
}
