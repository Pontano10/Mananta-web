package es.mananta.comun.cifrado;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Conversor JPA para columnas con datos sensibles (DNI, IBAN, teléfono, dirección; ADR-0006):
 *
 * <pre>{@code
 * @Convert(converter = CampoCifrado.class)
 * @Column(name = "dni_cifrado")
 * private String dni;
 * }</pre>
 *
 * En la entidad el valor está en claro; en la base, cifrado. Al guardar se cifra siempre con la clave
 * activa: como Hibernate actualiza todas las columnas de la fila, cualquier modificación re-cifra los
 * valores antiguos (re-cifrado perezoso). Para buscar por igualdad, guardar además una
 * {@link HuellaBusqueda}.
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
