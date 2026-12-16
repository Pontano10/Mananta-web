package es.mananta.documentos;

import java.time.Instant;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Carpeta de la biblioteca de documentos (S23). Hasta 3 niveles. */
@Entity
@Table(name = "documento_carpeta")
class Carpeta extends EntidadScoped {

    static final int MAX_NIVEL = 3;

    @Id
    private UUID id;

    @Column(name = "padre_id")
    private UUID padreId;

    @Column(nullable = false)
    private String nombre;

    @Column(nullable = false)
    private short nivel;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    @Column(nullable = false)
    private Instant actualizado;

    @Version
    private long version;

    protected Carpeta() {
    }

    Carpeta(String nombre, UUID padreId, int nivel) {
        this.id = UUID.randomUUID();
        this.creado = Instant.now();
        colocar(nombre, padreId, nivel);
    }

    void colocar(String nombre, UUID padreId, int nivel) {
        this.nombre = nombre;
        this.padreId = padreId;
        this.nivel = (short) nivel;
        this.actualizado = Instant.now();
    }

    void cambiarNivel(int nivel) {
        this.nivel = (short) nivel;
        this.actualizado = Instant.now();
    }

    UUID getId() {
        return id;
    }

    UUID getPadreId() {
        return padreId;
    }

    String getNombre() {
        return nombre;
    }

    int getNivel() {
        return nivel;
    }
}
