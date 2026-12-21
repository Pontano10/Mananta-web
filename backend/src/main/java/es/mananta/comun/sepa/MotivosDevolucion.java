package es.mananta.comun.sepa;

import java.util.List;
import java.util.Set;

/**
 * Códigos de motivo de rechazo y devolución de adeudos SEPA (ISO 20022 ExternalStatusReason1Code, los que usa el
 * SDD Core Rulebook). Los textos para la pantalla están en el fichero de traducción del frontend
 * ({@code devoluciones.motivos.<código>}); aquí solo se sabe cuáles se pueden elegir al marcar a mano y cuáles indican
 * que la cuenta o el mandato del pagador no sirven (no conviene reintentar sin revisarlos).
 */
public final class MotivosDevolucion {

    public static final String POR_DEFECTO = "MS02";

    public static final List<String> CONOCIDOS = List.of("AC01", "AC04", "AC06", "AG01", "AG02", "AM04", "AM05", "BE05",
            "CNOR", "DNOR", "FF01", "MD01", "MD02", "MD06", "MD07", "MS02", "MS03", "RC01", "RR01", "RR02", "RR03",
            "RR04", "SL01");

    private static final Set<String> CUENTA_O_MANDATO = Set.of("AC01", "AC04", "AC06", "AG01", "MD01", "MD02", "MD07");

    private MotivosDevolucion() {
    }

    public static boolean conocido(String codigo) {
        return codigo != null && CONOCIDOS.contains(codigo);
    }

    /** Cuenta inexistente, cancelada o bloqueada, sin mandato, mandato erróneo o deudor fallecido. */
    public static boolean cuentaOMandatoInvalido(String codigo) {
        return codigo != null && CUENTA_O_MANDATO.contains(codigo);
    }
}
