package es.mananta.censo.api;

import java.time.LocalDate;
import java.util.List;

/**
 * Comprobación previa a suprimir los datos de una ficha (S44).
 *
 * @param posible        si hoy se puede suprimir
 * @param impedimentos   códigos estables de lo que lo impide ({@code no_esta_de_baja}, {@code acceso_vigente},
 *                       {@code recibos_abiertos}, {@code reservas_pendientes}, {@code datos_suprimidos})
 * @param conservarHasta hasta cuándo se conservaría bloqueado lo que obliga la ley
 */
public record SupresionPrevia(boolean posible, List<String> impedimentos, LocalDate conservarHasta) {
}
