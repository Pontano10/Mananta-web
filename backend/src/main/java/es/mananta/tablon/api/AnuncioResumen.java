package es.mananta.tablon.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Fila de la lista de Gestión (S21). */
public record AnuncioResumen(UUID id, String titulo, EstadoAnuncio estado, boolean caducado, DestinoAnuncio destino,
        LocalDate caducaEl, Instant publicadoEn, boolean avisoEnviado, int adjuntos, Instant actualizado) {
}
