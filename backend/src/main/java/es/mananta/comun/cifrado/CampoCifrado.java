package es.mananta.comun.cifrado;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Conversor JPA para columnas con datos sensibles (DNI, IBAN, teléfono, dirección; ADR-0006):
 * <pre>{@code
 * @Convert(converter = CampoCifrado.class)
 * @Column(name = "dni", columnDefinition = "text")
 * private String dni;
 * }</pre>
 * Siempre escribe con la clave activa: al guardar una fila leída con una clave antigua, queda re-cifrada
 * (Hibernate actualiza todas las columnas de la fila). Un campo cifrado no se puede buscar ni ordenar en
 * SQL: para buscar se guarda además su {@link HuellaBusqueda}.
 *
 * <p>Hibernate lo obtiene de Spring (Spring Boot configura su {@code BeanContainer}), por eso recibe el
 * {@link Cifrador} en el constructor.
 */
@Converter
public class CampoCifrado implements AttributeConverter<String, String> {

    private final Cifrador cifrador;

    public CampoCifrado(Cifrador cifrador) {
        this.cifrador = cifrador;
    }

    @Override
    public String convertToDatabaseColumn(String valor) {
        return cifrador.cifrar(valor);
    }

    @Override
    public String convertToEntityAttribute(String guardado) {
        return cifrador.descifrar(guardado);
    }
}
