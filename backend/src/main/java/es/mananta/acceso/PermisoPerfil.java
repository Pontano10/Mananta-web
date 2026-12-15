package es.mananta.acceso;

import java.time.Instant;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Casilla de la matriz de permisos (S12, ADR-0004): un perfil tiene un nivel en un módulo. */
@Entity
@Table(name = "permiso_perfil")
class PermisoPerfil extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "perfil_id", nullable = false, updatable = false)
    private UUID perfilId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Modulo modulo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private NivelPermiso nivel;

    @Column(nullable = false, updatable = false, insertable = false)
    private Instant creado;

    protected PermisoPerfil() {
    }

    PermisoPerfil(UUID perfilId, Modulo modulo, NivelPermiso nivel) {
        this.id = UUID.randomUUID();
        this.perfilId = perfilId;
        this.modulo = modulo;
        this.nivel = nivel;
    }

    UUID getPerfilId() {
        return perfilId;
    }

    Modulo getModulo() {
        return modulo;
    }

    NivelPermiso getNivel() {
        return nivel;
    }
}
