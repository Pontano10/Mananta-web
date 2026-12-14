package es.mananta.calendario;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import es.mananta.calendario.api.TipoActoResumen;
import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

/** Acto propio de una entidad (S11). Lo usarán el calendario y las convocatorias. */
@Entity
@Table(name = "tipo_acto")
class TipoActo extends EntidadScoped {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String nombre;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(nullable = false)
    private int orden;

    @Column(nullable = false)
    private Instant actualizado;

    protected TipoActo() {
    }

    TipoActo(String nombre, int orden) {
        this.id = UUID.randomUUID();
        this.nombre = nombre;
        this.orden = orden;
        this.actualizado = Instant.now();
    }

    UUID getId() {
        return id;
    }

    String getNombre() {
        return nombre;
    }

    int getOrden() {
        return orden;
    }

    void renombrar(String nombre) {
        this.nombre = nombre;
    }

    void ordenar(int orden) {
        this.orden = orden;
    }

    @PreUpdate
    void alActualizar() {
        this.actualizado = Instant.now();
    }

    TipoActoResumen resumen() {
        return new TipoActoResumen(id, nombre);
    }
}
