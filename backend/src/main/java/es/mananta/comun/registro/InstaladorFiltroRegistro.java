package es.mananta.comun.registro;

import org.slf4j.ILoggerFactory;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;

import ch.qos.logback.classic.LoggerContext;

/**
 * Instala {@link FiltroRegistroSensible} en Logback justo después de que Spring Boot configure el
 * registro (incluido el formato JSON de {@code logging.structured.format.console}). Se declara en
 * {@code META-INF/spring.factories} para que actúe antes de crear el contexto.
 */
public class InstaladorFiltroRegistro implements ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {

    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent evento) {
        instalar();
    }

    /** Idempotente: si Spring Boot reinicia Logback (otro contexto en las pruebas), se vuelve a poner. */
    public static void instalar() {
        ILoggerFactory fabrica = LoggerFactory.getILoggerFactory();
        if (!(fabrica instanceof LoggerContext contexto)) {
            return;
        }
        boolean presente = contexto.getTurboFilterList().stream().anyMatch(FiltroRegistroSensible.class::isInstance);
        if (!presente) {
            FiltroRegistroSensible filtro = new FiltroRegistroSensible();
            filtro.setName("registro-sensible");
            filtro.setContext(contexto);
            filtro.start();
            contexto.addTurboFilter(filtro);
        }
    }

    /** Después de {@code LoggingApplicationListener}, que reinicia Logback al configurarlo. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
