package es.mananta.entidad;

import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.pdf.DocumentoPdf;
import es.mananta.entidad.api.ClausulaPrivacidad;
import es.mananta.entidad.api.DatosEntidad;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.entidad.api.ModuloOpcional;

/**
 * Registro de actividades de tratamiento (RGPD art. 30.1) y datos de la cláusula informativa (art. 13) de la
 * entidad activa (S44). La entidad es la responsable; Mananta, el encargado. Los textos viven en
 * {@code i18n/privacidad.properties} y deben revisarse con un asesor.
 */
@Service
public class PrivacidadEntidadService {

    private static final Locale ES = Locale.forLanguageTag("es");
    private static final ResourceBundle TEXTOS = ResourceBundle.getBundle("i18n.privacidad", ES);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", ES);
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final EntidadService entidades;
    private final ModuloService modulos;
    private final Auditor auditor;
    private final String encargado;
    private final String contactoEncargado;

    PrivacidadEntidadService(EntidadService entidades, ModuloService modulos, Auditor auditor,
            @Value("${mananta.privacidad.encargado.nombre:Mananta}") String encargado,
            @Value("${mananta.privacidad.encargado.contacto:}") String contactoEncargado) {
        this.entidades = entidades;
        this.modulos = modulos;
        this.auditor = auditor;
        this.encargado = encargado;
        this.contactoEncargado = contactoEncargado;
    }

    /** Datos que necesita la cláusula informativa del portal. */
    @Transactional(readOnly = true)
    public ClausulaPrivacidad clausula() {
        EntidadDetalle e = entidadActiva();
        DatosEntidad d = e.datos();
        return new ClausulaPrivacidad(d.nombre(), d.cif(), domicilio(d), d.emailContacto(), e.tipo(),
                modulos.activos(), encargado, vacio(contactoEncargado));
    }

    /** Registro de actividades en PDF, con las actividades de los módulos que la entidad usa. */
    @Transactional
    public byte[] registroActividades() {
        EntidadDetalle e = entidadActiva();
        DatosEntidad d = e.datos();
        List<ModuloOpcional> activos = modulos.activos();
        List<DocumentoPdf.Bloque> bloques = new ArrayList<>();
        bloques.add(new DocumentoPdf.Texto(texto("intro", d.nombre(), FECHA.format(LocalDate.now(MADRID)))));
        bloques.add(new DocumentoPdf.Seccion(texto("seccion.responsable")));
        bloques.add(new DocumentoPdf.Datos(List.of(
                new DocumentoPdf.Dato(texto("dato.nombre"), d.nombre()),
                new DocumentoPdf.Dato(texto("dato.cif"), valor(d.cif())),
                new DocumentoPdf.Dato(texto("dato.domicilio"), valor(domicilio(d))),
                new DocumentoPdf.Dato(texto("dato.contacto"), valor(d.emailContacto())),
                new DocumentoPdf.Dato(texto("dato.dpd"), texto("dpd.no")))));
        bloques.add(new DocumentoPdf.Seccion(texto("seccion.encargado")));
        bloques.add(new DocumentoPdf.Texto(texto("encargado", encargado, valor(vacio(contactoEncargado)))));
        String especial = texto("especial." + e.tipo().name());
        List<String> actividades = new ArrayList<>(List.of("censo", "tesoreria", "comunicacion", "secretaria"));
        if (activos.contains(ModuloOpcional.RESERVAS)) {
            actividades.add("reservas");
        }
        if (activos.contains(ModuloOpcional.DONATIVOS)) {
            actividades.add("donativos");
        }
        actividades.add("accesos");
        int n = 1;
        for (String a : actividades) {
            String clave = "actividad." + a + ".";
            bloques.add(new DocumentoPdf.Seccion(n++ + ". " + texto(clave + "titulo")));
            String base = a.equals("censo")
                    ? texto(clave + "base", especial.isBlank() ? "" : " " + especial) : texto(clave + "base");
            bloques.add(new DocumentoPdf.Datos(List.of(
                    new DocumentoPdf.Dato(texto("dato.finalidad"), texto(clave + "finalidad")),
                    new DocumentoPdf.Dato(texto("dato.base"), base),
                    new DocumentoPdf.Dato(texto("dato.interesados"), texto(clave + "interesados")),
                    new DocumentoPdf.Dato(texto("dato.categorias"), texto(clave + "categorias")),
                    new DocumentoPdf.Dato(texto("dato.destinatarios"), texto(clave + "destinatarios")),
                    new DocumentoPdf.Dato(texto("dato.transferencias"), texto("transferencias.ninguna")),
                    new DocumentoPdf.Dato(texto("dato.plazo"), texto(clave + "plazo")))));
        }
        bloques.add(new DocumentoPdf.Seccion(texto("seccion.medidas")));
        bloques.add(new DocumentoPdf.Texto(texto("medidas")));
        byte[] pdf = DocumentoPdf.generar(new DocumentoPdf.Documento(
                new DocumentoPdf.Membrete(d.nombre(), d.cif() == null ? null : texto("dato.cif") + " " + d.cif(), null),
                texto("titulo"), null, bloques, texto("pie", d.nombre()), texto("pagina")));
        auditor.registrar("entidad.registro_actividades", "entidad", e.id(), Map.of());
        return pdf;
    }

    private EntidadDetalle entidadActiva() {
        UUID id = ContextoEntidad.entidadActivaObligatoria();
        return entidades.detalle(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static String domicilio(DatosEntidad d) {
        List<String> partes = new ArrayList<>();
        for (String p : new String[] {d.direccion(), d.codigoPostal(), d.localidad(), d.provincia()}) {
            if (p != null && !p.isBlank()) {
                partes.add(p.strip());
            }
        }
        return partes.isEmpty() ? null : String.join(", ", partes);
    }

    private static String vacio(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    private static String valor(String texto) {
        return texto == null ? "—" : texto;
    }

    static String texto(String clave, Object... argumentos) {
        String plantilla = TEXTOS.containsKey(clave) ? TEXTOS.getString(clave) : clave;
        return argumentos.length == 0 ? plantilla : new MessageFormat(plantilla, ES).format(argumentos);
    }
}
