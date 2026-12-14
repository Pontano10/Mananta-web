package es.mananta.entidad;

import java.time.Instant;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import es.mananta.entidad.api.ModuloOpcional;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

/** Estado de un módulo opcional en una entidad (S10). Sin fila, el módulo está desactivado. */
@Entity
@Table(name = "entidad_modulo")
class EntidadModulo extends EntidadScoped {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private ModuloOpcional modulo;

    @Column(nullable = false)
    private boolean activo;

    @Column(nullable = false)
    private Instant actualizado;

    protected EntidadModulo() {
    }

    EntidadModulo(ModuloOpcional modulo, boolean activo) {
        this.id = UUID.randomUUID();
        this.modulo = modulo;
        this.activo = activo;
        this.actualizado = Instant.now();
    }

    ModuloOpcional getModulo() {
        return modulo;
    }

    boolean isActivo() {
        return activo;
    }

    void cambiar(boolean activo) {
        this.activo = activo;
    }

    @PreUpdate
    void alActualizar() {
        this.actualizado = Instant.now();
    }
}
