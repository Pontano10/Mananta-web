package es.mananta.comun.privacidad;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Convierte filas de {@code JdbcClient} en mapas que se serializan igual en todas las secciones: fechas ISO,
 * instantes en UTC, importes con dos decimales y claves en camelCase.
 */
public final class Filas {

    private Filas() {
    }

    public static List<Map<String, Object>> de(List<Map<String, Object>> filas) {
        return filas.stream().map(Filas::fila).toList();
    }

    private static Map<String, Object> fila(Map<String, Object> fila) {
        Map<String, Object> salida = new LinkedHashMap<>();
        fila.forEach((columna, valor) -> salida.put(camel(columna), valor(valor)));
        return salida;
    }

    private static Object valor(Object valor) {
        return switch (valor) {
            case null -> null;
            case java.sql.Date d -> d.toLocalDate().toString();
            case Timestamp t -> t.toInstant().toString();
            case OffsetDateTime o -> o.toInstant().toString();
            case BigDecimal b -> b.toPlainString();
            case java.util.UUID u -> u.toString();
            default -> valor;
        };
    }

    static String camel(String columna) {
        StringBuilder sb = new StringBuilder(columna.length());
        boolean mayuscula = false;
        for (char c : columna.toCharArray()) {
            if (c == '_') {
                mayuscula = true;
            } else {
                sb.append(mayuscula ? Character.toUpperCase(c) : c);
                mayuscula = false;
            }
        }
        return sb.toString();
    }
}
