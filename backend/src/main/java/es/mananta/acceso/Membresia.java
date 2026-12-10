package es.mananta.acceso;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Pertenencia de una persona ({@link Usuario}) a una entidad. Tabla de plataforma: lleva
 * {@code entidad_id} pero no extiende {@code EntidadScoped}, porque al entrar hay que ver todas las
 * entidades de la persona. Solo se consulta por {@code usuario_id} de la sesión.
 */
@Entity
@Table(name = "membresia")
public class Membresia {

    @Id
    private UUID id;

    @Column(name = "entidad_id", nullable = false, updatable = false)
    private UUID entidadId;

    @Column(name = "usuario_id", nullable = false, updatable = false)
    private UUID usuarioId;

    /** Ficha de hermano vinculada (E3). */
    @Column(name = "hermano_id")
    private UUID hermanoId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoMembresia estado;

    @Column(nullable = false)
    private LocalDate desde;

    private LocalDate hasta;

    @Column(nullable = false, updatable = false, insertable = false)
    private Instant creado;

    @Column(nullable = false, insertable = false)
    private Instant actualizado;

    protected Membresia() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getEntidadId() {
        return entidadId;
    }

    public UUID getUsuarioId() {
        return usuarioId;
    }

    public UUID getHermanoId() {
        return hermanoId;
    }

    public EstadoMembresia getEstado() {
        return estado;
    }

    public LocalDate getDesde() {
        return desde;
    }

    public LocalDate getHasta() {
        return hasta;
    }
}
