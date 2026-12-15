package es.mananta.comun.html;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

/** Saneado del texto con formato (S21): lo peligroso desaparece y lo permitido se conserva. */
class SaneadorHtmlTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        "<script>alert(1)</script><p>Hola</p>                | script",
        "<p onclick=\"alert(1)\">Hola</p>                     | onclick",
        "<img src=x onerror=alert(1)><p>Hola</p>             | onerror",
        "<a href=\"javascript:alert(1)\">x</a><p>Hola</p>    | javascript",
        "<p style=\"background:url(x)\">Hola</p>             | style",
        "<iframe src=\"https://malo\"></iframe><p>Hola</p>   | iframe",
        "<a href=\"http://inseguro.org\">x</a><p>Hola</p>    | http://",
        "<svg><script>alert(1)</script></svg><p>Hola</p>     | svg",
        "<form action=\"https://x\"><input></form><p>Hola</p> | form",
        "<p>Hola<!-- comentario --></p>                      | comentario",
    })
    void loPeligrosoDesaparece(String entrada, String prohibido) {
        String limpio = SaneadorHtml.sanear(entrada);
        assertThat(limpio).doesNotContainIgnoringCase(prohibido).contains("Hola");
    }

    @Test
    void loPermitidoSeConserva() {
        String entrada = "<h3>Aviso</h3><p><strong>Negrita</strong>, <em>cursiva</em> y <u>subrayado</u><br>línea</p>"
                + "<ul><li>Uno</li></ul><ol><li>Dos</li></ol>"
                + "<p><a href=\"https://ejemplo.org/a?b=1\">web</a> y <a href=\"mailto:secretaria@ejemplo.org\">correo</a></p>";
        String limpio = SaneadorHtml.sanear(entrada);
        assertThat(limpio).contains("<h3>Aviso</h3>", "<strong>Negrita</strong>", "<em>cursiva</em>", "<u>subrayado</u>",
                "<br />", "<ul><li>Uno</li></ul>", "<ol><li>Dos</li></ol>", "href=\"https://ejemplo.org/a?b&#61;1\"",
                "href=\"mailto:secretaria&#64;ejemplo.org\"", "rel=\"noopener noreferrer nofollow\"");
    }

    @Test
    void sinTextoQuedaVacio() {
        assertThat(SaneadorHtml.sanear(null)).isEmpty();
        assertThat(SaneadorHtml.sanear("   ")).isEmpty();
        assertThat(SaneadorHtml.sanear("<p><br></p>")).isEmpty();
        assertThat(SaneadorHtml.sanear("<script>solo esto</script>")).isEmpty();
    }

    @Test
    void elTextoPlanoSeparaLosBloquesYDecodificaEntidades() {
        String html = SaneadorHtml.sanear("<h3>Título</h3><p>Uno &amp; dos &lt;tres&gt;</p><ul><li>A</li><li>B</li></ul>");
        assertThat(SaneadorHtml.textoPlano(html)).isEqualTo("Título\nUno & dos <tres>\nA\nB");
    }

    @Test
    void elExtractoSeRecorta() {
        assertThat(SaneadorHtml.extracto("<p>abcdefghij</p>", 5)).isEqualTo("abcd…");
        assertThat(SaneadorHtml.extracto("<p>abc</p>", 5)).isEqualTo("abc");
    }
}
