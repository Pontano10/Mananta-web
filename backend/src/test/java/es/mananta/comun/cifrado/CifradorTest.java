package es.mananta.comun.cifrado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.Base64;

import org.junit.jupiter.api.Test;

/** Cifrado AES-256-GCM con versión de clave (S06, ADR-0006). Datos inventados. */
class CifradorTest {

    static final String CLAVE_1 = clave();
    static final String CLAVE_2 = clave();
    static final String DNI = "12345678Z";

    static String clave() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    static Cifrador cifrador(String claves, Integer activa) {
        return new Cifrador(new PropiedadesCifrado(claves, activa, null));
    }

    @Test
    void cifraConLaClaveActivaYDescifra() {
        Cifrador cifrador = cifrador("1:" + CLAVE_1 + ",2:" + CLAVE_2, null);

        String guardado = cifrador.cifrar(DNI);

        assertThat(guardado).startsWith("v2:").doesNotContain(DNI).matches("v2:[A-Za-z0-9+/]+:[A-Za-z0-9+/]+");
        assertThat(cifrador.descifrar(guardado)).isEqualTo(DNI);
        assertThat(cifrador.versionActiva()).isEqualTo(2);
    }

    @Test
    void dosValoresIgualesDanCifradosDistintos() {
        Cifrador cifrador = cifrador("1:" + CLAVE_1, null);

        assertThat(cifrador.cifrar(DNI)).isNotEqualTo(cifrador.cifrar(DNI));
    }

    @Test
    void rotacionLosDatosDeLaClaveAntiguaSeLeenYSeReCifranConLaNueva() {
        String antiguo = cifrador("1:" + CLAVE_1, null).cifrar(DNI);
        Cifrador rotado = cifrador("v1:" + CLAVE_1 + ", v2:" + CLAVE_2, 2);

        assertThat(rotado.descifrar(antiguo)).isEqualTo(DNI);
        assertThat(rotado.cifrar(rotado.descifrar(antiguo))).startsWith("v2:");
    }

    @Test
    void laClaveActivaPuedeNoSerLaMayor() {
        assertThat(cifrador("1:" + CLAVE_1 + ",2:" + CLAVE_2, 1).cifrar(DNI)).startsWith("v1:");
    }

    @Test
    void sinLaClaveDeSuVersionNoSeDescifra() {
        String antiguo = cifrador("1:" + CLAVE_1, null).cifrar(DNI);

        assertThatThrownBy(() -> cifrador("2:" + CLAVE_2, null).descifrar(antiguo))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("v1")
                .hasMessageNotContaining(CLAVE_1);
    }

    @Test
    void unValorManipuladoNoSeDescifra() {
        Cifrador cifrador = cifrador("1:" + CLAVE_1 + ",2:" + CLAVE_2, 2);
        String guardado = cifrador.cifrar(DNI);
        // Cambiar la versión declarada rompe la autenticación aunque exista la otra clave.
        String otraVersion = "v1" + guardado.substring(2);
        String[] partes = guardado.split(":");
        byte[] cifrado = Base64.getDecoder().decode(partes[2]);
        cifrado[0] ^= 1;
        String alterado = partes[0] + ":" + partes[1] + ":" + Base64.getEncoder().withoutPadding().encodeToString(cifrado);

        assertThatThrownBy(() -> cifrador.descifrar(otraVersion)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cifrador.descifrar(alterado))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(DNI);
        assertThatThrownBy(() -> cifrador.descifrar("texto en claro")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cifrador.descifrar("vX:a:b")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void nuloSeGuardaComoNuloYElTextoVacioSeCifra() {
        Cifrador cifrador = cifrador("1:" + CLAVE_1, null);

        assertThat(cifrador.cifrar(null)).isNull();
        assertThat(cifrador.descifrar(null)).isNull();
        assertThat(cifrador.descifrar(cifrador.cifrar(""))).isEmpty();
    }

    @Test
    void sinClavesArrancaPeroNoCifra() {
        Cifrador cifrador = cifrador("", null);

        assertThatThrownBy(() -> cifrador.cifrar(DNI)).hasMessageContaining("MANANTA_CLAVES_CIFRADO");
        assertThatThrownBy(cifrador::versionActiva).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void configuracionesInvalidasSeRechazanSinMostrarLaClave() {
        String corta = Base64.getEncoder().encodeToString(new byte[16]);

        assertThatThrownBy(() -> cifrador("1:" + corta, null)).hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> cifrador("1:" + CLAVE_1 + ",1:" + CLAVE_2, null)).hasMessageContaining("repetida");
        assertThatThrownBy(() -> cifrador("1:" + CLAVE_1, 3)).hasMessageContaining("versión 3");
        assertThatThrownBy(() -> cifrador(CLAVE_1, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(CLAVE_1);
        assertThatThrownBy(() -> cifrador("0:" + CLAVE_1, null)).hasMessageContaining("empiezan en 1");
        assertThatThrownBy(() -> cifrador("1:no-es-base64!", null)).hasMessageContaining("Base64");
    }

    @Test
    void elConversorJpaDelegaEnElCifrador() {
        CampoCifrado conversor = new CampoCifrado(cifrador("1:" + CLAVE_1, null));

        String columna = conversor.convertToDatabaseColumn(DNI);

        assertThat(columna).startsWith("v1:").doesNotContain(DNI);
        assertThat(conversor.convertToEntityAttribute(columna)).isEqualTo(DNI);
    }
}
