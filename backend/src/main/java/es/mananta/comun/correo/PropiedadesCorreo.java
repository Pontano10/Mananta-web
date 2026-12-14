package es.mananta.comun.correo;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración de la cola de correo. El servidor SMTP se configura con {@code sendmail.smtp.*}
 * ({@code MANANTA_SMTP_*}).
 *
 * @param remitente      buzón común de Mananta ({@code no-reply@…}); el nombre visible es el de la entidad
 * @param lote           correos que toma cada ejecución de la tarea
 * @param paralelismo    conexiones SMTP simultáneas por lote
 * @param maxIntentos    intentos antes de dar un correo por fallido
 * @param esperaInicial  espera tras el primer fallo; se duplica en cada intento
 * @param esperaMaxima   tope de la espera entre intentos
 * @param envioAtascado  tiempo tras el que un correo en {@code ENVIANDO} se devuelve a la cola (la
 *                       instancia que lo enviaba cayó); mayor que el bloqueo máximo de la tarea
 * @param retencion      tiempo que se guardan los correos enviados o fallidos (RGPD: minimización)
 */
@ConfigurationProperties("mananta.correo")
public record PropiedadesCorreo(
        String remitente,
        @DefaultValue("50") int lote,
        @DefaultValue("2") int paralelismo,
        @DefaultValue("8") int maxIntentos,
        @DefaultValue("PT1M") Duration esperaInicial,
        @DefaultValue("PT6H") Duration esperaMaxima,
        @DefaultValue("PT15M") Duration envioAtascado,
        @DefaultValue("P90D") Duration retencion) {

    public PropiedadesCorreo {
        if (lote < 1 || paralelismo < 1 || paralelismo > 16 || maxIntentos < 1) {
            throw new IllegalArgumentException("Configuración de mananta.correo no válida");
        }
    }

    /** Espera antes del intento siguiente al número {@code intentos} (1, 2, 3…): exponencial con tope. */
    Duration esperaTras(int intentos) {
        int exponente = Math.min(Math.max(intentos - 1, 0), 30);
        Duration espera = esperaInicial.multipliedBy(1L << exponente);
        return espera.compareTo(esperaMaxima) > 0 ? esperaMaxima : espera;
    }
}
