package es.mananta.ejemplo;

import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Recurso de ejemplo, solo en pruebas, para validar el kit de acceso cruzado (S05). */
@Entity
@Table(name = "nota_prueba")
public class Nota extends EntidadScoped {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String texto;

    protected Nota() {
    }

    public Nota(String texto) {
        this.texto = texto;
    }

    public UUID getId() {
        return id;
    }

    public String getTexto() {
        return texto;
    }

    public void setTexto(String texto) {
        this.texto = texto;
    }
}
