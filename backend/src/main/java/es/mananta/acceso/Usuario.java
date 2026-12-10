package es.mananta.acceso;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Persona que ha entrado en Mananta con su cuenta de auth-server, vinculada por {@code sub}. No es una
 * tabla de una entidad: las membresías (persona ↔ entidad) llegan en S05.
 */
@Entity
@Table(name = "usuario")
public class Usuario {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, updatable = false)
    private String sub;

    private String email;

    private String nombre;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    @Column(name = "ultimo_acceso", nullable = false)
    private Instant ultimoAcceso;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoUsuario estado;

    protected Usuario() {
    }

    public UUID getId() {
        return id;
    }

    public String getSub() {
        return sub;
    }

    public String getEmail() {
        return email;
    }

    public String getNombre() {
        return nombre;
    }

    public Instant getCreado() {
        return creado;
    }

    public Instant getUltimoAcceso() {
        return ultimoAcceso;
    }

    public EstadoUsuario getEstado() {
        return estado;
    }

    public boolean activo() {
        return estado == EstadoUsuario.ACTIVO;
    }
}
