package es.mananta.censo;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.api.AvisoCobro;
import es.mananta.censo.api.DatosCancelacionMandato;
import es.mananta.censo.api.DatosMandato;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.EstadoMandato;
import es.mananta.censo.api.MandatoVista;
import es.mananta.censo.api.MotivoCancelacionMandato;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.cifrado.HuellaBusqueda;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Mandatos SEPA de las fichas de la entidad activa (S17), según el SDD Core Rulebook del EPC (2025
 * v1.0): referencia única por acreedor, fecha de firma, esquema CORE y caducidad a los 36 meses sin
 * adeudos. Un hermano tiene como mucho un mandato vigente; los anteriores quedan como historial. La
 * auditoría nunca guarda el IBAN.
 */
@Service
public class MandatosService {

    /** Meses sin adeudos tras los que caduca un mandato (Rulebook SDD Core). */
    static final int MESES_CADUCIDAD = 36;
    /**
     * Caracteres admitidos en la referencia: el juego reducido que acepta cualquier banco (sin espacios),
     * sin empezar ni acabar en «/» y sin «//».
     */
    private static final Pattern REFERENCIA = Pattern.compile("^(?!/)(?!.*//)(?!.*/$)[A-Z0-9/?:().,'+-]{1,35}$");
    private static final String RECURSO = "hermano";
    private static final String AMBITO_HUELLA = "iban";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final MandatoSepaRepository mandatos;
    private final HermanoRepository hermanos;
    private final HuellaBusqueda huellas;
    private final Auditor auditor;

    MandatosService(MandatoSepaRepository mandatos, HermanoRepository hermanos, HuellaBusqueda huellas,
            Auditor auditor) {
        this.mandatos = mandatos;
        this.hermanos = hermanos;
        this.huellas = huellas;
        this.auditor = auditor;
    }

    @Transactional(readOnly = true)
    public List<MandatoVista> listar(UUID hermanoId) {
        obligatorio(hermanoId);
        return mandatos.findByHermanoIdOrderByFechaFirmaDescCreadoDesc(hermanoId).stream().map(MandatoSepa::vista)
                .toList();
    }

    /** Referencia libre propuesta: {@code H<número de hermano>-<n.º de mandato>}, p. ej. {@code H000123-01}. */
    @Transactional(readOnly = true)
    public String referenciaSugerida(UUID hermanoId) {
        Hermano hermano = obligatorio(hermanoId);
        int n = mandatos.findByHermanoIdOrderByFechaFirmaDescCreadoDesc(hermanoId).size() + 1;
        String referencia;
        do {
            referencia = String.format(Locale.ROOT, "H%06d-%02d", hermano.getNumero(), n++);
        } while (mandatos.existsByReferenciaAndIdNot(referencia, new UUID(0, 0)));
        return referencia;
    }

    /**
     * Registra un mandato vigente. Exige ficha de alta y con cuenta ({@code 422}); {@code 409
     * mandato_vigente_existe} si ya tiene uno y {@code 409 referencia_duplicada} si la referencia está usada.
     */
    @Transactional
    public MandatoVista crear(UUID hermanoId, DatosMandato datos) {
        Hermano hermano = obligatorio(hermanoId);
        if (hermano.getEstado() != EstadoHermano.ACTIVO) {
            throw ExcepcionNegocio.campoInvalido("hermano", "Solo se registran mandatos de hermanos de alta.");
        }
        if (hermano.getIban() == null) {
            throw ExcepcionNegocio.campoInvalido("iban",
                    "La ficha no tiene cuenta bancaria: añade el IBAN antes de registrar el mandato.");
        }
        if (mandatos.findByHermanoIdAndEstado(hermanoId, EstadoMandato.VIGENTE).isPresent()) {
            throw new ExcepcionNegocio(CodigoError.MANDATO_VIGENTE_EXISTE);
        }
        String referencia = referencia(datos.referencia());
        comprobarFecha(datos.fechaFirma());
        comprobarReferenciaLibre(referencia, null);
        MandatoSepa mandato = guardar(new MandatoSepa(hermanoId, referencia, datos.fechaFirma(),
                huellaIban(hermano), limpiar(datos.observacion()), quien()));
        auditor.registrar("mandato.crear", RECURSO, hermanoId, Map.of("mandato", mandato.getId(),
                "referencia", referencia, "fechaFirma", datos.fechaFirma().toString()));
        return mandato.vista();
    }

    /** Corrige la referencia, la fecha o la observación de un mandato vigente que aún no se ha usado. */
    @Transactional
    public MandatoVista corregir(UUID hermanoId, UUID mandatoId, DatosMandato datos) {
        obligatorio(hermanoId);
        MandatoSepa mandato = delHermano(hermanoId, mandatoId);
        if (!mandato.editable()) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Este mandato ya no se puede corregir: está cancelado o ya se ha usado en un cobro.");
        }
        String referencia = referencia(datos.referencia());
        comprobarFecha(datos.fechaFirma());
        comprobarReferenciaLibre(referencia, mandatoId);
        String antes = mandato.getReferencia() + "/" + mandato.getFechaFirma();
        mandato.corregir(referencia, datos.fechaFirma(), limpiar(datos.observacion()));
        guardar(mandato);
        auditor.registrar("mandato.corregir", RECURSO, hermanoId, Map.of("mandato", mandatoId, "antes", antes,
                "despues", referencia + "/" + datos.fechaFirma()));
        return mandato.vista();
    }

    /** Cancela a mano un mandato vigente ({@code 409 conflicto} si ya no lo está). */
    @Transactional
    public MandatoVista cancelar(UUID hermanoId, UUID mandatoId, DatosCancelacionMandato datos) {
        obligatorio(hermanoId);
        MandatoSepa mandato = delHermano(hermanoId, mandatoId);
        if (!mandato.vigente()) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO, "Este mandato ya no está vigente.");
        }
        mandato.cancelar(hoy(), datos.motivo(), limpiar(datos.observacion()));
        guardar(mandato);
        auditor.registrar("mandato.cancelar", RECURSO, hermanoId, Map.of("mandato", mandatoId,
                "motivo", datos.motivo()));
        return mandato.vista();
    }

    // --- Para la ficha y las altas y bajas -------------------------------------------------------

    /** Mandato vigente de la ficha, si tiene. */
    Optional<MandatoSepa> vigente(UUID hermanoId) {
        return mandatos.findByHermanoIdAndEstado(hermanoId, EstadoMandato.VIGENTE);
    }

    /** Cancela el mandato vigente por una causa automática (baja o cuenta retirada). */
    void cancelarSiVigente(UUID hermanoId, MotivoCancelacionMandato motivo) {
        vigente(hermanoId).ifPresent(m -> {
            m.cancelar(hoy(), motivo, null);
            guardar(m);
            auditor.registrar("mandato.cancelar", RECURSO, hermanoId, Map.of("mandato", m.getId(), "motivo", motivo));
        });
    }

    /** Avisos de cobro de la ficha: cuenta sin mandato, cuenta cambiada, mandato sin uso o pagador sin mandato. */
    List<AvisoCobro> avisos(Hermano hermano, Hermano pagador) {
        List<AvisoCobro> avisos = new ArrayList<>();
        Optional<MandatoSepa> mandato = vigente(hermano.getId());
        if (hermano.getPagadorId() == null) {
            if (hermano.getEstado() == EstadoHermano.ACTIVO && hermano.getIban() != null && mandato.isEmpty()) {
                avisos.add(AvisoCobro.CUENTA_SIN_MANDATO);
            }
        } else if (pagador != null && (pagador.getIban() == null || vigente(pagador.getId()).isEmpty())) {
            avisos.add(AvisoCobro.PAGADOR_SIN_MANDATO);
        }
        mandato.ifPresent(m -> {
            if (hermano.getIban() != null && !huellaIban(hermano).equals(m.getIbanHuellaFirma())) {
                avisos.add(AvisoCobro.CUENTA_CAMBIADA);
            }
            if (!m.inicioCaducidad().plusMonths(MESES_CADUCIDAD).isAfter(hoy())) {
                avisos.add(AvisoCobro.MANDATO_SIN_USO);
            }
        });
        return avisos;
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private Hermano obligatorio(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private MandatoSepa delHermano(UUID hermanoId, UUID mandatoId) {
        return mandatos.findById(mandatoId).filter(m -> m.getHermanoId().equals(hermanoId))
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private String huellaIban(Hermano hermano) {
        return huellas.huella(AMBITO_HUELLA, hermano.getIban());
    }

    private void comprobarReferenciaLibre(String referencia, UUID propio) {
        if (mandatos.existsByReferenciaAndIdNot(referencia, propio == null ? new UUID(0, 0) : propio)) {
            throw new ExcepcionNegocio(CodigoError.REFERENCIA_DUPLICADA);
        }
    }

    /** Guarda ya, para que dos altas simultáneas choquen aquí (409) y no al confirmar. */
    private MandatoSepa guardar(MandatoSepa mandato) {
        try {
            return mandatos.saveAndFlush(mandato);
        } catch (DataIntegrityViolationException e) {
            String causa = String.valueOf(e.getMostSpecificCause().getMessage());
            if (causa.contains("uq_mandato_sepa_referencia")) {
                throw new ExcepcionNegocio(CodigoError.REFERENCIA_DUPLICADA);
            }
            if (causa.contains("uq_mandato_sepa_vigente")) {
                throw new ExcepcionNegocio(CodigoError.MANDATO_VIGENTE_EXISTE);
            }
            throw e;
        }
    }

    private static String referencia(String texto) {
        String referencia = texto == null ? "" : texto.strip().toUpperCase(Locale.ROOT);
        if (!REFERENCIA.matcher(referencia).matches()) {
            throw ExcepcionNegocio.campoInvalido("referencia",
                    "La referencia admite hasta 35 letras sin tilde, números y los signos - / ? : ( ) . , ' +, "
                            + "sin espacios, sin empezar ni acabar en «/» y sin «//».");
        }
        return referencia;
    }

    private static void comprobarFecha(LocalDate fecha) {
        if (fecha.isAfter(hoy())) {
            throw ExcepcionNegocio.campoInvalido("fechaFirma", "La fecha de firma no puede ser futura.");
        }
    }

    private static LocalDate hoy() {
        return LocalDate.now(MADRID);
    }

    private static String limpiar(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    private static UUID quien() {
        return ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("El censo exige una persona en el contexto"));
    }
}
