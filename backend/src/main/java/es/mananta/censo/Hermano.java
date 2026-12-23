package es.mananta.censo;

import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.Sexo;
import es.mananta.comun.cifrado.CampoCifrado;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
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
 * Ficha de un hermano en el censo de una entidad (S15). Existe sin usuario: el acceso a la aplicación
 * es opcional y se vincula desde {@code acceso}. DNI, IBAN, teléfono y dirección se guardan cifrados
 * (ADR-0006); el DNI lleva además su huella para buscar y evitar duplicados.
 */
@Entity
@Table(name = "hermano")
class Hermano extends EntidadScoped {

    @Id
    private UUID id;

    @Column(nullable = false)
    private int numero;

    @Column(nullable = false)
    private String nombre;

    @Column(nullable = false)
    private String apellido1;

    private String apellido2;

    @Column(name = "nombre_busqueda", nullable = false)
    private String nombreBusqueda;

    @Convert(converter = CampoCifrado.class)
    private String dni;

    @Column(name = "dni_huella")
    private String dniHuella;

    @Column(name = "fecha_nacimiento")
    private LocalDate fechaNacimiento;

    @Enumerated(EnumType.STRING)
    private Sexo sexo;

    @Column(name = "fecha_alta", nullable = false)
    private LocalDate fechaAlta;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoHermano estado;

    /** Fecha desde la que cuenta la antigüedad según la regla de la entidad (S16). */
    @Column(name = "fecha_antiguedad", nullable = false)
    private LocalDate fechaAntiguedad;

    /** Fecha de la última baja, si está de baja (S16). */
    @Column(name = "fecha_baja")
    private LocalDate fechaBaja;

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

    @Convert(converter = CampoCifrado.class)
    private String iban;

    private String observaciones;

    /** Categoría de cuota (S17). */
    @Column(name = "categoria_cuota_id", nullable = false)
    private UUID categoriaCuotaId;

    /** Hermano que paga sus cuotas (S17), o {@code null} si se las paga él. */
    @Column(name = "pagador_id")
    private UUID pagadorId;

    @Column(nullable = false, updatable = false)
    private Instant creado;

    @Column(name = "creado_por", updatable = false)
    private UUID creadoPor;

    @Column(nullable = false)
    private Instant actualizado;

    @Column(name = "actualizado_por")
    private UUID actualizadoPor;

    /** Supresión de datos (S44): desde entonces solo se conserva lo que obliga la ley, bloqueado. */
    @Column(name = "suprimido_el")
    private Instant suprimidoEl;

    /** Fin del plazo de conservación de lo bloqueado; al llegar, se anonimiza. */
    @Column(name = "conservar_hasta")
    private LocalDate conservarHasta;

    @Column(name = "anonimizado_el")
    private Instant anonimizadoEl;

    @Version
    private long version;

    protected Hermano() {
    }

    Hermano(int numero, LocalDate fechaAlta, UUID creadoPor) {
        this.id = UUID.randomUUID();
        this.numero = numero;
        this.fechaAlta = fechaAlta;
        this.fechaAntiguedad = fechaAlta;
        this.estado = EstadoHermano.ACTIVO;
        this.creado = Instant.now();
        this.creadoPor = creadoPor;
        this.actualizado = this.creado;
        this.actualizadoPor = creadoPor;
    }

    /** Nombre y apellidos sin tildes, en minúsculas y con espacios simples, para buscar. */
    static String paraBuscar(String texto) {
        String sinTildes = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return sinTildes.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    void cambiarNombre(String nombre, String apellido1, String apellido2) {
        this.nombre = nombre;
        this.apellido1 = apellido1;
        this.apellido2 = apellido2;
        this.nombreBusqueda = paraBuscar(String.join(" ", nombre, apellido1, apellido2 == null ? "" : apellido2));
    }

    void cambiarDni(String dni, String huella) {
        this.dni = dni;
        this.dniHuella = huella;
    }

    void tocar(UUID quien) {
        this.actualizado = Instant.now();
        this.actualizadoPor = quien;
    }

    UUID getId() {
        return id;
    }

    int getNumero() {
        return numero;
    }

    void setNumero(int numero) {
        this.numero = numero;
    }

    String getNombre() {
        return nombre;
    }

    String getApellido1() {
        return apellido1;
    }

    String getApellido2() {
        return apellido2;
    }

    String getDni() {
        return dni;
    }

    String getNombreBusqueda() {
        return nombreBusqueda;
    }

    String getDniHuella() {
        return dniHuella;
    }

    LocalDate getFechaNacimiento() {
        return fechaNacimiento;
    }

    void setFechaNacimiento(LocalDate fechaNacimiento) {
        this.fechaNacimiento = fechaNacimiento;
    }

    Sexo getSexo() {
        return sexo;
    }

    void setSexo(Sexo sexo) {
        this.sexo = sexo;
    }

    LocalDate getFechaAlta() {
        return fechaAlta;
    }

    void setFechaAlta(LocalDate fechaAlta) {
        this.fechaAlta = fechaAlta;
    }

    EstadoHermano getEstado() {
        return estado;
    }

    LocalDate getFechaAntiguedad() {
        return fechaAntiguedad;
    }

    LocalDate getFechaBaja() {
        return fechaBaja;
    }

    /** Estado, fechas y antigüedad que salen del historial de periodos (S16). */
    void aplicarHistorial(CalculoAntiguedad.Resultado resultado) {
        this.estado = resultado.estado();
        this.fechaAlta = resultado.ultimaAlta();
        this.fechaBaja = resultado.ultimaBaja();
        this.fechaAntiguedad = resultado.desde();
    }

    String getEmail() {
        return email;
    }

    void setEmail(String email) {
        this.email = email;
    }

    String getTelefono() {
        return telefono;
    }

    void setTelefono(String telefono) {
        this.telefono = telefono;
    }

    String getDireccion() {
        return direccion;
    }

    void setDireccion(String direccion) {
        this.direccion = direccion;
    }

    String getCodigoPostal() {
        return codigoPostal;
    }

    void setCodigoPostal(String codigoPostal) {
        this.codigoPostal = codigoPostal;
    }

    String getLocalidad() {
        return localidad;
    }

    void setLocalidad(String localidad) {
        this.localidad = localidad;
    }

    String getProvincia() {
        return provincia;
    }

    void setProvincia(String provincia) {
        this.provincia = provincia;
    }

    String getIban() {
        return iban;
    }

    void setIban(String iban) {
        this.iban = iban;
    }

    /** Últimos cuatro caracteres del IBAN, o {@code null} si no hay. */
    String ibanFinal() {
        return iban == null || iban.length() < 4 ? null : iban.substring(iban.length() - 4);
    }

    String getObservaciones() {
        return observaciones;
    }

    void setObservaciones(String observaciones) {
        this.observaciones = observaciones;
    }

    Instant getActualizado() {
        return actualizado;
    }

    UUID getCategoriaCuotaId() {
        return categoriaCuotaId;
    }

    void setCategoriaCuotaId(UUID categoriaCuotaId) {
        this.categoriaCuotaId = categoriaCuotaId;
    }

    UUID getPagadorId() {
        return pagadorId;
    }

    void setPagadorId(UUID pagadorId) {
        this.pagadorId = pagadorId;
    }

    // --- Protección de datos (S44) ---------------------------------------------------------------

    boolean isSuprimido() {
        return suprimidoEl != null;
    }

    /** {@code 409 datos_suprimidos} si la ficha está suprimida: ya no se edita ni se reactiva. */
    void exigirNoSuprimido() {
        if (isSuprimido()) {
            throw new ExcepcionNegocio(CodigoError.DATOS_SUPRIMIDOS);
        }
    }

    Instant getSuprimidoEl() {
        return suprimidoEl;
    }

    LocalDate getConservarHasta() {
        return conservarHasta;
    }

    Instant getAnonimizadoEl() {
        return anonimizadoEl;
    }

    /**
     * Borra todo lo que no hay que conservar y deja bloqueados número, nombre, apellidos y fechas de alta, baja y
     * antigüedad hasta {@code conservarHasta}.
     */
    void suprimir(LocalDate conservarHasta, UUID quien) {
        this.dni = null;
        this.dniHuella = null;
        this.fechaNacimiento = null;
        this.sexo = null;
        this.email = null;
        this.telefono = null;
        this.direccion = null;
        this.codigoPostal = null;
        this.localidad = null;
        this.provincia = null;
        this.iban = null;
        this.observaciones = null;
        this.pagadorId = null;
        this.suprimidoEl = Instant.now();
        this.conservarHasta = conservarHasta;
        tocar(quien);
    }

    /** Fin del plazo: el nombre deja de identificar a la persona. Se queda solo el número. */
    void anonimizar(String nombre, String apellido) {
        cambiarNombre(nombre, apellido, null);
        this.anonimizadoEl = Instant.now();
        tocar(null);
    }
}
