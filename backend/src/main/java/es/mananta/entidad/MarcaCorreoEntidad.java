package es.mananta.entidad;

import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.correo.MarcaCorreo;
import es.mananta.comun.correo.ProveedorMarcaCorreo;

/**
 * Marca de los correos de cada entidad. Hoy solo el nombre (colores de Mananta, sin logotipo ni
 * {@code Reply-To}); el logotipo, los colores y la dirección de respuesta llegan con S08 y S10.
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
        return MarcaCorreo.deNombre(entidad.getNombre());
    }
}
