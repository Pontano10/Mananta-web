package es.mananta.secretaria;

import java.util.UUID;

import org.springframework.stereotype.Component;

import es.mananta.calendario.api.UsoTiposActo;

/** Un acto con convocatorias (de cualquier estado) no se puede borrar (S24). */
@Component
class UsoTiposActoConvocatorias implements UsoTiposActo {

    private final ConvocatoriaRepository convocatorias;

    UsoTiposActoConvocatorias(ConvocatoriaRepository convocatorias) {
        this.convocatorias = convocatorias;
    }

    @Override
    public boolean enUso(UUID tipoActoId) {
        return convocatorias.existsByTipoActoId(tipoActoId);
    }
}
