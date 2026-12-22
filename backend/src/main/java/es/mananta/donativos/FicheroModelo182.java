package es.mananta.donativos;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

import es.mananta.donativos.api.NaturalezaDonante;

/**
 * Fichero del modelo 182 (S42) según el diseño de registro de la AEAT (Orden EHA/3021/2007, última modificación Orden
 * HAC/1430/2025): texto ISO-8859-1 con registros de 250 posiciones separados por CR LF, un registro de tipo 1
 * (declarante) y uno de tipo 2 por declarado y porcentaje. También las reglas de porcentaje y recurrencia del art. 19
 * y 20 de la Ley 49/2002 vigentes desde 2024. Sin dependencias: se prueba de forma unitaria.
 */
final class FicheroModelo182 {

    static final int LONGITUD = 250;
    /** Primer año con los porcentajes del RDL 6/2023 (80/40/45 y 40/50). */
    static final int PRIMER_ANIO = 2024;
    static final BigDecimal UMBRAL_FISICA = new BigDecimal("250.00");
    private static final String FIN = "\r\n";

    private FicheroModelo182() {
    }

    /** Datos del registro de tipo 1. El NIF y los justificantes ya validados. */
    record Declarante(int anio, String nif, String denominacion, String telefono, String contacto, String justificante,
            boolean sustitutiva, String justificanteAnterior) {
    }

    /** Un registro de tipo 2: un donante con un porcentaje y un tipo (dinerario o en especie). */
    record Declarado(String nif, String nombre, String provincia, BigDecimal porcentaje, BigDecimal importe,
            boolean especie, NaturalezaDonante naturaleza, boolean recurrente) {
    }

    // --- Reglas ---------------------------------------------------------------------------------------

    /**
     * Recurrencia (posición 132): donó en los dos años anteriores con importe igual o superior, en cada uno, al del
     * año anterior, y no reduce el donativo este año.
     */
    static boolean recurrente(BigDecimal anio, BigDecimal anterior, BigDecimal dosAntes) {
        return dosAntes.signum() > 0 && anterior.compareTo(dosAntes) >= 0 && anio.compareTo(anterior) >= 0;
    }

    /**
     * Porcentaje de deducción que se consigna: persona física, 80 si su total del año no pasa de 250 € y 40 (45 si es
     * recurrente) si lo pasa; persona jurídica, 40 (50 si es recurrente).
     */
    static BigDecimal porcentaje(NaturalezaDonante naturaleza, BigDecimal totalAnio, boolean recurrente) {
        if (naturaleza == NaturalezaDonante.JURIDICA) {
            return BigDecimal.valueOf(recurrente ? 50 : 40);
        }
        if (totalAnio.compareTo(UMBRAL_FISICA) <= 0) {
            return BigDecimal.valueOf(80);
        }
        return BigDecimal.valueOf(recurrente ? 45 : 40);
    }

    // --- Fichero --------------------------------------------------------------------------------------

    static byte[] generar(Declarante d, List<Declarado> declarados) {
        BigDecimal total = declarados.stream().map(Declarado::importe).reduce(BigDecimal.ZERO, BigDecimal::add);
        StringBuilder sb = new StringBuilder();
        sb.append(tipo1(d, declarados.size(), total)).append(FIN);
        for (Declarado x : declarados) {
            sb.append(tipo2(d, x)).append(FIN);
        }
        return sb.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    static String tipo1(Declarante d, int registros, BigDecimal total) {
        StringBuilder r = new StringBuilder(LONGITUD);
        r.append('1').append("182").append(num(d.anio(), 4));
        r.append(nif(d.nif()));
        r.append(alfa(d.denominacion(), 40));
        r.append('T');
        r.append(num(Long.parseLong(d.telefono()), 9));
        r.append(alfa(d.contacto(), 40));
        r.append(d.justificante());
        r.append(' ').append(d.sustitutiva() ? 'S' : ' ');
        r.append(d.sustitutiva() ? d.justificanteAnterior() : "0".repeat(13));
        r.append(num(registros, 9));
        r.append(importe(total, 13));
        r.append('1');
        r.append(" ".repeat(LONGITUD - r.length()));
        return comprobar(r);
    }

    static String tipo2(Declarante d, Declarado x) {
        StringBuilder r = new StringBuilder(LONGITUD);
        r.append('2').append("182").append(num(d.anio(), 4));
        r.append(nif(d.nif()));
        r.append(nif(x.nif()));
        r.append(" ".repeat(9)); // NIF del representante legal
        r.append(alfa(x.nombre(), 40));
        r.append(x.provincia());
        r.append('A');
        r.append(importe(x.porcentaje(), 3));
        r.append(importe(x.importe(), 11));
        r.append(x.especie() ? 'X' : ' ');
        r.append("00"); // Deducción de comunidad autónoma
        r.append("00000"); // Porcentaje de la comunidad autónoma
        r.append(x.naturaleza() == NaturalezaDonante.JURIDICA ? 'J' : 'F');
        r.append(' '); // Revocación
        r.append("0000"); // Ejercicio de la donación revocada
        r.append(' '); // Tipo de bien (patrimonios protegidos)
        r.append(" ".repeat(20)); // Identificación del bien
        r.append(x.recurrente() ? '1' : '2');
        r.append(" ".repeat(LONGITUD - r.length()));
        return comprobar(r);
    }

    private static String comprobar(StringBuilder r) {
        if (r.length() != LONGITUD) {
            throw new IllegalStateException("Registro del modelo 182 con " + r.length() + " posiciones");
        }
        return r.toString();
    }

    /** NIF de 9 caracteres, alineado a la derecha y con ceros a la izquierda. */
    static String nif(String nif) {
        String limpio = nif == null ? "" : nif.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        if (limpio.length() > 9) {
            throw new IllegalArgumentException("NIF demasiado largo");
        }
        return "0".repeat(9 - limpio.length()) + limpio;
    }

    /** Número alineado a la derecha con ceros. */
    static String num(long valor, int longitud) {
        String s = Long.toString(valor);
        if (valor < 0 || s.length() > longitud) {
            throw new IllegalArgumentException("Número fuera de rango para " + longitud + " posiciones");
        }
        return "0".repeat(longitud - s.length()) + s;
    }

    /** Importe sin signo ni coma: {@code enteros} cifras de parte entera y 2 de céntimos. */
    static String importe(BigDecimal valor, int enteros) {
        BigDecimal centimos = valor.setScale(2, RoundingMode.HALF_UP).movePointRight(2);
        return num(centimos.longValueExact(), enteros + 2);
    }

    /** Texto en mayúsculas, sin tildes ni signos (se conservan Ñ y Ç), truncado y con blancos a la derecha. */
    static String alfa(String valor, int longitud) {
        String limpio = limpiar(valor);
        if (limpio.length() > longitud) {
            limpio = limpio.substring(0, longitud).stripTrailing();
        }
        return limpio + " ".repeat(longitud - limpio.length());
    }

    static String limpiar(String valor) {
        if (valor == null) {
            return "";
        }
        String mayusculas = valor.toUpperCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(mayusculas.length());
        for (int i = 0; i < mayusculas.length(); i++) {
            char c = mayusculas.charAt(i);
            if (c == 'Ñ' || c == 'Ç') {
                sb.append(c);
                continue;
            }
            String base = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
            for (char b : base.toCharArray()) {
                sb.append((b >= 'A' && b <= 'Z') || (b >= '0' && b <= '9') ? b : ' ');
            }
        }
        return sb.toString().replaceAll(" +", " ").strip();
    }
}
