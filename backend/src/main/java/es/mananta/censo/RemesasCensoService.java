package es.mananta.censo;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.api.EstadoMandato;
import es.mananta.censo.api.PagadorRemesa;
import es.mananta.comun.cifrado.HuellaBusqueda;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Lo que la remesa SEPA de Tesorería (S30) lee y anota del censo: cuenta, titular y mandato vigente de cada
 * pagador, y la fecha del último cobro del mandato. Todo de la entidad activa (filtro común).
 */
@Service
public class RemesasCensoService {

    private static final String AMBITO_HUELLA = "iban";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final HermanoRepository hermanos;
    private final MandatoSepaRepository mandatos;
    private final HuellaBusqueda huellas;

    RemesasCensoService(HermanoRepository hermanos, MandatoSepaRepository mandatos, HuellaBusqueda huellas) {
        this.hermanos = hermanos;
        this.mandatos = mandatos;
        this.huellas = huellas;
    }

    /** Datos de cobro de los pagadores pedidos que sean de la entidad activa, con la caducidad a día de hoy. */
    @Transactional(readOnly = true)
    public Map<UUID, PagadorRemesa> pagadores(Collection<UUID> ids) {
        return pagadores(ids, LocalDate.now(MADRID));
    }

    /**
     * Igual, con la caducidad del mandato evaluada en la fecha de cobro: un mandato que caduca antes de esa fecha no
     * sirve para el cargo.
     */
    @Transactional(readOnly = true)
    public Map<UUID, PagadorRemesa> pagadores(Collection<UUID> ids, LocalDate fechaCobro) {
        ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, PagadorRemesa> resultado = new HashMap<>();
        if (ids.isEmpty()) {
            return resultado;
        }
        List<Hermano> fichas = hermanos.findAllById(ids);
        Map<UUID, MandatoSepa> vigentes = new HashMap<>();
        mandatos.findByHermanoIdInAndEstado(fichas.stream().map(Hermano::getId).toList(), EstadoMandato.VIGENTE)
                .forEach(m -> vigentes.put(m.getHermanoId(), m));
        LocalDate hoy = fechaCobro;
        for (Hermano h : fichas) {
            MandatoSepa m = vigentes.get(h.getId());
            PagadorRemesa.MandatoRemesa mandato = m == null ? null
                    : new PagadorRemesa.MandatoRemesa(m.getId(), m.getReferencia(), m.getFechaFirma(),
                            m.getFechaUltimoCobro() != null);
            boolean caducado = m != null
                    && !m.inicioCaducidad().plusMonths(MandatosService.MESES_CADUCIDAD).isAfter(hoy);
            boolean cambiada = m != null && h.getIban() != null
                    && !huellas.huella(AMBITO_HUELLA, h.getIban()).equals(m.getIbanHuellaFirma());
            String titular = (h.getNombre() + " " + h.getApellido1()
                    + (h.getApellido2() == null || h.getApellido2().isBlank() ? "" : " " + h.getApellido2())).trim();
            resultado.put(h.getId(), new PagadorRemesa(h.getId(), h.getNumero(), titular, h.getIban(), mandato,
                    caducado, cambiada));
        }
        return resultado;
    }

    /** Anota en cada mandato la fecha del adeudo cobrado (al marcar una remesa como cargada). */
    @Transactional
    public void anotarCobro(Collection<UUID> mandatoIds, LocalDate fecha) {
        ContextoEntidad.entidadActivaObligatoria();
        if (mandatoIds.isEmpty()) {
            return;
        }
        List<MandatoSepa> lista = mandatos.findAllById(mandatoIds);
        lista.forEach(m -> m.anotarCobro(fecha));
        mandatos.saveAllAndFlush(lista);
    }
}
