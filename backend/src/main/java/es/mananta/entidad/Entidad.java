package es.mananta.entidad;

import java.time.Instant;
import java.util.UUID;

import es.mananta.entidad.api.EntidadResumen;
import es.mananta.entidad.api.EstadoEntidad;
import es.mananta.entidad.api.TipoEntidad;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Corporación bíblica o cofradía. Tabla de plataforma: no extiende {@code EntidadScoped}. El alta por
 * pantalla llega en S08.
 */
@Entity
@Table(name = "entidad")
public class Entidad {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private TipoEntidad tipo;

    @Column(nullable = false)
    private String nombre;

    @Column(nullable = false, unique = true)
    private String slug;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoEntidad estado;

    @Column(nullable = false, updatable = false, insertable = false)
    private Instant creado;

    @Column(nullable = false, insertable = false)
    private Instant actualizado;

    protected Entidad() {
    }

    public UUID getId() {
        return id;
    }

    public TipoEntidad getTipo() {
        return tipo;
    }

    public String getNombre() {
        return nombre;
    }

    public String getSlug() {
        return slug;
    }

    public EstadoEntidad getEstado() {
        return estado;
    }

    EntidadResumen resumen() {
        return new EntidadResumen(id, nombre, tipo, estado);
    }
}
