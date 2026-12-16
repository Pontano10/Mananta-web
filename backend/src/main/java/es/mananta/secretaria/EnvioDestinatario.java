package es.mananta.secretaria;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Enlace personal de un hermano en un envío (S26). Del token solo se guarda su SHA-256; los contadores y las
 * fechas de acceso alimentan el registro.
 */
@Entity
@Table(name = "envio_destinatario")
class EnvioDestinatario extends EntidadScoped {

    @Id
    private UUID id;

    @Column(name = "envio_id", nullable = false, updatable = false)
    private UUID envioId;

    @Column(name = "hermano_id", nullable = false, updatable = false)
    private UUID hermanoId;

    @Column(nullable = false, updatable = false)
    private int numero;

    @Column(nullable = false, updatable = false)
    private String nombre;

    @Column(name = "email_huella", nullable = false, updatable = false)
    private String emailHuella;

    @Column(name = "token_hash", nullable = false, updatable = false)
    private byte[] tokenHash;

    @Column(name = "caduca_el", nullable = false, updatable = false)
    private LocalDate caducaEl;

    @Column(name = "correo_id")
    private UUID correoId;

    @Column(name = "revocado_en")
    private Instant revocadoEn;

    @Column(name = "reemplazado_por")
    private UUID reemplazadoPor;

    @Column(name = "primer_acceso")
    private Instant primerAcceso;

    @Column(name = "ultimo_acceso")
    private Instant ultimoAcceso;

    @Column(nullable = false)
    private int consultas;

    @Column(nullable = false)
    private int descargas;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    protected EnvioDestinatario() {
    }

    EnvioDestinatario(UUID envioId, UUID hermanoId, int numero, String nombre, String emailHuella, byte[] tokenHash,
            LocalDate caducaEl) {
        this.id = UUID.randomUUID();
        this.envioId = envioId;
        this.hermanoId = hermanoId;
        this.numero = numero;
        this.nombre = nombre;
        this.emailHuella = emailHuella;
        this.tokenHash = tokenHash.clone();
        this.caducaEl = caducaEl;
        this.creado = Instant.now();
    }

    void anotarCorreo(UUID correoId) {
        this.correoId = correoId;
    }

    void revocar() {
        if (revocadoEn == null) {
            revocadoEn = Instant.now();
        }
    }

    void reemplazar(UUID nuevo) {
        revocar();
        this.reemplazadoPor = nuevo;
    }

    void anotarAcceso(boolean descarga) {
        Instant ahora = Instant.now();
        if (primerAcceso == null) {
            primerAcceso = ahora;
        }
        ultimoAcceso = ahora;
        if (descarga) {
            descargas++;
        } else {
            consultas++;
        }
    }

    boolean revocado() {
        return revocadoEn != null;
    }

    UUID getId() {
        return id;
    }

    UUID getEnvioId() {
        return envioId;
    }

    UUID getHermanoId() {
        return hermanoId;
    }

    int getNumero() {
        return numero;
    }

    String getNombre() {
        return nombre;
    }

    String getEmailHuella() {
        return emailHuella;
    }

    LocalDate getCaducaEl() {
        return caducaEl;
    }

    UUID getCorreoId() {
        return correoId;
    }

    Instant getRevocadoEn() {
        return revocadoEn;
    }

    UUID getReemplazadoPor() {
        return reemplazadoPor;
    }

    Instant getPrimerAcceso() {
        return primerAcceso;
    }

    Instant getUltimoAcceso() {
        return ultimoAcceso;
    }

    int getConsultas() {
        return consultas;
    }

    int getDescargas() {
        return descargas;
    }
}
