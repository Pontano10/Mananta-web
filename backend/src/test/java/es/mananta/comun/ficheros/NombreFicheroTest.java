package es.mananta.comun.ficheros;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class NombreFicheroTest {

    @Test
    void quitaLaRutaQueEnvianAlgunosNavegadores() {
        assertThat(NombreFichero.limpiar("C:\\fakepath\\acta.pdf")).isEqualTo("acta.pdf");
        assertThat(NombreFichero.limpiar("../../etc/acta.pdf")).isEqualTo("acta.pdf");
    }

    @Test
    void quitaCaracteresDeControlYDeFormato() {
        // U+202E invierte el texto: «factura\u202Efdp.exe» se vería como «facturaexe.pdf».
        assertThat(NombreFichero.limpiar("factura\u202Efdp.exe")).isEqualTo("facturafdp.exe");
        assertThat(NombreFichero.limpiar("acta\r\n.pdf")).isEqualTo("acta.pdf");
    }

    @Test
    void sinNombreUtilizableDevuelveNulo() {
        assertThat(NombreFichero.limpiar(null)).isNull();
        assertThat(NombreFichero.limpiar("   ")).isNull();
        assertThat(NombreFichero.limpiar("carpeta/")).isNull();
        assertThat(NombreFichero.limpiar("..")).isNull();
    }

    @Test
    void acortaLosNombresLargosConservandoLaExtension() {
        String largo = "a".repeat(400) + ".pdf";
        String limpio = NombreFichero.limpiar(largo);
        assertThat(limpio).hasSize(NombreFichero.LONGITUD_MAXIMA).endsWith(".pdf");
    }

    @Test
    void conservaTildesYEspacios() {
        assertThat(NombreFichero.limpiar("  Acta de la Junta de Gobierno — año 2026.pdf "))
                .isEqualTo("Acta de la Junta de Gobierno — año 2026.pdf");
    }
}
