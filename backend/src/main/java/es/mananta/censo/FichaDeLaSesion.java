package es.mananta.censo;

import java.util.Optional;

import org.springframework.stereotype.Component;

import es.mananta.acceso.MembresiaService;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Ficha de hermano de quien hace la petición (S20): la de su membresía activa en la entidad activa, nunca
 * un id del navegador. El filtro común garantiza además que es de la entidad activa.
 */
@Component
class FichaDeLaSesion {

    private final MembresiaService membresias;
    private final HermanoRepository hermanos;

    FichaDeLaSesion(MembresiaService membresias, HermanoRepository hermanos) {
        this.membresias = membresias;
        this.hermanos = hermanos;
    }

    /** Vacío si el acceso no está vinculado a una ficha; {@code 409} sin entidad activa. */
    Optional<Hermano> opcional() {
        ContextoEntidad.entidadActivaObligatoria();
        return membresias.hermanoDeLaSesion().flatMap(hermanos::findById);
    }

    /** {@code 404 sin_ficha} si el acceso no está vinculado a una ficha. */
    Hermano obligatoria() {
        return opcional().orElseThrow(() -> new ExcepcionNegocio(CodigoError.SIN_FICHA));
    }
}
