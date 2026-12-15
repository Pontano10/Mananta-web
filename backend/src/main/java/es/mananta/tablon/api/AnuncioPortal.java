package es.mananta.tablon.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Anuncio visto por un hermano en su portal (S21). */
public record AnuncioPortal(UUID id, String titulo, String cuerpoHtml, Instant publicadoEn, LocalDate caducaEl,
        List<AdjuntoVista> adjuntos) {
}
