package es.mananta.acceso;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.api.PerfilResumen;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.api.TipoEntidad;

/** Perfiles de la entidad activa (ADR-0004). La matriz de permisos y su edición llegan en S12. */
@Service
public class PerfilService {

    private final PerfilRepository perfiles;

    PerfilService(PerfilRepository perfiles) {
        this.perfiles = perfiles;
    }

    /**
     * Crea en la entidad activa los perfiles base y los cargos predefinidos del tipo. Se llama una vez,
     * al dar de alta la entidad.
     */
    @Transactional
    public List<PerfilResumen> crearPerfilesIniciales(TipoEntidad tipo) {
        ContextoEntidad.entidadActivaObligatoria();
        List<Perfil> nuevos = new ArrayList<>();
        int orden = 0;
        for (CatalogoPerfiles.Definicion definicion : CatalogoPerfiles.de(tipo)) {
            nuevos.add(new Perfil(definicion.codigo(), definicion.nombre(), definicion.tipo(), definicion.editable(),
                    orden++));
        }
        return perfiles.saveAllAndFlush(nuevos).stream().map(Perfil::resumen).toList();
    }

    /** Perfiles de la entidad activa, en orden de presentación. */
    @Transactional(readOnly = true)
    public List<PerfilResumen> perfiles() {
        ContextoEntidad.entidadActivaObligatoria();
        return perfiles.findAllByOrderByOrdenAscNombreAsc().stream().map(Perfil::resumen).toList();
    }
}
