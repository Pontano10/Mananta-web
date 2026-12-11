package es.mananta.ejemplo;

import java.util.UUID;

import es.mananta.comun.cifrado.CampoCifrado;
import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Recurso de ejemplo, solo en pruebas: así se declara un dato sensible cifrado con su huella (S06). */
@Entity
@Table(name = "ficha_prueba")
public class Ficha extends EntidadScoped {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String alias;

    @Convert(converter = CampoCifrado.class)
    @Column(name = "dni", columnDefinition = "text")
    private String dni;

    @Column(name = "dni_huella", length = 64)
    private String dniHuella;

    protected Ficha() {
    }

    public Ficha(String alias) {
        this.alias = alias;
    }

    public UUID getId() {
        return id;
    }

    public String getAlias() {
        return alias;
    }

    public void setAlias(String alias) {
        this.alias = alias;
    }

    public String getDni() {
        return dni;
    }

    /** El servicio guarda siempre el valor y su huella a la vez. */
    public void setDni(String dni, String huella) {
        this.dni = dni;
        this.dniHuella = huella;
    }

    public String getDniHuella() {
        return dniHuella;
    }
}
