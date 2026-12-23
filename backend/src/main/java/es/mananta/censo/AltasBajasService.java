package es.mananta.censo;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.UsuariosEntidadService;
import es.mananta.censo.api.DatosBaja;
import es.mananta.censo.api.DatosPeriodo;
import es.mananta.censo.api.DatosReingreso;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.MotivoBaja;
import es.mananta.censo.api.MotivoCancelacionMandato;
import es.mananta.censo.api.PeriodoHermano;
import es.mananta.censo.api.Renumeracion;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.ReglaAntiguedad;
import es.mananta.entidad.api.ReglaAntiguedadCambiada;
import jakarta.persistence.EntityManager;

/**
 * Altas, bajas, reingresos, corrección del historial, antigüedad y renumeración (S16). Todo sobre la
 * entidad activa: una ficha de otra entidad responde {@code 404}. Tras cada cambio del historial se
 * recalculan el estado, la última alta y baja y la fecha de antigüedad de la ficha.
 */
@Service
public class AltasBajasService {

    private static final String RECURSO = "hermano";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final HermanoRepository hermanos;
    private final HermanoPeriodoRepository periodos;
    private final EntidadService entidades;
    private final UsuariosEntidadService accesos;
    private final Auditor auditor;
    private final EntityManager em;
    private final MandatosService mandatos;

    AltasBajasService(HermanoRepository hermanos, HermanoPeriodoRepository periodos, EntidadService entidades,
            UsuariosEntidadService accesos, Auditor auditor, EntityManager em, MandatosService mandatos) {
        this.mandatos = mandatos;
        this.hermanos = hermanos;
        this.periodos = periodos;
        this.entidades = entidades;
        this.accesos = accesos;
        this.auditor = auditor;
        this.em = em;
    }

    // --- Historial -------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<PeriodoHermano> periodos(UUID hermanoId) {
        obligatorio(hermanoId);
        return periodos.findByHermanoIdOrderByFechaAlta(hermanoId).stream().map(HermanoPeriodo::vista).toList();
    }

    /** Primer periodo de una ficha recién creada (la llama el alta de S15). */
    void abrirPrimerPeriodo(Hermano hermano) {
        periodos.save(new HermanoPeriodo(hermano.getId(), hermano.getFechaAlta()));
        recalcular(hermano, entidades.reglaAntiguedad());
    }

    /** Cambia la fecha de alta del periodo más reciente (al editar la ficha). */
    void cambiarUltimaAlta(Hermano hermano, LocalDate fecha) {
        List<HermanoPeriodo> lista = periodos.findByHermanoIdOrderByFechaAlta(hermano.getId());
        HermanoPeriodo ultimo = lista.getLast();
        List<CalculoAntiguedad.Tramo> tramos = new ArrayList<>(lista.stream().map(HermanoPeriodo::tramo).toList());
        tramos.set(tramos.size() - 1, new CalculoAntiguedad.Tramo(fecha, ultimo.getFechaBaja(), ultimo.getMotivoBaja()));
        CalculoAntiguedad.validar(tramos, hermano.getFechaNacimiento(), hoy());
        ultimo.cambiarAlta(fecha);
        periodos.saveAndFlush(ultimo);
        recalcular(hermano, entidades.reglaAntiguedad());
    }

    /**
     * Da de baja: cierra el periodo abierto, retira el acceso vinculado y anula sus invitaciones
     * pendientes, cancela su mandato vigente y, si era pagador de otros, esos vuelven a pagarse sus cuotas
     * (D-S17-2). {@code 409 ya_de_baja} si ya lo está.
     */
    @Transactional
    public void darDeBaja(UUID hermanoId, DatosBaja datos) {
        Hermano hermano = obligatorio(hermanoId);
        if (hermano.getEstado() == EstadoHermano.BAJA) {
            throw new ExcepcionNegocio(CodigoError.YA_DE_BAJA);
        }
        LocalDate fecha = datos.fecha() != null ? datos.fecha() : hoy();
        List<HermanoPeriodo> lista = periodos.findByHermanoIdOrderByFechaAlta(hermanoId);
        HermanoPeriodo abierto = lista.getLast();
        if (fecha.isBefore(abierto.getFechaAlta())) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La fecha de baja no puede ser anterior a la de alta.");
        }
        abierto.cerrar(fecha, datos.motivo(), limpiar(datos.observacion()));
        periodos.saveAndFlush(abierto);
        recalcular(hermano, entidades.reglaAntiguedad());
        boolean accesoRetirado = accesos.retirarPorBaja(hermanoId);
        int liberados = liberarDependientes(hermanoId);
        mandatos.cancelarSiVigente(hermanoId, MotivoCancelacionMandato.BAJA_HERMANO);
        auditor.registrar("hermano.baja", RECURSO, hermanoId, Map.of("fecha", fecha.toString(),
                "motivo", datos.motivo(), "accesoRetirado", accesoRetirado, "dependientesLiberados", liberados));
    }

    /** Quita el pagador a quienes lo tenían a él; devuelve cuántos. Cada uno queda en la auditoría. */
    private int liberarDependientes(UUID pagadorId) {
        List<Hermano> dependientes = hermanos.findByPagadorIdOrderByNumero(pagadorId);
        UUID quien = quien();
        for (Hermano d : dependientes) {
            d.setPagadorId(null);
            d.tocar(quien);
            hermanos.saveAndFlush(d);
            auditor.registrar("hermano.pagador", RECURSO, d.getId(),
                    Map.of("antes", pagadorId.toString(), "despues", "", "causa", "baja_pagador"));
        }
        return dependientes.size();
    }

    /**
     * Reingreso: abre un periodo nuevo con el mismo número. {@code 409 ya_activo} si está de alta y
     * {@code 409 reingreso_no_permitido} tras una baja por fallecimiento. El acceso no se devuelve solo.
     */
    @Transactional
    public void reingresar(UUID hermanoId, DatosReingreso datos) {
        Hermano hermano = obligatorio(hermanoId);
        hermano.exigirNoSuprimido();
        if (hermano.getEstado() == EstadoHermano.ACTIVO) {
            throw new ExcepcionNegocio(CodigoError.YA_ACTIVO);
        }
        List<HermanoPeriodo> lista = periodos.findByHermanoIdOrderByFechaAlta(hermanoId);
        HermanoPeriodo ultimo = lista.getLast();
        if (ultimo.getMotivoBaja() == MotivoBaja.FALLECIMIENTO) {
            throw new ExcepcionNegocio(CodigoError.REINGRESO_NO_PERMITIDO);
        }
        LocalDate fecha = datos.fecha() != null ? datos.fecha() : hoy();
        if (!fecha.isAfter(ultimo.getFechaBaja())) {
            throw ExcepcionNegocio.campoInvalido("fecha", "La fecha de reingreso tiene que ser posterior a la baja.");
        }
        periodos.saveAndFlush(new HermanoPeriodo(hermanoId, fecha));
        recalcular(hermano, entidades.reglaAntiguedad());
        auditor.registrar("hermano.reingreso", RECURSO, hermanoId, Map.of("fecha", fecha.toString()));
    }

    /** Añade un periodo antiguo, ya cerrado, para pasar la historia en papel. */
    @Transactional
    public void anadirPeriodo(UUID hermanoId, DatosPeriodo datos) {
        Hermano hermano = obligatorio(hermanoId);
        hermano.exigirNoSuprimido();
        if (datos.fechaBaja() == null) {
            throw ExcepcionNegocio.campoInvalido("fechaBaja",
                    "Un periodo antiguo lleva fecha de baja. Para volver a dar de alta, usa «Reingreso».");
        }
        List<HermanoPeriodo> lista = periodos.findByHermanoIdOrderByFechaAlta(hermanoId);
        List<CalculoAntiguedad.Tramo> tramos = new ArrayList<>(lista.stream().map(HermanoPeriodo::tramo).toList());
        tramos.add(new CalculoAntiguedad.Tramo(datos.fechaAlta(), datos.fechaBaja(), datos.motivoBaja()));
        CalculoAntiguedad.validar(tramos, hermano.getFechaNacimiento(), hoy());
        HermanoPeriodo nuevo = new HermanoPeriodo(hermanoId, datos.fechaAlta());
        nuevo.cerrar(datos.fechaBaja(), datos.motivoBaja(), limpiar(datos.observacionBaja()));
        periodos.saveAndFlush(nuevo);
        recalcular(hermano, entidades.reglaAntiguedad());
        auditor.registrar("hermano.periodo_anadir", RECURSO, hermanoId, Map.of("periodo", nuevo.getId(),
                "fechaAlta", datos.fechaAlta().toString(), "fechaBaja", datos.fechaBaja().toString(),
                "motivo", String.valueOf(datos.motivoBaja())));
    }

    /**
     * Corrige un periodo. El periodo abierto sigue abierto (para cerrarlo, «Dar de baja») y uno cerrado
     * sigue cerrado (para volver, «Reingreso»). La auditoría guarda las fechas anteriores.
     */
    @Transactional
    public void corregirPeriodo(UUID hermanoId, UUID periodoId, DatosPeriodo datos) {
        Hermano hermano = obligatorio(hermanoId);
        hermano.exigirNoSuprimido();
        List<HermanoPeriodo> lista = periodos.findByHermanoIdOrderByFechaAlta(hermanoId);
        HermanoPeriodo periodo = delHermano(lista, periodoId);
        if (periodo.abierto() && datos.fechaBaja() != null) {
            throw ExcepcionNegocio.campoInvalido("fechaBaja", "Para cerrar el periodo en curso, usa «Dar de baja».");
        }
        if (!periodo.abierto() && datos.fechaBaja() == null) {
            throw ExcepcionNegocio.campoInvalido("fechaBaja",
                    "Un periodo cerrado lleva fecha de baja. Para volver a dar de alta, usa «Reingreso».");
        }
        List<CalculoAntiguedad.Tramo> tramos = new ArrayList<>();
        for (HermanoPeriodo p : lista) {
            tramos.add(p == periodo
                    ? new CalculoAntiguedad.Tramo(datos.fechaAlta(), datos.fechaBaja(),
                            datos.fechaBaja() == null ? null : datos.motivoBaja())
                    : p.tramo());
        }
        CalculoAntiguedad.validar(tramos, hermano.getFechaNacimiento(), hoy());
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("periodo", periodoId);
        detalle.put("antes", periodo.getFechaAlta() + "/" + periodo.getFechaBaja() + "/" + periodo.getMotivoBaja());
        detalle.put("despues", datos.fechaAlta() + "/" + datos.fechaBaja() + "/" + datos.motivoBaja());
        periodo.cambiarAlta(datos.fechaAlta());
        if (!periodo.abierto()) {
            periodo.cerrar(datos.fechaBaja(), datos.motivoBaja(), limpiar(datos.observacionBaja()));
        }
        periodos.saveAndFlush(periodo);
        recalcular(hermano, entidades.reglaAntiguedad());
        auditor.registrar("hermano.periodo_corregir", RECURSO, hermanoId, detalle);
    }

    /** Borra un periodo cerrado (un error al pasar la historia); siempre queda al menos uno. */
    @Transactional
    public void borrarPeriodo(UUID hermanoId, UUID periodoId) {
        Hermano hermano = obligatorio(hermanoId);
        hermano.exigirNoSuprimido();
        List<HermanoPeriodo> lista = periodos.findByHermanoIdOrderByFechaAlta(hermanoId);
        HermanoPeriodo periodo = delHermano(lista, periodoId);
        if (periodo.abierto()) {
            throw ExcepcionNegocio.campoInvalido("periodo", "El periodo en curso no se puede borrar.");
        }
        if (lista.size() == 1) {
            throw ExcepcionNegocio.campoInvalido("periodos", "Tiene que quedar al menos un periodo de alta.");
        }
        periodos.delete(periodo);
        periodos.flush();
        recalcular(hermano, entidades.reglaAntiguedad());
        auditor.registrar("hermano.periodo_borrar", RECURSO, hermanoId, Map.of("periodo", periodoId,
                "antes", periodo.getFechaAlta() + "/" + periodo.getFechaBaja() + "/" + periodo.getMotivoBaja()));
    }

    // --- Regla de antigüedad ---------------------------------------------------------------------

    /** La entidad activa ha cambiado de regla: se recalcula la antigüedad de todo su censo. */
    @EventListener
    void alCambiarRegla(ReglaAntiguedadCambiada evento) {
        if (!evento.entidadId().equals(ContextoEntidad.entidadActivaObligatoria())) {
            throw new IllegalStateException("La regla cambiada no es de la entidad activa");
        }
        Map<UUID, List<CalculoAntiguedad.Tramo>> porHermano = periodos.findAll().stream()
                .collect(Collectors.groupingBy(HermanoPeriodo::getHermanoId,
                        Collectors.mapping(HermanoPeriodo::tramo, Collectors.toList())));
        for (Hermano h : hermanos.findAll()) {
            List<CalculoAntiguedad.Tramo> tramos = porHermano.get(h.getId());
            if (tramos != null) {
                h.aplicarHistorial(CalculoAntiguedad.calcular(tramos, evento.regla()));
            }
        }
        hermanos.flush();
    }

    // --- Renumeración ----------------------------------------------------------------------------

    /** Propuesta: activos de 1 a N por antigüedad (a igualdad, por número) y los de baja a continuación. */
    @Transactional(readOnly = true)
    public Renumeracion propuesta() {
        ContextoEntidad.entidadActivaObligatoria();
        return propuesta(ordenRenumeracion());
    }

    /**
     * Aplica la propuesta si su huella coincide con la actual ({@code 409 renumeracion_desactualizada} si
     * el censo cambió). Aplicarla otra vez no cambia nada. La auditoría guarda la correspondencia.
     */
    @Transactional
    public Renumeracion renumerar(String huella) {
        ContextoEntidad.entidadActivaObligatoria();
        List<Hermano> orden = ordenRenumeracion();
        Renumeracion actual = propuesta(orden);
        if (!actual.huella().equals(huella)) {
            throw new ExcepcionNegocio(CodigoError.RENUMERACION_DESACTUALIZADA);
        }
        if (actual.cambios().isEmpty()) {
            return actual;
        }
        // El único de número se comprueba al confirmar: entre medias dos fichas pueden compartir número.
        em.createNativeQuery("SET CONSTRAINTS uq_hermano_numero DEFERRED").executeUpdate();
        UUID quien = quien();
        for (int i = 0; i < orden.size(); i++) {
            Hermano h = orden.get(i);
            if (h.getNumero() != i + 1) {
                h.setNumero(i + 1);
                h.tocar(quien);
            }
        }
        hermanos.flush();
        // Un apunte por ficha con su número anterior y el nuevo, y uno con el resumen.
        for (Renumeracion.Cambio c : actual.cambios()) {
            auditor.registrar("hermano.renumerar", RECURSO, c.id(),
                    Map.of("antes", c.numeroActual(), "despues", c.numeroNuevo()));
        }
        auditor.registrar("censo.renumerar", "censo", ContextoEntidad.entidadActivaObligatoria(),
                Map.of("cambios", actual.cambios().size(), "total", actual.total()));
        return propuesta(ordenRenumeracion());
    }

    private List<Hermano> ordenRenumeracion() {
        Comparator<Hermano> porAntiguedad = Comparator.comparing(Hermano::getFechaAntiguedad)
                .thenComparingInt(Hermano::getNumero);
        List<Hermano> todos = hermanos.findAll();
        List<Hermano> orden = new ArrayList<>(todos.stream()
                .filter(h -> h.getEstado() == EstadoHermano.ACTIVO).sorted(porAntiguedad).toList());
        orden.addAll(todos.stream().filter(h -> h.getEstado() == EstadoHermano.BAJA)
                .sorted(Comparator.comparingInt(Hermano::getNumero)).toList());
        return orden;
    }

    private static Renumeracion propuesta(List<Hermano> orden) {
        List<Renumeracion.Cambio> cambios = new ArrayList<>();
        StringBuilder destino = new StringBuilder();
        for (int i = 0; i < orden.size(); i++) {
            Hermano h = orden.get(i);
            int nuevo = i + 1;
            destino.append(h.getId()).append(':').append(nuevo).append(';');
            if (h.getNumero() != nuevo) {
                cambios.add(new Renumeracion.Cambio(h.getId(), h.getNombre(), h.getApellido1(), h.getApellido2(),
                        h.getEstado(), h.getNumero(), nuevo));
            }
        }
        return new Renumeracion(sha256(destino.toString()), orden.size(), cambios);
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private void recalcular(Hermano hermano, ReglaAntiguedad regla) {
        List<CalculoAntiguedad.Tramo> tramos = periodos.findByHermanoIdOrderByFechaAlta(hermano.getId()).stream()
                .map(HermanoPeriodo::tramo).toList();
        hermano.aplicarHistorial(CalculoAntiguedad.calcular(tramos, regla));
        hermano.tocar(quien());
        hermanos.saveAndFlush(hermano);
    }

    private Hermano obligatorio(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static HermanoPeriodo delHermano(List<HermanoPeriodo> lista, UUID periodoId) {
        return lista.stream().filter(p -> p.getId().equals(periodoId)).findFirst()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static LocalDate hoy() {
        return LocalDate.now(MADRID);
    }

    private static String limpiar(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    private static String sha256(String texto) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(texto.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static UUID quien() {
        return ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("El censo exige una persona en el contexto"));
    }
}
