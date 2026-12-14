package es.mananta.comun.correo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;

class PlantillasCorreoTest {

    private final PlantillasCorreo plantillas = new PlantillasCorreo();

    @Test
    void elMarcoLlevaElColorElLogotipoYLaRespuestaDeLaEntidad() {
        MarcaCorreo marca = new MarcaCorreo("Cofradía de prueba", "#123abc", "https://ejemplo.test/logo.png",
                "secretaria@ejemplo.test");

        PlantillasCorreo.Renderizado cuerpo = plantillas.renderizar("prueba", Map.of("nombrePersona", "Ana"), marca);

        assertThat(cuerpo.html()).contains("background-color:#123abc").contains("src=\"https://ejemplo.test/logo.png\"")
                .contains("alt=\"Cofradía de prueba\"").contains("Si respondes, tu mensaje le llegará a Cofradía de prueba.")
                .contains("Hola, Ana.");
        assertThat(cuerpo.texto()).startsWith("Cofradía de prueba").contains("Hola, Ana.")
                .contains("Si respondes").doesNotContain("<");
    }

    @Test
    void sinMarcaPropiaSeUsanLosValoresDeMananta() {
        MarcaCorreo marca = new MarcaCorreo("Corporación", "red;background:url(x)", "http://inseguro.test/l.png", " ");

        PlantillasCorreo.Renderizado cuerpo = plantillas.renderizar("prueba", Map.of("nombrePersona", "Ana"), marca);

        assertThat(marca.colorPrimario()).isEqualTo(MarcaCorreo.COLOR_MANANTA);
        assertThat(marca.logotipoUrl()).as("solo HTTPS").isNull();
        assertThat(marca.responderA()).isNull();
        assertThat(cuerpo.html()).contains("background-color:" + MarcaCorreo.COLOR_MANANTA).doesNotContain("<img")
                .contains("No respondas a este mensaje");
    }

    @Test
    void lasVariablesSeEscapanEnElHtml() {
        MarcaCorreo marca = MarcaCorreo.deNombre("<b>Entidad</b>");

        PlantillasCorreo.Renderizado cuerpo = plantillas.renderizar("prueba",
                Map.of("nombrePersona", "<script>alert(1)</script>"), marca);

        assertThat(cuerpo.html()).doesNotContain("<script>").doesNotContain("<b>Entidad")
                .contains("&lt;script&gt;").contains("&lt;b&gt;Entidad&lt;/b&gt;");
    }

    @Test
    void soloAdmitePlantillasPorNombreSimple() {
        MarcaCorreo marca = MarcaCorreo.deNombre("Entidad");
        assertThatThrownBy(() -> plantillas.renderizar("../application", Map.of(), marca))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> plantillas.renderizar("marco", Map.of(), marca))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> plantillas.texto("no.existe")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void elRemitenteLlevaElNombreDeLaEntidad() {
        assertThat(plantillas.texto("remitente", "Cofradía de prueba")).isEqualTo("Cofradía de prueba vía Mananta");
    }

    @Test
    void laEsperaEntreIntentosEsExponencialConTope() {
        PropiedadesCorreo propiedades = new PropiedadesCorreo("no-reply@ejemplo.test", 50, 2, 8,
                Duration.ofMinutes(1), Duration.ofHours(6), Duration.ofMinutes(15), Duration.ofDays(90));

        assertThat(propiedades.esperaTras(1)).isEqualTo(Duration.ofMinutes(1));
        assertThat(propiedades.esperaTras(2)).isEqualTo(Duration.ofMinutes(2));
        assertThat(propiedades.esperaTras(5)).isEqualTo(Duration.ofMinutes(16));
        assertThat(propiedades.esperaTras(20)).isEqualTo(Duration.ofHours(6));
        assertThatThrownBy(() -> new PropiedadesCorreo("x@ejemplo.test", 0, 2, 8, Duration.ofMinutes(1),
                Duration.ofHours(6), Duration.ofMinutes(15), Duration.ofDays(90)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
