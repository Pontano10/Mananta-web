package es.mananta.tablon.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Anuncio en la lista del portal (S21): con un extracto del texto, sin formato. */
public record AnuncioPortalResumen(UUID id, String titulo, String extracto, Instant publicadoEn, LocalDate caducaEl,
        int adjuntos) {
}
