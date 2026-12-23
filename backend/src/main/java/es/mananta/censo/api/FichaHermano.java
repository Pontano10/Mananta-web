package es.mananta.censo.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import es.mananta.acceso.api.AccesoHermano;

/**
 * Ficha completa de un hermano, para quien tiene {@code CENSO:VER}. El IBAN nunca sale entero: solo
 * sus cuatro últimos caracteres.
 *
 * @param ibanFinal últimos cuatro caracteres del IBAN, o {@code null} si no tiene cuenta
 * @param acceso    acceso a la aplicación vinculado a la ficha
 * @param fechaAlta fecha del alta o reingreso del periodo actual (o del último, si está de baja)
 * @param fechaBaja fecha de la última baja, si está de baja
 * @param periodos  historial de altas y bajas, del más antiguo al más reciente
 * @param categoria categoría de cuota (S17)
 * @param pagador   hermano que paga sus cuotas, o {@code null} si se las paga él
 * @param dependientes hermanos de los que es pagador, por número
 * @param mandato   mandato SEPA vigente, o {@code null}
 * @param avisosCobro avisos sobre cómo se cobrarán sus cuotas
 * @param supresion supresión de sus datos (S44), o {@code null} si no se han suprimido
 */
public record FichaHermano(
        UUID id,
        int numero,
        String nombre,
        String apellido1,
        String apellido2,
        String dni,
        LocalDate fechaNacimiento,
        Sexo sexo,
        LocalDate fechaAlta,
        EstadoHermano estado,
        String email,
        String telefono,
        String direccion,
        String codigoPostal,
        String localidad,
        String provincia,
        String ibanFinal,
        String observaciones,
        Instant actualizado,
        AccesoHermano acceso,
        LocalDate fechaBaja,
        MotivoBaja motivoBaja,
        AntiguedadHermano antiguedad,
        List<PeriodoHermano> periodos,
        CategoriaCuotaResumen categoria,
        HermanoReferencia pagador,
        List<HermanoReferencia> dependientes,
        MandatoVista mandato,
        List<AvisoCobro> avisosCobro,
        SupresionHermano supresion) {
}
