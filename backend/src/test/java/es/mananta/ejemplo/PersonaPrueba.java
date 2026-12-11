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

/** Recurso de ejemplo, solo en pruebas, con un DNI cifrado en columna y su huella de búsqueda (S06). */
@Entity
@Table(name = "persona_prueba")
public class PersonaPrueba extends EntidadScoped {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String nombre;

    @Convert(converter = CampoCifrado.class)
    private String dni;

    @Column(name = "dni_huella")
    private String dniHuella;

    protected PersonaPrueba() {
    }

    public PersonaPrueba(String nombre, String dni, String dniHuella) {
        this.nombre = nombre;
        this.dni = dni;
        this.dniHuella = dniHuella;
    }

    public UUID getId() {
        return id;
    }

    public String getNombre() {
        return nombre;
    }

    public void setNombre(String nombre) {
        this.nombre = nombre;
    }

    public String getDni() {
        return dni;
    }
}
