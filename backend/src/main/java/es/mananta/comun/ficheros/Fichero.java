package es.mananta.comun.ficheros;

import java.time.Instant;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Metadatos de un fichero guardado en el {@link Almacen}. El contenido no se modifica nunca. */
@Entity
@Table(name = "fichero")
class Fichero extends EntidadScoped {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String modulo;

    @Column(nullable = false, updatable = false)
    private String clave;

    @Column(name = "nombre_original", nullable = false, updatable = false)
    private String nombreOriginal;

    @Column(name = "tipo_mime", nullable = false, updatable = false)
    private String tipoMime;

    @Column(nullable = false, updatable = false)
    private long tamano;

    @Column(nullable = false, updatable = false)
    private String sha256;

    @Column(name = "subido_por", updatable = false)
    private UUID subidoPor;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    protected Fichero() {
    }

    Fichero(String modulo, String clave, String nombreOriginal, String tipoMime, long tamano, String sha256,
            UUID subidoPor) {
        this.modulo = modulo;
        this.clave = clave;
        this.nombreOriginal = nombreOriginal;
        this.tipoMime = tipoMime;
        this.tamano = tamano;
        this.sha256 = sha256;
        this.subidoPor = subidoPor;
        this.creado = Instant.now();
    }

    UUID getId() {
        return id;
    }

    String getModulo() {
        return modulo;
    }

    String getClave() {
        return clave;
    }

    FicheroInfo info() {
        return new FicheroInfo(id, modulo, nombreOriginal, tipoMime, tamano, sha256, creado);
    }
}
