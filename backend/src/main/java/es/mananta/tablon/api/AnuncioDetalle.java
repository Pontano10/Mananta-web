package es.mananta.tablon.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import es.mananta.acceso.api.PerfilResumen;
import es.mananta.censo.api.HermanoReferencia;

/** Anuncio completo para Gestión (S21): con sus destinatarios y adjuntos. */
public record AnuncioDetalle(UUID id, String titulo, String cuerpoHtml, EstadoAnuncio estado, boolean caducado,
        DestinoAnuncio destino, LocalDate caducaEl, List<PerfilResumen> perfiles, List<HermanoReferencia> hermanos,
        List<AdjuntoVista> adjuntos, Instant publicadoEn, Instant avisoEnviadoEn, Instant creado, Instant actualizado) {
}
