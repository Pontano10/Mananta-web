package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Retención de las remesas SEPA (S44): fichero e IBAN fuera a los 14 meses del cobro, lo contable se queda. */
class PurgaRemesasIT extends PruebaAccesoCruzado {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    @Autowired
    private PurgaRemesas purga;

    @Test
    void aLosCatorceMesesSeBorranElFicheroYLosIbanYLaDescargaLoExplica() throws Exception {
        Persona persona = Persona.nueva("Tesorería S44", "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA);
        String codigo = "P_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID perfil = UUID.randomUUID();
        jdbc.update("INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable) VALUES (?, ?, ?, ?, 'PERSONALIZADO', true)",
                perfil, entidadA, codigo, codigo);
        jdbc.update("INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel) VALUES (?, ?, ?, 'TESORERIA', 'EDITAR')",
                UUID.randomUUID(), entidadA, perfil);
        datos.perfil(usuario, entidadA, codigo);
        Navegador tesoreria = entrar(persona, entidadA);

        LocalDate hoy = LocalDate.now(MADRID);
        UUID vieja = remesa(usuario, hoy.minusMonths(14).minusDays(1), 1);
        UUID reciente = remesa(usuario, hoy.minusMonths(14), 2);

        assertThat(purga.purgar(hoy)).isGreaterThanOrEqualTo(1);

        Map<String, Object> v = jdbc.queryForMap("SELECT xml_cifrado, xml_huella, datos_purgados_el, total FROM remesa"
                + " WHERE id = ?", vieja);
        assertThat(v.get("xml_cifrado")).isNull();
        assertThat(v.get("xml_huella")).as("la huella se conserva").isNotNull();
        assertThat(v.get("datos_purgados_el")).isNotNull();
        Map<String, Object> a = jdbc.queryForMap("SELECT iban_cifrado, iban_final, titular, importe FROM remesa_adeudo"
                + " WHERE remesa_id = ?", vieja);
        assertThat(a.get("iban_cifrado")).isNull();
        assertThat(a.get("iban_final")).isEqualTo("1332");
        assertThat(jdbc.queryForObject("SELECT xml_cifrado IS NOT NULL FROM remesa WHERE id = ?", Boolean.class, reciente))
                .as("la de justo 14 meses aún no").isTrue();

        MvcResult xml = tesoreria.hacer(get("/api/tesoreria/remesas/" + vieja + "/xml"));
        assertThat(xml.getResponse().getStatus()).isEqualTo(409);
        assertThat((String) JsonPath.read(xml.getResponse().getContentAsString(), "$.error")).isEqualTo("remesa_purgada");
        assertThat(purga.purgar(hoy)).as("idempotente").isZero();
    }

    private UUID remesa(UUID usuario, LocalDate fechaCobro, int numero) {
        UUID id = UUID.randomUUID();
        int anio = 1990 + (int) (Math.random() * 30);
        jdbc.update("""
                INSERT INTO remesa (id, entidad_id, anio, numero, referencia, forma_envio, fecha_cobro, hasta, adeudos, recibos,
                    total, msg_id, acreedor_nombre, xml_cifrado, xml_huella, creado_por)
                VALUES (?, ?, ?, ?, ?, 'FICHERO_SEPA', ?, ?, 1, 1, 10, ?, 'Entidad', 'v1:no:real', 'huella', ?)""",
                id, entidadA, anio, numero, "R-" + numero, fechaCobro, fechaCobro, "MSG-" + id.toString().substring(0, 20), usuario);
        UUID categoria = UUID.randomUUID();
        jdbc.update("INSERT INTO categoria_cuota (id, entidad_id, nombre, orden, por_defecto) VALUES (?, ?, ?, 9, false)",
                categoria, entidadA, "Cat " + numero);
        UUID pagador = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO hermano (id, entidad_id, numero, nombre, apellido1, nombre_busqueda, fecha_alta, fecha_antiguedad,
                    categoria_cuota_id) VALUES (?, ?, ?, 'Pagador', 'Prueba', 'pagador prueba', ?, ?, ?)""",
                pagador, entidadA, 900 + numero, fechaCobro, fechaCobro, categoria);
        UUID mandato = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO mandato_sepa (id, entidad_id, hermano_id, referencia, fecha_firma, iban_huella_firma)
                VALUES (?, ?, ?, ?, ?, 'huella')""", mandato, entidadA, pagador, "M-" + numero, fechaCobro);
        jdbc.update("""
                INSERT INTO remesa_adeudo (id, entidad_id, remesa_id, orden, pagador_id, mandato_id, mandato_referencia,
                    mandato_fecha_firma, secuencia, titular, iban_cifrado, iban_final, end_to_end_id, concepto, importe)
                VALUES (?, ?, ?, 1, ?, ?, 'M-1', ?, 'FRST', 'Titular', 'v1:no:real', '1332', 'E2E-1', 'Cuota', 10)""",
                UUID.randomUUID(), entidadA, id, pagador, mandato, fechaCobro);
        return id;
    }
}
