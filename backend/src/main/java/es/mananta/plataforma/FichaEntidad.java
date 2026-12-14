package es.mananta.plataforma;

import java.util.List;

import es.mananta.acceso.api.PerfilResumen;
import es.mananta.entidad.api.EntidadDetalle;

/** Ficha de una entidad para el SuperAdmin: sus datos y los perfiles que tiene. */
record FichaEntidad(EntidadDetalle entidad, List<PerfilResumen> perfiles) {
}
