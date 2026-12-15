package es.mananta.censo;

import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import es.mananta.censo.api.CampoSolicitud;
import es.mananta.censo.api.EstadoSolicitud;
import es.mananta.comun.cifrado.CampoCifrado;
import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Cambio de datos que un hermano pide a Secretaría desde su portal (S20). Guarda solo los campos
 * propuestos (teléfono y dirección cifrados, como en la ficha). Solo se resuelve una vez.
 */
@Entity
@Table(name = "solicitud_cambio_datos")
class SolicitudCambioDatos extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "hermano_id", nullable = false, updatable = false)
    private UUID hermanoId;

    @Column(name = "solicitado_por", nullable = false, updatable = false)
    private UUID solicitadoPor;

    @Column(nullable = false)
    private String campos;

    private String email;

    @Convert(converter = CampoCifrado.class)
    private String telefono;

    @Convert(converter = CampoCifrado.class)
    private String direccion;

    @Convert(converter = CampoCifrado.class)
    @Column(name = "codigo_postal")
    private String codigoPostal;

    private String localidad;

    private String provincia;

    private String comentario;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoSolicitud estado;

    @Column(name = "motivo_rechazo")
    private String motivoRechazo;

    @Column(name = "resuelta_por")
    private UUID resueltaPor;

    @Column(name = "creada_en", nullable = false, updatable = false)
    private Instant creadaEn;

    @Column(name = "resuelta_en")
    private Instant resueltaEn;

    @Version
    private long version;

    protected SolicitudCambioDatos() {
    }

    SolicitudCambioDatos(UUID hermanoId, UUID solicitadoPor, Map<CampoSolicitud, String> propuestos,
            String comentario) {
        this.id = UUID.randomUUID();
        this.hermanoId = hermanoId;
        this.solicitadoPor = solicitadoPor;
        this.campos = String.join(",", propuestos.keySet().stream().map(CampoSolicitud::nombre).toList());
        this.email = propuestos.get(CampoSolicitud.EMAIL);
        this.telefono = propuestos.get(CampoSolicitud.TELEFONO);
        this.direccion = propuestos.get(CampoSolicitud.DIRECCION);
        this.codigoPostal = propuestos.get(CampoSolicitud.CODIGO_POSTAL);
        this.localidad = propuestos.get(CampoSolicitud.LOCALIDAD);
        this.provincia = propuestos.get(CampoSolicitud.PROVINCIA);
        this.comentario = comentario;
        this.estado = EstadoSolicitud.PENDIENTE;
        this.creadaEn = Instant.now();
    }

    /** Campos propuestos con su valor ({@code null} = quitar el dato), en el orden de {@link CampoSolicitud}. */
    Map<CampoSolicitud, String> propuestos() {
        Map<CampoSolicitud, String> valores = new EnumMap<>(CampoSolicitud.class);
        for (String nombre : nombresDeCampos()) {
            CampoSolicitud campo = CampoSolicitud.deNombre(nombre);
            valores.put(campo, switch (campo) {
                case EMAIL -> email;
                case TELEFONO -> telefono;
                case DIRECCION -> direccion;
                case CODIGO_POSTAL -> codigoPostal;
                case LOCALIDAD -> localidad;
                case PROVINCIA -> provincia;
            });
        }
        return valores;
    }

    List<String> nombresDeCampos() {
        return campos.isEmpty() ? List.of() : Arrays.asList(campos.split(","));
    }

    void resolver(EstadoSolicitud estado, UUID quien, String motivo) {
        this.estado = estado;
        this.resueltaPor = quien;
        this.motivoRechazo = motivo;
        this.resueltaEn = Instant.now();
    }

    UUID getId() {
        return id;
    }

    UUID getHermanoId() {
        return hermanoId;
    }

    UUID getSolicitadoPor() {
        return solicitadoPor;
    }

    String getComentario() {
        return comentario;
    }

    EstadoSolicitud getEstado() {
        return estado;
    }

    String getMotivoRechazo() {
        return motivoRechazo;
    }

    Instant getCreadaEn() {
        return creadaEn;
    }

    Instant getResueltaEn() {
        return resueltaEn;
    }
}
