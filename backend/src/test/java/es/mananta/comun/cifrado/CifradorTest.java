package es.mananta.comun.cifrado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class CifradorTest {

    private static final String V1 = clave();
    private static final String V2 = clave();

    @Test
    void cifraYDescifraTextoConTildesYEmojis() {
        Cifrador cifrador = cifrador("v1=" + V1, "v1");

        String guardado = cifrador.cifrar("Calle Ñandú, 3 · 🙂");

        assertThat(guardado).startsWith("v1:").doesNotContain("Ñandú");
        assertThat(Cifrador.version(guardado)).isEqualTo("v1");
        assertThat(cifrador.descifrar(guardado)).isEqualTo("Calle Ñandú, 3 · 🙂");
    }

    @Test
    void cadaCifradoUsaUnVectorDistinto() {
        Cifrador cifrador = cifrador("v1=" + V1, "v1");

        assertThat(cifrador.cifrar("ES9121000418450200051332"))
                .isNotEqualTo(cifrador.cifrar("ES9121000418450200051332"));
    }

    @Test
    void conVariasClavesCifraConLaActivaYDescifraTodas() {
        String deV1 = cifrador("v1=" + V1, "v1").cifrar("dato");
        Cifrador rotado = cifrador("v1=" + V1 + ", v2=" + V2, "v2");

        assertThat(rotado.cifrar("dato")).startsWith("v2:");
        assertThat(rotado.descifrar(deV1)).isEqualTo("dato");
    }

    @Test
    void unaVersionRetiradaNoSePuedeDescifrar() {
        String deV1 = cifrador("v1=" + V1, "v1").cifrar("dato");

        assertThatThrownBy(() -> cifrador("v2=" + V2, "v2").descifrar(deV1))
                .hasMessageContaining("no configurada: v1");
    }

    @Test
    void otraClaveConLaMismaVersionNoDescifra() {
        String guardado = cifrador("v1=" + V1, "v1").cifrar("dato");

        assertThatThrownBy(() -> cifrador("v1=" + V2, "v1").descifrar(guardado))
                .hasMessageContaining("No se pudo descifrar");
    }

    @Test
    void unValorManipuladoNoSeDescifra() {
        Cifrador cifrador = cifrador("v1=" + V1, "v1");
        String[] partes = cifrador.cifrar("dato").split(":");
        // Se altera un byte del cifrado (no un carácter Base64: el último puede llevar solo bits de relleno).
        byte[] cifrado = Base64.getUrlDecoder().decode(partes[2]);
        cifrado[0] ^= 0x01;
        String manipulado = partes[0] + ":" + partes[1] + ":"
                + Base64.getUrlEncoder().withoutPadding().encodeToString(cifrado);

        assertThatThrownBy(() -> cifrador.descifrar(manipulado)).hasMessageContaining("No se pudo descifrar");
        assertThatThrownBy(() -> cifrador.descifrar("sin-formato")).hasMessageContaining("formato desconocido");
    }

    @Test
    void nuloQuedaNulo() {
        Cifrador cifrador = cifrador("v1=" + V1, "v1");

        assertThat(cifrador.cifrar(null)).isNull();
        assertThat(cifrador.descifrar(null)).isNull();
    }

    @Test
    void sinClavesArrancaPeroNoCifra() {
        Cifrador cifrador = cifrador("", "");

        assertThat(cifrador.versionActiva()).isNull();
        assertThatThrownBy(() -> cifrador.cifrar("dato")).hasMessageContaining("MANANTA_CLAVES_CIFRADO");
    }

    @Test
    void configuracionesIncorrectasImpidenArrancar() {
        assertThatThrownBy(() -> cifrador("v1=" + V1, "v2")).hasMessageContaining("MANANTA_CLAVE_CIFRADO_ACTIVA");
        assertThatThrownBy(() -> cifrador("v1=" + V1, null)).hasMessageContaining("MANANTA_CLAVE_CIFRADO_ACTIVA");
        assertThatThrownBy(() -> cifrador(V1, "v1")).hasMessageContaining("vN=<Base64>");
        assertThatThrownBy(() -> cifrador("uno=" + V1, "uno")).hasMessageContaining("vN=<Base64>");
        assertThatThrownBy(() -> cifrador("v1=no es base64!", "v1")).hasMessageContaining("Base64");
        String corta = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> cifrador("v1=" + corta, "v1")).hasMessageContaining("32 bytes");
    }

    @Test
    void aceptaClavesEnBase64Url() {
        String url = V1.replace('+', '-').replace('/', '_').replace("=", "");
        String guardado = cifrador("v1=" + V1, "v1").cifrar("dato");

        assertThat(cifrador("v1=" + url, "v1").descifrar(guardado)).isEqualTo("dato");
    }

    @Test
    void laConfiguracionNoMuestraLasClaves() {
        PropiedadesCifrado propiedades = new PropiedadesCifrado("v1=" + V1, "v1", V2);

        assertThat(propiedades.toString()).doesNotContain(V1).doesNotContain(V2);
    }

    static Cifrador cifrador(String claves, String activa) {
        return new Cifrador(new PropiedadesCifrado(claves, activa, null));
    }

    static String clave() {
        byte[] clave = new byte[32];
        new SecureRandom().nextBytes(clave);
        return Base64.getEncoder().encodeToString(clave);
    }
}
