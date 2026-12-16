package es.mananta.comun.correo;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.multientidad.ContextoEntidad;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

/**
 * Correo de la entidad activa. {@link #encolar} no envía nada: renderiza la plantilla con la marca de
 * la entidad y deja el correo en la cola ({@code correo_saliente}) dentro de la transacción de quien
 * llama. Si esa transacción se deshace, el correo no sale. Lo envía {@link EnvioCorreos}.
 */
@Service
public class ServicioCorreo {

    private static final int LONGITUD_DIRECCION = 320;
    private static final int LONGITUD_ASUNTO = 255;
    private static final int LONGITUD_REMITENTE = 250;

    private final CorreoSalienteRepository correos;
    private final PlantillasCorreo plantillas;
    private final ProveedorMarcaCorreo marcas;
    private final ServicioFicheros ficheros;
    private final Auditor auditor;

    ServicioCorreo(CorreoSalienteRepository correos, PlantillasCorreo plantillas, ProveedorMarcaCorreo marcas,
            ServicioFicheros ficheros, Auditor auditor) {
        this.auditor = auditor;
        this.correos = correos;
        this.plantillas = plantillas;
        this.marcas = marcas;
        this.ficheros = ficheros;
    }

    /**
     * Pone un correo en la cola de la entidad activa y devuelve su identificador.
     *
     * @throws ExcepcionNegocio {@code validacion} si la dirección o el asunto no son válidos;
     *     {@code no_encontrado} si un adjunto no es un fichero de la entidad activa
     */
    @Transactional
    public UUID encolar(CorreoNuevo correo) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        String para = direccion(correo.para());
        String asunto = asunto(correo.asunto());
        for (UUID adjunto : correo.adjuntos()) {
            if (ficheros.paraAdjuntar(adjunto).isEmpty()) {
                throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
            }
        }
        MarcaCorreo marca = marcas.marcaDe(entidad);
        PlantillasCorreo.Renderizado cuerpo = plantillas.renderizar(correo.plantilla(), correo.variables(), marca);
        String remitente = recortar(plantillas.texto("remitente", marca.nombre()), LONGITUD_REMITENTE);
        String responderA = marca.responderA() == null ? null : direccion(marca.responderA());
        UUID id = correos.save(new CorreoSaliente(para, remitente, responderA, asunto, cuerpo.html(), cuerpo.texto(),
                correo.adjuntos())).getId();
        // Sin la dirección ni el asunto: la auditoría no guarda datos personales.
        auditor.registrar("correo.encolar", "correo", id,
                Map.of("plantilla", correo.plantilla(), "adjuntos", correo.adjuntos().size()));
        return id;
    }

    /** Texto fijo de los correos ({@code correo/mensajes.properties}), p. ej. para el asunto. */
    public String texto(String clave, Object... parametros) {
        return plantillas.texto(clave, parametros);
    }

    /** Estado de un correo de la entidad activa. */
    @Transactional(readOnly = true)
    public Optional<EstadoCorreo> estado(UUID id) {
        return correos.findById(id).map(CorreoSaliente::getEstado);
    }

    /** Estado de varios correos de la entidad activa (los que no existen o ya se purgaron no aparecen). */
    @Transactional(readOnly = true)
    public java.util.Map<UUID, EstadoCorreo> estados(java.util.Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return java.util.Map.of();
        }
        return correos.findAllById(ids).stream()
                .collect(java.util.stream.Collectors.toMap(CorreoSaliente::getId, CorreoSaliente::getEstado));
    }

    /** Una sola dirección, sin nombre visible ni grupos, con sintaxis estricta. */
    /** Si {@link #encolar} aceptaría la dirección (para saltar las no válidas en un envío masivo). */
    public static boolean direccionValida(String valor) {
        try {
            direccion(valor);
            return true;
        } catch (ExcepcionNegocio e) {
            return false;
        }
    }

    private static String direccion(String valor) {
        String direccion = valor == null ? "" : valor.strip();
        try {
            InternetAddress analizada = new InternetAddress(direccion, true);
            analizada.validate();
            if (analizada.isGroup() || analizada.getPersonal() != null
                    || !analizada.getAddress().equals(direccion) || direccion.length() > LONGITUD_DIRECCION) {
                throw new AddressException("Formato no admitido");
            }
            return direccion;
        } catch (AddressException e) {
            throw new ExcepcionNegocio(CodigoError.VALIDACION, "La dirección de correo no es válida.");
        }
    }

    private static String asunto(String valor) {
        String asunto = valor.strip();
        if (asunto.isEmpty() || asunto.chars().anyMatch(Character::isISOControl)) {
            throw new ExcepcionNegocio(CodigoError.VALIDACION, "El asunto del correo no es válido.");
        }
        return recortar(asunto, LONGITUD_ASUNTO);
    }

    private static String recortar(String texto, int maximo) {
        return texto.length() <= maximo ? texto : texto.substring(0, maximo);
    }
}
