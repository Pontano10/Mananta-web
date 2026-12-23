package es.mananta.facturacion;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import es.mananta.comun.validacion.Identificadores;

/**
 * Facturación con VeriFactu (S43), por variables {@code MANANTA_FACTURACION_*}. Apagada por defecto. Al encenderla hay
 * que dar todos los datos: si falta alguno, la aplicación no arranca (no se puede facturar sin declaración responsable
 * ni sin certificado).
 *
 * @param habilitada  interruptor de toda la aplicación
 * @param entorno     {@code PRUEBAS} (preproducción de la AEAT) o {@code PRODUCCION}
 * @param urlEnvio    otra dirección del servicio, solo en {@code PRUEBAS}
 * @param sello       el certificado es de sello electrónico (la AEAT usa otra dirección)
 * @param certificado fichero PKCS#12 con el que Mananta envía en nombre de las entidades
 * @param clave       contraseña del certificado; nunca se registra ni se devuelve
 * @param productor   quién firma la declaración responsable
 * @param idSistema   código de dos caracteres que el productor da a este sistema
 * @param version     versión del sistema declarada
 */
@ConfigurationProperties("mananta.facturacion")
public record PropiedadesFacturacion(boolean habilitada, Entorno entorno, String urlEnvio, boolean sello,
        String certificado, String clave, Productor productor, String idSistema, String version) {

    static final String NOMBRE_SISTEMA = "Mananta";

    /** Entorno de la AEAT. */
    public enum Entorno {
        PRUEBAS("https://prewww1.aeat.es", "https://prewww10.aeat.es", "https://prewww2.aeat.es"),
        PRODUCCION("https://www1.agenciatributaria.gob.es", "https://www10.agenciatributaria.gob.es",
                "https://www2.agenciatributaria.gob.es");

        private final String envio;
        private final String envioSello;
        private final String cotejo;

        Entorno(String envio, String envioSello, String cotejo) {
            this.envio = envio;
            this.envioSello = envioSello;
            this.cotejo = cotejo;
        }

        String urlCotejo() {
            return cotejo + "/wlpl/TIKE-CONT/ValidarQR";
        }
    }

    /**
     * Productor del sistema.
     *
     * @param nombre    nombre o razón social
     * @param nif       NIF
     * @param direccion dirección postal completa
     * @param fecha     fecha de la declaración responsable
     * @param lugar     lugar de la declaración responsable
     */
    public record Productor(String nombre, String nif, String direccion, LocalDate fecha, String lugar) {
    }

    public PropiedadesFacturacion {
        entorno = entorno == null ? Entorno.PRUEBAS : entorno;
        if (habilitada) {
            List<String> faltan = new ArrayList<>();
            exigir(faltan, "CERTIFICADO", !vacio(certificado) && Files.isReadable(Path.of(certificado)));
            exigir(faltan, "CERTIFICADO_CLAVE", !vacio(clave));
            exigir(faltan, "ID_SISTEMA", idSistema != null && idSistema.matches("[A-Z0-9]{2}"));
            exigir(faltan, "VERSION", !vacio(version) && version.length() <= 50);
            Productor p = productor == null ? new Productor(null, null, null, null, null) : productor;
            exigir(faltan, "PRODUCTOR_NOMBRE", !vacio(p.nombre()) && p.nombre().length() <= 120);
            exigir(faltan, "PRODUCTOR_NIF", Identificadores.esNifValido(p.nif()));
            exigir(faltan, "PRODUCTOR_DIRECCION", !vacio(p.direccion()));
            exigir(faltan, "DECLARACION_FECHA", p.fecha() != null);
            exigir(faltan, "DECLARACION_LUGAR", !vacio(p.lugar()));
            exigir(faltan, "URL_ENVIO", vacio(urlEnvio) || entorno == Entorno.PRUEBAS);
            if (!faltan.isEmpty()) {
                throw new IllegalStateException("Facturación encendida con datos que faltan o no son válidos: "
                        + String.join(", ", faltan) + " (variables MANANTA_FACTURACION_*)");
            }
        }
    }

    URI direccionEnvio() {
        String base = vacio(urlEnvio) ? (sello ? entorno.envioSello : entorno.envio)
                + "/wlpl/TIKE-CONT/ws/SistemaFacturacion/VerifactuSOAP" : urlEnvio;
        return URI.create(base);
    }

    private static void exigir(List<String> faltan, String variable, boolean bien) {
        if (!bien) {
            faltan.add("MANANTA_FACTURACION_" + variable);
        }
    }

    private static boolean vacio(String valor) {
        return valor == null || valor.isBlank();
    }

    @Override
    public String toString() {
        return "PropiedadesFacturacion[habilitada=" + habilitada + ", entorno=" + entorno + ", clave=***]";
    }
}
