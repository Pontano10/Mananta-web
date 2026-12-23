package es.mananta.entidad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.List;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Registro de actividades de tratamiento y cláusula informativa de la entidad (S44). */
class PrivacidadEntidadIT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/entidad/privacidad";

    @Test
    void elRegistroRecogeLaEntidadYSoloLosModulosQueUsa() throws Exception {
        jdbc.update("UPDATE entidad SET cif = 'G14000000', email_contacto = 'secretaria@ejemplo.test' WHERE id = ?",
                entidadB);
        Navegador administrador = personaCon(entidadB, "CONFIGURACION:VER");

        MvcResult r = administrador.hacer(get(BASE + "/registro-actividades"));

        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(r.getResponse().getContentType()).isEqualTo(MediaType.APPLICATION_PDF_VALUE);
        String texto;
        try (var pdf = Loader.loadPDF(r.getResponse().getContentAsByteArray())) {
            texto = new PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
        }
        assertThat(texto).contains("Registro de actividades de tratamiento", "Cofradía B de prueba", "G14000000",
                "secretaria@ejemplo.test", "Censo de hermanos", "Cuotas, cobros y contabilidad", "Convocatorias y actas",
                "creencias religiosas");
        assertThat(texto).as("con los módulos opcionales apagados").doesNotContain("Reservas de espacios",
                "modelo 182");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'entidad.registro_actividades'"
                + " AND entidad_id = ?", Long.class, entidadB)).isEqualTo(1);
    }

    @Test
    void cualquierMiembroLeeLaClausulaDeSuEntidad() throws Exception {
        MvcResult r = deA.hacer(get(BASE + "/clausula"));

        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        String json = r.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(json, "$.responsable")).isEqualTo("Corporación A de prueba");
        assertThat((String) JsonPath.read(json, "$.tipo")).isEqualTo("CORPORACION");
        assertThat((String) JsonPath.read(json, "$.encargado")).isNotBlank();
        assertThat((List<?>) JsonPath.read(json, "$.modulosOpcionales")).isEmpty();
        assertThat(json).doesNotContain("Cofradía B");
    }

    private Navegador personaCon(UUID entidad, String... permisos) throws Exception {
        String codigo = "P_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID perfil = UUID.randomUUID();
        jdbc.update("INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable) VALUES (?, ?, ?, ?, 'PERSONALIZADO', true)",
                perfil, entidad, codigo, codigo);
        for (String permiso : permisos) {
            String[] partes = permiso.split(":");
            jdbc.update("INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), entidad, perfil, partes[0], partes[1]);
        }
        Persona persona = Persona.nueva("Persona con " + String.join(",", permisos), "hermano");
        UUID usuario = datos.usuarioEn(persona, entidad);
        datos.perfil(usuario, entidad, codigo);
        return entrar(persona, entidad);
    }
}
