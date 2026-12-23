package es.mananta.facturacion;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.function.BiFunction;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.validacion.Identificadores;
import es.mananta.facturacion.RegistroXml.Anterior;
import es.mananta.facturacion.RegistroXml.IdFactura;
import es.mananta.facturacion.RegistroXml.Registro;
import es.mananta.facturacion.RegistroXml.Sistema;

/**
 * Cadena de registros de la entidad (S43). Quien emite, rectifica o anula abre antes la cadena, que bloquea su fila
 * hasta confirmar: así la numeración no deja huecos y cada registro lleva la huella del anterior aunque dos personas
 * facturen a la vez. Todo ocurre en la transacción de quien llama.
 */
@Component
class LibroRegistros {

    private final JdbcClient jdbc;
    private final Cifrador cifrador;
    private final PropiedadesFacturacion propiedades;

    LibroRegistros(JdbcClient jdbc, Cifrador cifrador, PropiedadesFacturacion propiedades) {
        this.jdbc = jdbc;
        this.cifrador = cifrador;
        this.propiedades = propiedades;
    }

    /** Cadena bloqueada: {@code momento} es la hora de los registros que se añadan ahora. */
    record Cadena(UUID entidad, String entorno, long secuencia, Anterior anterior, Instant momento) {

        /** Fecha de expedición: la del momento del registro, en España. */
        LocalDate hoy() {
            return momento.atZone(RegistroXml.MADRID).toLocalDate();
        }
    }

    String entorno() {
        return propiedades.entorno().name();
    }

    Cadena abrir(UUID entidad) {
        jdbc.sql("INSERT INTO factura_cadena (entidad_id, entorno) VALUES (:e, :t) ON CONFLICT DO NOTHING")
                .param("e", entidad).param("t", entorno()).update();
        return jdbc.sql("""
                SELECT secuencia, ultimo_nif, ultimo_numero, ultima_fecha, ultima_huella, ultimo_momento
                  FROM factura_cadena WHERE entidad_id = :e AND entorno = :t FOR UPDATE""")
                .param("e", entidad).param("t", entorno())
                .query((rs, n) -> {
                    // La hora se toma con la fila ya bloqueada y nunca retrocede respecto al registro anterior.
                    Instant ahora = Instant.now().truncatedTo(ChronoUnit.SECONDS);
                    OffsetDateTime ultimo = rs.getObject("ultimo_momento", OffsetDateTime.class);
                    Instant momento = ultimo != null && ultimo.toInstant().isAfter(ahora) ? ultimo.toInstant() : ahora;
                    String huella = rs.getString("ultima_huella");
                    Anterior anterior = huella == null ? null : new Anterior(new IdFactura(rs.getString("ultimo_nif"),
                            rs.getString("ultimo_numero"), rs.getObject("ultima_fecha", LocalDate.class)), huella);
                    return new Cadena(entidad, entorno(), rs.getLong("secuencia"), anterior, momento);
                }).single();
    }

    /** Siguiente número de la serie en el año: {@code F-2026-0001}. */
    String numerar(Cadena cadena, String serie) {
        int anio = cadena.hoy().getYear();
        int numero = jdbc.sql("""
                INSERT INTO factura_serie (entidad_id, entorno, serie, anio, ultimo) VALUES (:e, :t, :s, :a, 1)
                ON CONFLICT (entidad_id, entorno, serie, anio) DO UPDATE SET ultimo = factura_serie.ultimo + 1
                RETURNING ultimo""")
                .param("e", cadena.entidad()).param("t", cadena.entorno()).param("s", serie).param("a", anio)
                .query(Integer.class).single();
        return "%s-%d-%04d".formatted(serie, anio, numero);
    }

    void alta(Cadena cadena, UUID factura, RegistroXml.Alta alta) {
        anexar(cadena, factura, "ALTA", alta.id(), (anterior, sistema) ->
                RegistroXml.alta(alta, anterior, sistema, cadena.momento()));
    }

    void anulacion(Cadena cadena, UUID factura, RegistroXml.Anulacion anulacion) {
        anexar(cadena, factura, "ANULACION", anulacion.id(), (anterior, sistema) ->
                RegistroXml.anulacion(anulacion, anterior, sistema, cadena.momento()));
    }

    /** Una sola vez por cadena abierta: la secuencia y la huella anterior son las de la fila bloqueada. */
    private void anexar(Cadena cadena, UUID factura, String tipo, IdFactura id,
            BiFunction<Anterior, Sistema, Registro> generar) {
        // El número de instalación identifica la facturación de esta entidad y no se repite entre entidades ni entornos.
        Sistema sistema = new Sistema(propiedades.productor().nombre().strip(), Identificadores.normalizarDocumento(propiedades.productor().nif()),
                propiedades.idSistema(), propiedades.version(), cadena.entidad() + "-" + cadena.entorno());
        Registro registro = generar.apply(cadena.anterior(), sistema);
        long secuencia = cadena.secuencia() + 1;
        OffsetDateTime momento = cadena.momento().atOffset(ZoneOffset.UTC);
        jdbc.sql("""
                INSERT INTO factura_registro (id, entidad_id, entorno, secuencia, factura_id, tipo, momento, huella,
                       huella_anterior, xml_cifrado)
                VALUES (:id, :e, :t, :s, :f, :tipo, :m, :h, :ha, :x)""")
                .param("id", UUID.randomUUID()).param("e", cadena.entidad()).param("t", cadena.entorno())
                .param("s", secuencia).param("f", factura).param("tipo", tipo).param("m", momento)
                .param("h", registro.huella())
                .param("ha", cadena.anterior() == null ? null : cadena.anterior().huella())
                .param("x", cifrador.cifrar(registro.xml())).update();
        int filas = jdbc.sql("""
                UPDATE factura_cadena SET secuencia = :s, ultimo_nif = :nif, ultimo_numero = :num, ultima_fecha = :fe,
                       ultima_huella = :h, ultimo_momento = :m
                 WHERE entidad_id = :e AND entorno = :t AND secuencia = :s - 1""")
                .param("s", secuencia).param("nif", id.nif()).param("num", id.numero()).param("fe", id.fecha())
                .param("h", registro.huella()).param("m", momento).param("e", cadena.entidad())
                .param("t", cadena.entorno()).update();
        if (filas != 1) {
            throw new IllegalStateException("La cadena de facturación ha cambiado con la fila bloqueada");
        }
    }
}
