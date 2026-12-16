package es.mananta.documentos.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import es.mananta.acceso.api.PerfilResumen;
import es.mananta.censo.api.HermanoReferencia;

/** Documento en Gestión (S23): datos, destinatarios, ruta de carpetas y versiones (la más reciente primero). */
public record DocumentoDetalle(UUID id, String titulo, String descripcion, UUID carpetaId, List<CarpetaVista> ruta,
        VisibilidadDocumento visibilidad, List<PerfilResumen> perfiles, List<HermanoReferencia> hermanos,
        List<VersionVista> versiones, Instant publicadoEn, Instant creado, Instant actualizado) {
}
