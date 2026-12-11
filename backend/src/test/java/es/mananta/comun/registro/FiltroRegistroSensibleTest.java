package es.mananta.comun.registro;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.spi.FilterReply;

/** El filtro de Logback descarta credenciales, cabeceras, cuerpos y parámetros SQL (S06). */
class FiltroRegistroSensibleTest {

    private final LoggerContext contexto = (LoggerContext) LoggerFactory.getILoggerFactory();
    private final FiltroRegistroSensible filtro = new FiltroRegistroSensible();

    @AfterEach
    void restaurar() {
        contexto.getLogger("org.hibernate.orm.jdbc.bind").setLevel(null);
        contexto.getLogger("es.mananta.prueba").setLevel(null);
        contexto.getLogger("org.apache.hc.client5.http.wire").setLevel(null);
    }

    @Test
    void descartaElDetalleDeLosLoggersQueVuelcanTraficoOParametrosSql() {
        Logger bind = contexto.getLogger("org.hibernate.orm.jdbc.bind");
        bind.setLevel(Level.TRACE);

        assertThat(filtro.decide(null, bind, Level.TRACE, "binding parameter (1:VARCHAR) <- [{}]", new Object[] {"x"},
                null)).isEqualTo(FilterReply.DENY);
        contexto.getLogger("org.apache.hc.client5.http.wire").setLevel(Level.DEBUG);
        assertThat(filtro.decide(null, contexto.getLogger("org.apache.hc.client5.http.wire.Sub"), Level.DEBUG, "x",
                null, null)).isEqualTo(FilterReply.DENY);
        // Sus avisos y errores sí se escriben.
        assertThat(filtro.decide(null, bind, Level.WARN, "aviso", null, null)).isEqualTo(FilterReply.NEUTRAL);
    }

    @Test
    void descartaLineasConCookiesCabecerasDeAutorizacionOTokens() {
        Logger logger = contexto.getLogger("es.mananta.prueba");
        logger.setLevel(Level.DEBUG);

        assertThat(decide(logger, "Cabeceras: Cookie: MANANTA_SESION=abc")).isEqualTo(FilterReply.DENY);
        assertThat(decide(logger, "Authorization: Basic eDp5")).isEqualTo(FilterReply.DENY);
        assertThat(decide(logger, "set-cookie=XSRF-TOKEN")).isEqualTo(FilterReply.DENY);
        assertThat(filtro.decide(null, logger, Level.INFO, "Respuesta {}", new Object[] {"Bearer eyJhbGciOiJSUzI1NiJ9"},
                null)).isEqualTo(FilterReply.DENY);
        assertThat(filtro.decide(null, logger, Level.INFO, "Cabecera {}", new Object[] {"mananta_sesion=xyz"}, null))
                .isEqualTo(FilterReply.DENY);
    }

    @Test
    void dejaPasarLoNormal() {
        Logger logger = contexto.getLogger("es.mananta.prueba");
        logger.setLevel(Level.DEBUG);

        assertThat(decide(logger, "Cambio de entidad activa (usuario={}, entidad={})")).isEqualTo(FilterReply.NEUTRAL);
        assertThat(filtro.decide(null, logger, Level.INFO, "Cookie {}", null, null)).isEqualTo(FilterReply.NEUTRAL);
        assertThat(filtro.decide(null, logger, Level.INFO, "Recibos {}", new Object[] {3, null}, null))
                .isEqualTo(FilterReply.NEUTRAL);
        assertThat(filtro.decide(null, null, Level.INFO, "x", null, null)).isEqualTo(FilterReply.NEUTRAL);
        // Lo que no se escribe por nivel ni se examina.
        assertThat(filtro.decide(null, logger, Level.TRACE, "Cookie: x", null, null)).isEqualTo(FilterReply.NEUTRAL);
    }

    @Test
    void elInstaladorLoPoneUnaSolaVez() {
        InstaladorFiltroRegistro.instalar();
        InstaladorFiltroRegistro.instalar();

        assertThat(contexto.getTurboFilterList()).filteredOn(FiltroRegistroSensible.class::isInstance).hasSize(1);
    }

    @Test
    void conElFiltroInstaladoUnaCabeceraNoLlegaAlLog() {
        InstaladorFiltroRegistro.instalar();
        Logger logger = contexto.getLogger("es.mananta.prueba");
        logger.setLevel(Level.DEBUG);
        ListAppender<ILoggingEvent> destino = new ListAppender<>();
        destino.start();
        logger.addAppender(destino);
        try {
            logger.info("Authorization: Basic eDp5");
            logger.info("Petición {}", "Cookie: MANANTA_SESION=abc");
            logger.info("Línea normal");
        } finally {
            logger.detachAppender(destino);
        }

        assertThat(destino.list).extracting(ILoggingEvent::getFormattedMessage).containsExactly("Línea normal");
    }

    private FilterReply decide(Logger logger, String formato) {
        return filtro.decide(null, logger, Level.INFO, formato, null, null);
    }
}
