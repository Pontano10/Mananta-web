package es.mananta.suscripcion.api;

import java.util.List;

/** Mandatos de una entidad: el vigente (si hay), el historial y los valores propuestos para uno nuevo (S39). */
public record MandatosEntidad(MandatoEntidad vigente, List<MandatoEntidad> historial, String referenciaSugerida,
        String titularSugerido) {
}
