package es.mananta.entidad;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import es.mananta.comun.cifrado.CampoCifrado;
import es.mananta.entidad.api.DatosEntidad;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.entidad.api.EntidadListada;
import es.mananta.entidad.api.EntidadResumen;
import es.mananta.entidad.api.EstadoEntidad;
import es.mananta.entidad.api.ReglaAntiguedad;
import es.mananta.entidad.api.TipoEntidad;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

/**
 * Corporación bíblica o cofradía. Tabla de plataforma: no extiende {@code EntidadScoped}. La da de
 * alta y la gestiona el SuperAdmin (S08). El tipo no cambia nunca después del alta.
 */
@Entity
@Table(name = "entidad")
public class Entidad {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private TipoEntidad tipo;

    @Column(nullable = false)
    private String nombre;

    @Column(nullable = false, unique = true, updatable = false)
    private String slug;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoEntidad estado;

    @Column(name = "motivo_estado")
    private String motivoEstado;

    @Column(name = "fin_prueba")
    private LocalDate finPrueba;

    private String cif;
    private String direccion;
    private String localidad;
    private String provincia;

    @Column(name = "codigo_postal")
    private String codigoPostal;

    private String telefono;

    @Column(name = "email_contacto")
    private String emailContacto;

    /** Dirección de respuesta ({@code Reply-To}) de los correos de la entidad (S10). */
    @Column(name = "email_respuesta")
    private String emailRespuesta;

    /** Nombre propio de la sede (S11); {@code null} usa el del tipo, que sale de las traducciones. */
    @Column(name = "nombre_sede")
    private String nombreSede;

    @Column(name = "logo_fichero_id")
    private UUID logoFicheroId;

    @Column(name = "color_primario")
    private String colorPrimario;

    @Column(name = "color_secundario")
    private String colorSecundario;

    @Convert(converter = CampoCifrado.class)
    @Column(name = "iban_cifrado")
    private String iban;

    @Column(name = "acreedor_sepa_id")
    private String acreedorSepa;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "inicio_ejercicio_mes", nullable = false)
    private int inicioEjercicioMes = 1;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "inicio_ejercicio_dia", nullable = false)
    private int inicioEjercicioDia = 1;

    /** Cómo se cuenta la antigüedad de los hermanos (S16). */
    @Enumerated(EnumType.STRING)
    @Column(name = "regla_antiguedad", nullable = false)
    private ReglaAntiguedad reglaAntiguedad = ReglaAntiguedad.PERIODO_ACTUAL;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    @Column(nullable = false)
    private Instant actualizado;

    protected Entidad() {
    }

    /** Entidad nueva en periodo de prueba. */
    Entidad(TipoEntidad tipo, String slug, DatosEntidad datos, LocalDate finPrueba) {
        this.id = UUID.randomUUID();
        this.tipo = tipo;
        this.slug = slug;
        this.estado = EstadoEntidad.PRUEBA;
        this.finPrueba = finPrueba;
        this.creado = Instant.now();
        this.actualizado = this.creado;
        aplicar(datos);
    }

    void aplicar(DatosEntidad datos) {
        this.nombre = datos.nombre();
        this.cif = datos.cif();
        this.direccion = datos.direccion();
        this.localidad = datos.localidad();
        this.provincia = datos.provincia();
        this.codigoPostal = datos.codigoPostal();
        this.telefono = datos.telefono();
        this.emailContacto = datos.emailContacto();
        this.colorPrimario = datos.colorPrimario();
        this.colorSecundario = datos.colorSecundario();
        this.iban = datos.iban();
        this.acreedorSepa = datos.acreedorSepa();
        this.inicioEjercicioMes = datos.inicioEjercicioMes();
        this.inicioEjercicioDia = datos.inicioEjercicioDia();
    }

    /**
     * Cambios del Administrador (S10): todo menos nombre, tipo, CIF y estado, que son del SuperAdmin.
     * El IBAN solo cambia si {@code cambiarIban}; con {@code iban} nulo se quita.
     */
    void configurar(Configuracion c) {
        this.direccion = c.direccion();
        this.localidad = c.localidad();
        this.provincia = c.provincia();
        this.codigoPostal = c.codigoPostal();
        this.telefono = c.telefono();
        this.emailContacto = c.emailContacto();
        this.emailRespuesta = c.emailRespuesta();
        this.colorPrimario = c.colorPrimario();
        this.colorSecundario = c.colorSecundario();
        if (c.cambiarIban()) {
            this.iban = c.iban();
        }
        this.acreedorSepa = c.acreedorSepa();
        this.inicioEjercicioMes = c.inicioEjercicioMes();
        this.inicioEjercicioDia = c.inicioEjercicioDia();
        this.nombreSede = c.nombreSede();
    }

    void cambiarEstado(EstadoEntidad nuevo, String motivo, LocalDate finPrueba) {
        this.estado = nuevo;
        this.motivoEstado = motivo;
        this.finPrueba = nuevo == EstadoEntidad.PRUEBA ? finPrueba : null;
    }

    /** Asigna el logotipo y devuelve el anterior, si lo había. */
    UUID asignarLogotipo(UUID ficheroId) {
        UUID anterior = this.logoFicheroId;
        this.logoFicheroId = ficheroId;
        return anterior;
    }

    @PreUpdate
    void alActualizar() {
        this.actualizado = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public TipoEntidad getTipo() {
        return tipo;
    }

    public String getNombre() {
        return nombre;
    }

    public String getSlug() {
        return slug;
    }

    public EstadoEntidad getEstado() {
        return estado;
    }

    LocalDate getFinPrueba() {
        return finPrueba;
    }

    String getCif() {
        return cif;
    }

    String getColorPrimario() {
        return colorPrimario;
    }

    String getColorSecundario() {
        return colorSecundario;
    }

    String getEmailRespuesta() {
        return emailRespuesta;
    }

    String getNombreSede() {
        return nombreSede;
    }

    UUID getLogoFicheroId() {
        return logoFicheroId;
    }

    /** Configuración tal como la ve el Administrador: el IBAN, enmascarado. */
    int getInicioEjercicioMes() {
        return inicioEjercicioMes;
    }

    int getInicioEjercicioDia() {
        return inicioEjercicioDia;
    }

    ReglaAntiguedad getReglaAntiguedad() {
        return reglaAntiguedad;
    }

    void setReglaAntiguedad(ReglaAntiguedad reglaAntiguedad) {
        this.reglaAntiguedad = reglaAntiguedad;
    }

    Configuracion configuracion() {
        return new Configuracion(direccion, localidad, provincia, codigoPostal, telefono, emailContacto,
                emailRespuesta, colorPrimario, colorSecundario, false, null, acreedorSepa, inicioEjercicioMes,
                inicioEjercicioDia, nombreSede);
    }

    /** Últimos cuatro caracteres del IBAN, o {@code null} si no hay. */
    String finalIban() {
        return iban == null || iban.length() < 4 ? null : iban.substring(iban.length() - 4);
    }

    EntidadResumen resumen() {
        return new EntidadResumen(id, nombre, tipo, estado);
    }

    EntidadListada listada() {
        return new EntidadListada(id, tipo, nombre, localidad, estado, finPrueba, creado);
    }

    DatosEntidad datos() {
        return new DatosEntidad(nombre, cif, direccion, localidad, provincia, codigoPostal, telefono, emailContacto,
                colorPrimario, colorSecundario, iban, acreedorSepa, inicioEjercicioMes, inicioEjercicioDia);
    }

    EntidadDetalle detalle() {
        return new EntidadDetalle(id, tipo, slug, estado, motivoEstado, finPrueba, logoFicheroId, datos(), creado,
                actualizado);
    }
}
