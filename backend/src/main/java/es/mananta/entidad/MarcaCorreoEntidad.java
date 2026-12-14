package es.mananta.entidad;

import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.correo.MarcaCorreo;
import es.mananta.comun.correo.ProveedorMarcaCorreo;

/**
 * Marca de los correos de cada entidad. Nombre, color primario y dirección de respuesta
 * ({@code Reply-To}) que configura el Administrador (S10). Sin logotipo todavía.
 */
@Component
class MarcaCorreoEntidad implements ProveedorMarcaCorreo {

    private final EntidadRepository entidades;

    MarcaCorreoEntidad(EntidadRepository entidades) {
        this.entidades = entidades;
    }

    @Override
    @Transactional(readOnly = true)
    public MarcaCorreo marcaDe(UUID entidadId) {
        Entidad entidad = entidades.findById(entidadId)
                .orElseThrow(() -> new IllegalStateException("Entidad inexistente: " + entidadId));
        // El logotipo necesita una dirección HTTPS pública: llegará con los enlaces firmados de ficheros.
        return new MarcaCorreo(entidad.getNombre(), entidad.getColorPrimario(), null, entidad.getEmailRespuesta());
    }
}
