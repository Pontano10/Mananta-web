package es.mananta.entidad;

import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.api.ModuloOpcional;

/** Módulos opcionales de la entidad activa (S10). La autorización y la auditoría las pone quien llama. */
@Service
public class ModuloService {

    private final EntidadModuloRepository modulos;

    ModuloService(EntidadModuloRepository modulos) {
        this.modulos = modulos;
    }

    /** Módulos opcionales activos en la entidad activa, en el orden del catálogo. */
    @Transactional(readOnly = true)
    public List<ModuloOpcional> activos() {
        ContextoEntidad.entidadActivaObligatoria();
        return modulos.findByActivoTrue().stream()
                .map(EntidadModulo::getModulo)
                .sorted(Comparator.naturalOrder())
                .toList();
    }

    @Transactional(readOnly = true)
    public boolean estaActivo(ModuloOpcional modulo) {
        ContextoEntidad.entidadActivaObligatoria();
        return modulos.findByModulo(modulo).map(EntidadModulo::isActivo).orElse(false);
    }

    /** Activa o desactiva el módulo; devuelve {@code true} si ha cambiado. */
    @Transactional
    public boolean cambiar(ModuloOpcional modulo, boolean activo) {
        ContextoEntidad.entidadActivaObligatoria();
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
