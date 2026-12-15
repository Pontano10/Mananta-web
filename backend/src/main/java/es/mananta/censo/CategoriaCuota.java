package es.mananta.censo;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

/** Categoría de cuota de una entidad (S17): Adulto, Menor, Jubilado… Los importes llegan con S27. */
@Entity
@Table(name = "categoria_cuota")
class CategoriaCuota extends EntidadScoped {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String nombre;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(nullable = false)
    private int orden;

    @Column(nullable = false)
    private boolean activa;

    @Column(name = "por_defecto", nullable = false)
    private boolean porDefecto;

    @Column(nullable = false)
    private Instant actualizado;

    protected CategoriaCuota() {
    }

    CategoriaCuota(String nombre, int orden, boolean porDefecto) {
        this.id = UUID.randomUUID();
        this.nombre = nombre;
        this.orden = orden;
        this.activa = true;
        this.porDefecto = porDefecto;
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

    boolean isActiva() {
        return activa;
    }

    boolean isPorDefecto() {
        return porDefecto;
    }

    void renombrar(String nombre) {
        this.nombre = nombre;
    }

    void ordenar(int orden) {
        this.orden = orden;
    }

    void activar(boolean activa) {
        this.activa = activa;
    }

    void marcarPorDefecto(boolean porDefecto) {
        this.porDefecto = porDefecto;
    }

    @PreUpdate
    void alActualizar() {
        this.actualizado = Instant.now();
    }
}
