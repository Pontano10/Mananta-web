package es.mananta.entidad;

import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.api.ModuloOpcional;

/**
 * Módulos opcionales de la entidad activa (S10). La autorización y la auditoría las pone quien llama. La facturación
 * tiene además un interruptor de toda la aplicación (S43, {@code mananta.facturacion.habilitada}): apagado, el módulo no
 * se ofrece ni funciona en ninguna entidad, aunque alguna lo tuviera activado.
 */
@Service
public class ModuloService {

    private final EntidadModuloRepository modulos;

    private final boolean facturacion;

    ModuloService(EntidadModuloRepository modulos,
            @Value("${mananta.facturacion.habilitada:false}") boolean facturacion) {
        this.modulos = modulos;
        this.facturacion = facturacion;
    }

    /** Módulos que se pueden activar en esta instalación, en el orden del catálogo. */
    public List<ModuloOpcional> disponibles() {
        return Arrays.stream(ModuloOpcional.values()).filter(this::disponible).toList();
    }

    private boolean disponible(ModuloOpcional modulo) {
        return modulo != ModuloOpcional.FACTURACION || facturacion;
    }

    /** Módulos opcionales activos en la entidad activa, en el orden del catálogo. */
    @Transactional(readOnly = true)
    public List<ModuloOpcional> activos() {
        ContextoEntidad.entidadActivaObligatoria();
        return modulos.findByActivoTrue().stream()
                .map(EntidadModulo::getModulo)
                .filter(this::disponible)
                .sorted()
                .toList();
    }

    @Transactional(readOnly = true)
    public boolean estaActivo(ModuloOpcional modulo) {
        ContextoEntidad.entidadActivaObligatoria();
        return disponible(modulo) && modulos.findByModulo(modulo).map(EntidadModulo::isActivo).orElse(false);
    }

    /** Activa o desactiva el módulo; devuelve {@code true} si ha cambiado. {@code 404} si no está disponible. */
    @Transactional
    public boolean cambiar(ModuloOpcional modulo, boolean activo) {
        ContextoEntidad.entidadActivaObligatoria();
        if (!disponible(modulo)) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        EntidadModulo fila = modulos.findByModulo(modulo).orElse(null);
        if (fila == null) {
            if (!activo) {
                return false;
            }
            modulos.saveAndFlush(new EntidadModulo(modulo, true));
            return true;
        }
        if (fila.isActivo() == activo) {
            return false;
        }
        fila.cambiar(activo);
        modulos.saveAndFlush(fila);
        return true;
    }
}
