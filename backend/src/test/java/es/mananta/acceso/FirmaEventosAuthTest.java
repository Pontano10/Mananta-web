package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;

/** Verificación de la firma del webhook de auth-server (S09). */
class FirmaEventosAuthTest {

    private static final String SECRETO = "whsec_prueba";
    private static final byte[] CUERPO = "{\"id\":\"1\",\"type\":\"user.blocked\"}".getBytes(StandardCharsets.UTF_8);
    private static final long AHORA = 1_790_000_000L;

    @Test
    void unaFirmaCorrectaDentroDeLaVentanaEsValida() {
        assertThat(FirmaEventosAuth.valida(cabecera(SECRETO, AHORA), CUERPO, SECRETO, AHORA + 299)).isTrue();
    }

    @Test
    void fueraDeLaVentanaDe5MinutosNoEsValida() {
        assertThat(FirmaEventosAuth.valida(cabecera(SECRETO, AHORA), CUERPO, SECRETO, AHORA + 301)).isFalse();
        assertThat(FirmaEventosAuth.valida(cabecera(SECRETO, AHORA), CUERPO, SECRETO, AHORA - 301)).isFalse();
    }

    @Test
    void conOtroSecretoOtroCuerpoUOtroInstanteNoEsValida() {
        String buena = cabecera(SECRETO, AHORA);
        assertThat(FirmaEventosAuth.valida(cabecera("otro", AHORA), CUERPO, SECRETO, AHORA)).isFalse();
        assertThat(FirmaEventosAuth.valida(buena, "{}".getBytes(StandardCharsets.UTF_8), SECRETO, AHORA)).isFalse();
        assertThat(FirmaEventosAuth.valida(buena.replace("t=" + AHORA, "t=" + (AHORA + 1)), CUERPO, SECRETO, AHORA))
                .isFalse();
    }

    @Test
    void enUnaRotacionBastaConUnaDeLasDosFirmas() {
        String anterior = cabecera("anterior", AHORA).replaceFirst("^t=\\d+,", "");
        String cabecera = "t=" + AHORA + "," + anterior + "," + cabecera(SECRETO, AHORA).replaceFirst("^t=\\d+,", "");
        assertThat(FirmaEventosAuth.valida(cabecera, CUERPO, SECRETO, AHORA)).isTrue();
    }

    @Test
    void cabecerasMalFormadasOSinSecretoNoSonValidas() {
        assertThat(FirmaEventosAuth.valida(null, CUERPO, SECRETO, AHORA)).isFalse();
        assertThat(FirmaEventosAuth.valida("", CUERPO, SECRETO, AHORA)).isFalse();
        assertThat(FirmaEventosAuth.valida("v1=abc", CUERPO, SECRETO, AHORA)).isFalse();
        assertThat(FirmaEventosAuth.valida("t=" + AHORA, CUERPO, SECRETO, AHORA)).isFalse();
        assertThat(FirmaEventosAuth.valida("t=abc,v1=00", CUERPO, SECRETO, AHORA)).isFalse();
        assertThat(FirmaEventosAuth.valida("t=" + AHORA + ",v1=zz", CUERPO, SECRETO, AHORA)).isFalse();
        assertThat(FirmaEventosAuth.valida("t" + AHORA, CUERPO, SECRETO, AHORA)).isFalse();
        assertThat(FirmaEventosAuth.valida(cabecera(SECRETO, AHORA), CUERPO, "", AHORA)).isFalse();
    }

    private static String cabecera(String secreto, long t) {
        return "t=" + t + ",v1=" + HexFormat.of().formatHex(FirmaEventosAuth.firmar(secreto, t, CUERPO));
    }
}
