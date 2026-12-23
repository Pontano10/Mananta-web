package es.mananta.censo;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.UsuariosEntidadService;
import es.mananta.acceso.api.AccesoHermano;
import es.mananta.acceso.api.EstadoAccesoHermano;
import es.mananta.acceso.api.InvitacionResumen;
import es.mananta.acceso.api.NuevaInvitacion;
import es.mananta.censo.api.CampoSolicitud;
import es.mananta.censo.api.CategoriaCuotaResumen;
import es.mananta.censo.api.DatosHermano;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.FiltroAcceso;
import es.mananta.censo.api.FiltroCenso;
import es.mananta.censo.api.FiltroEstado;
import es.mananta.censo.api.MotivoBaja;
import es.mananta.censo.api.OrdenCenso;
import es.mananta.censo.api.FichaHermano;
import es.mananta.censo.api.SupresionHermano;
import es.mananta.censo.api.HermanoListado;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.censo.api.MotivoCancelacionMandato;
import es.mananta.censo.api.PaginaHermanos;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.cifrado.HuellaBusqueda;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.validacion.Identificadores;

/**
 * Fichas de hermano de la entidad activa (S15). Todo pasa por el filtro común: una ficha de otra entidad
 * responde {@code 404}, igual que una inexistente. El número de hermano y el DNI son únicos en la
 * entidad (las restricciones de la base deciden si dos altas coinciden). La auditoría registra qué
 * campos cambian, nunca sus valores.
 */
@Service
public class HermanoService {

    static final int TAMANO_PAGINA = 50;
    /** Perfil con el que se invita desde la ficha si no se indica otro. */
    static final String PERFIL_HERMANO = "HERMANO";
    private static final String RECURSO = "hermano";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final HermanoRepository hermanos;
    private final HuellaBusqueda huellas;
    private final UsuariosEntidadService accesos;
    private final Auditor auditor;
    private final AltasBajasService altasBajas;
    private final HermanoPeriodoRepository periodos;
    private final CategoriasCuotaService categorias;
    private final MandatosService mandatos;

    HermanoService(HermanoRepository hermanos, HuellaBusqueda huellas, UsuariosEntidadService accesos,
            Auditor auditor, AltasBajasService altasBajas, HermanoPeriodoRepository periodos,
            CategoriasCuotaService categorias, MandatosService mandatos) {
        this.categorias = categorias;
        this.mandatos = mandatos;
        this.hermanos = hermanos;
        this.huellas = huellas;
        this.accesos = accesos;
        this.auditor = auditor;
        this.altasBajas = altasBajas;
        this.periodos = periodos;
    }

    // --- Consultas -------------------------------------------------------------------------------

    /** Todo el censo por número, de 50 en 50 (S15). */
    @Transactional(readOnly = true)
    public PaginaHermanos listar(String buscar, int pagina) {
        return listar(FiltroCenso.basico(buscar, FiltroEstado.TODOS, OrdenCenso.NUMERO, null), pagina);
    }

    /**
     * Censo de 50 en 50 con los filtros de {@link FiltroCenso} (S16–S19). {@code buscar} admite un DNI o NIE
     * completo (por su huella), un número de hermano o parte del nombre y apellidos (sin distinguir tildes
     * ni mayúsculas).
     */
    @Transactional(readOnly = true)
    public PaginaHermanos listar(FiltroCenso filtro, int pagina) {
        ContextoEntidad.entidadActivaObligatoria();
        int desde = Math.max(pagina, 0);
        Pageable orden = PageRequest.of(desde, TAMANO_PAGINA, orden(filtro.orden()));
        Page<Hermano> resultado = hermanos.findAll(especificacion(filtro.validado()), orden);
        LocalDate hoy = LocalDate.now(MADRID);
        Map<UUID, EstadoAccesoHermano> estados = accesos.estadosDeAcceso(
                resultado.getContent().stream().map(Hermano::getId).toList());
        List<HermanoListado> elementos = resultado.getContent().stream()
                .map(h -> new HermanoListado(h.getId(), h.getNumero(), h.getNombre(), h.getApellido1(),
                        h.getApellido2(), h.getEstado(), h.getEmail(),
                        estados.getOrDefault(h.getId(), EstadoAccesoHermano.SIN_ACCESO), h.getFechaBaja(),
                        CalculoAntiguedad.antiguedad(h.getFechaAntiguedad(), h.getFechaBaja(), hoy)))
                .toList();
        return new PaginaHermanos(elementos, desde, TAMANO_PAGINA, resultado.getTotalElements());
    }

    /** Cuántas fichas cumplen el filtro (S19). */
    @Transactional(readOnly = true)
    long contar(FiltroCenso filtro) {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.count(especificacion(filtro.validado()));
    }

    /**
     * Todo el censo con los mismos filtros y orden que la lista, sin paginar, para exportarlo (S18, S19).
     */
    @Transactional(readOnly = true)
    List<Hermano> paraExportar(FiltroCenso filtro) {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.findAll(especificacion(filtro.validado()), orden(filtro.orden()));
    }

    /** Consulta del filtro: resuelve la huella del DNI buscado y las fichas con acceso. */
    private Specification<Hermano> especificacion(FiltroCenso filtro) {
        String texto = filtro.buscar();
        String huella = !texto.isEmpty() && Identificadores.esDniONieValido(texto) ? huellas.dni(texto) : null;
        Set<UUID> incluidas = null;
        Set<UUID> excluidas = null;
        if (filtro.acceso() != FiltroAcceso.TODOS) {
            Map<UUID, EstadoAccesoHermano> estados = accesos.estadosDeAccesoDeLaEntidad();
            switch (filtro.acceso()) {
                case CON_ACCESO -> incluidas = ids(estados, EstadoAccesoHermano.CON_ACCESO, EstadoAccesoHermano.BLOQUEADO);
                case INVITACION_PENDIENTE -> incluidas = ids(estados, EstadoAccesoHermano.INVITACION_PENDIENTE);
                case SIN_ACCESO -> excluidas = estados.keySet();
                case TODOS -> { }
            }
        }
        return EspecificacionCenso.de(filtro, huella, numero(texto), LocalDate.now(MADRID), incluidas, excluidas);
    }

    private static Set<UUID> ids(Map<UUID, EstadoAccesoHermano> estados, EstadoAccesoHermano... buscados) {
        Set<EstadoAccesoHermano> validos = Set.of(buscados);
        Set<UUID> ids = new HashSet<>();
        estados.forEach((id, estado) -> {
            if (validos.contains(estado)) {
                ids.add(id);
            }
        });
        return ids;
    }

    /** Ficha completa (con el IBAN enmascarado). Cada consulta queda en la auditoría. */
    @Transactional
    public FichaHermano ficha(UUID id) {
        Hermano hermano = obligatorio(id);
        auditor.registrar("hermano.consultar", RECURSO, id, Map.of());
        return ficha(hermano);
    }

    /** Ficha tras un cambio de altas y bajas (sin apunte de consulta: el cambio ya está auditado). */
    @Transactional(readOnly = true)
    FichaHermano fichaTrasCambio(UUID id) {
        return ficha(obligatorio(id));
    }

    /** Siguiente número libre de la entidad activa (el mayor más uno). */
    @Transactional(readOnly = true)
    public int siguienteNumero() {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.siguienteNumero();
    }

    // --- Cambios ---------------------------------------------------------------------------------

    /** Da de alta una ficha. Sin número, toma el siguiente libre; sin fecha de alta, hoy. */
    @Transactional
    public FichaHermano crear(DatosHermano datos) {
        return ficha(alta(datos));
    }

    /** Alta sin construir la ficha de respuesta (la usa también la importación, S18). */
    @Transactional
    Hermano alta(DatosHermano datos) {
        ContextoEntidad.entidadActivaObligatoria();
        int numero = datos.numero() != null ? datos.numero() : hermanos.siguienteNumero();
        LocalDate alta = datos.fechaAlta() != null ? datos.fechaAlta() : LocalDate.now(MADRID);
        Hermano hermano = new Hermano(numero, alta, quien());
        aplicar(hermano, datos, true);
        hermano.setCategoriaCuotaId(datos.categoriaId() != null
                ? categorias.paraAsignar(datos.categoriaId(), null).getId()
                : categorias.porDefecto().getId());
        asignarPagador(hermano, datos.pagadorId(), true);
        comprobarUnicos(hermano);
        hermano = guardar(hermano);
        altasBajas.abrirPrimerPeriodo(hermano);
        auditor.registrar("hermano.crear", RECURSO, hermano.getId(), Map.of("numero", numero));
        if (hermano.getPagadorId() != null) {
            auditor.registrar("hermano.pagador", RECURSO, hermano.getId(), Map.of("despues", hermano.getPagadorId()));
        }
        return hermano;
    }

    /** Cambia los datos de una ficha. El IBAN solo cambia si se envía uno nuevo o {@code quitarIban}. */
    @Transactional
    public FichaHermano actualizar(UUID id, DatosHermano datos) {
        Hermano hermano = obligatorio(id);
        hermano.exigirNoSuprimido();
        Map<String, Object> antes = huella(hermano);
        if (datos.numero() != null) {
            hermano.setNumero(datos.numero());
        }
        UUID pagadorAntes = hermano.getPagadorId();
        boolean teniaIban = hermano.getIban() != null;
        aplicar(hermano, datos, false);
        if (datos.categoriaId() != null) {
            hermano.setCategoriaCuotaId(categorias.paraAsignar(datos.categoriaId(), hermano.getCategoriaCuotaId()).getId());
        }
        asignarPagador(hermano, datos.pagadorId(), false);
        List<String> cambiados = cambiados(antes, huella(hermano));
        // La fecha de alta es la del periodo más reciente: cambia con el historial (S16).
        boolean cambiaAlta = datos.fechaAlta() != null && !datos.fechaAlta().equals(hermano.getFechaAlta());
        if (cambiaAlta) {
            cambiados.add("fechaAlta");
        }
        if (cambiados.isEmpty()) {
            return ficha(hermano);
        }
        comprobarUnicos(hermano);
        hermano.tocar(quien());
        hermano = guardar(hermano);
        if (cambiaAlta) {
            altasBajas.cambiarUltimaAlta(hermano, datos.fechaAlta());
        }
        if (teniaIban && hermano.getIban() == null) {
            mandatos.cancelarSiVigente(id, MotivoCancelacionMandato.CUENTA_RETIRADA);
        }
        auditor.registrar("hermano.editar", RECURSO, id, Map.of("campos", String.join(",", cambiados)));
        if (!Objects.equals(pagadorAntes, hermano.getPagadorId())) {
            Map<String, Object> detalle = new LinkedHashMap<>();
            detalle.put("antes", pagadorAntes == null ? "" : pagadorAntes.toString());
            detalle.put("despues", hermano.getPagadorId() == null ? "" : hermano.getPagadorId().toString());
            auditor.registrar("hermano.pagador", RECURSO, id, detalle);
        }
        return ficha(hermano);
    }

    /**
     * Vuelca a la ficha los campos de una solicitud de cambio del portal (S20). Devuelve los campos que han
     * cambiado de verdad; se audita como un cambio de ficha con origen «solicitud».
     */
    @Transactional
    List<String> aplicarSolicitud(UUID id, Map<CampoSolicitud, String> propuestos, UUID solicitud) {
        Hermano hermano = obligatorio(id);
        if (hermano.getEstado() == EstadoHermano.BAJA) {
            throw new ExcepcionNegocio(CodigoError.YA_DE_BAJA);
        }
        Map<String, Object> antes = huella(hermano);
        propuestos.forEach((campo, valor) -> {
            switch (campo) {
                case EMAIL -> hermano.setEmail(valor == null ? null : valor.toLowerCase(Locale.ROOT));
                case TELEFONO -> hermano.setTelefono(valor);
                case DIRECCION -> hermano.setDireccion(valor);
                case CODIGO_POSTAL -> hermano.setCodigoPostal(valor);
                case LOCALIDAD -> hermano.setLocalidad(valor);
                case PROVINCIA -> hermano.setProvincia(valor);
            }
        });
        List<String> cambiados = cambiados(antes, huella(hermano));
        if (!cambiados.isEmpty()) {
            hermano.tocar(quien());
            guardar(hermano);
            auditor.registrar("hermano.editar", RECURSO, id, Map.of("campos", String.join(",", cambiados),
                    "origen", "solicitud", "solicitud", solicitud));
        }
        return cambiados;
    }

    /** Valor actual de un campo de la ficha, para comparar con el propuesto (S20). */
    @Transactional(readOnly = true)
    Map<CampoSolicitud, String> valoresActuales(UUID id) {
        Hermano h = obligatorio(id);
        Map<CampoSolicitud, String> valores = new EnumMap<>(CampoSolicitud.class);
        valores.put(CampoSolicitud.EMAIL, h.getEmail());
        valores.put(CampoSolicitud.TELEFONO, h.getTelefono());
        valores.put(CampoSolicitud.DIRECCION, h.getDireccion());
        valores.put(CampoSolicitud.CODIGO_POSTAL, h.getCodigoPostal());
        valores.put(CampoSolicitud.LOCALIDAD, h.getLocalidad());
        valores.put(CampoSolicitud.PROVINCIA, h.getProvincia());
        return valores;
    }

    // --- Acceso a la aplicación ------------------------------------------------------------------

    /**
     * Invita a la persona de la ficha a su correo, con los perfiles indicados («Hermano» si no se indica
     * ninguno). {@code 422} si la ficha no tiene correo.
     */
    @Transactional
    public InvitacionResumen darAcceso(UUID id, List<String> perfiles) {
        Hermano hermano = obligatorio(id);
        hermano.exigirNoSuprimido();
        if (hermano.getEmail() == null) {
            throw ExcepcionNegocio.campoInvalido("email",
                    "La ficha no tiene correo electrónico: añádelo para poder enviar la invitación.");
        }
        List<String> codigos = perfiles == null || perfiles.isEmpty() ? List.of(PERFIL_HERMANO) : perfiles;
        String nombre = recortar(hermano.getNombre() + " " + hermano.getApellido1()
                + (hermano.getApellido2() == null ? "" : " " + hermano.getApellido2()), 200);
        return accesos.invitarHermano(id, new NuevaInvitacion(hermano.getEmail(), nombre, codigos));
    }

    /** Vincula la ficha con una persona que ya tiene acceso a la entidad. */
    @Transactional
    public AccesoHermano vincular(UUID id, UUID membresiaId) {
        obligatorio(id).exigirNoSuprimido();
        return accesos.vincularHermano(id, membresiaId);
    }

    /** Quita el vínculo entre la ficha y su acceso (la persona conserva su acceso y sus perfiles). */
    @Transactional
    public void desvincular(UUID id) {
        obligatorio(id);
        accesos.desvincularHermano(id);
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private Hermano obligatorio(UUID id) {
        ContextoEntidad.entidadActivaObligatoria();
        return hermanos.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private void aplicar(Hermano hermano, DatosHermano datos, boolean alta) {
        hermano.cambiarNombre(datos.nombre().strip(), datos.apellido1().strip(), limpiar(datos.apellido2()));
        String dni = Identificadores.normalizarDocumento(datos.dni());
        hermano.cambiarDni(dni, dni == null ? null : huellas.dni(dni));
        hermano.setFechaNacimiento(datos.fechaNacimiento());
        hermano.setSexo(datos.sexo());
        hermano.setEmail(datos.email() == null || datos.email().isBlank() ? null
                : datos.email().strip().toLowerCase(Locale.ROOT));
        hermano.setTelefono(limpiar(datos.telefono()));
        hermano.setDireccion(limpiar(datos.direccion()));
        hermano.setCodigoPostal(limpiar(datos.codigoPostal()));
        hermano.setLocalidad(limpiar(datos.localidad()));
        hermano.setProvincia(limpiar(datos.provincia()));
        String iban = Identificadores.normalizar(datos.iban());
        if (iban != null) {
            hermano.setIban(iban);
        } else if (alta || Boolean.TRUE.equals(datos.quitarIban())) {
            hermano.setIban(null);
        }
        hermano.setObservaciones(limpiar(datos.observaciones()));
        LocalDate fechaAlta = !alta && datos.fechaAlta() != null ? datos.fechaAlta() : hermano.getFechaAlta();
        if (hermano.getFechaNacimiento() != null && fechaAlta.isBefore(hermano.getFechaNacimiento())) {
            throw ExcepcionNegocio.campoInvalido("fechaAlta", "La fecha de alta no puede ser anterior al nacimiento.");
        }
    }

    private void comprobarUnicos(Hermano hermano) {
        if (hermanos.existsByNumeroAndIdNot(hermano.getNumero(), hermano.getId())) {
            throw new ExcepcionNegocio(CodigoError.NUMERO_DUPLICADO);
        }
        if (hermano.getDniHuella() != null && hermanos.existsByDniHuellaAndIdNot(hermano.getDniHuella(), hermano.getId())) {
            throw new ExcepcionNegocio(CodigoError.DNI_DUPLICADO);
        }
    }

    /** Guarda ya, para que dos altas simultáneas con el mismo número o DNI choquen aquí (409). */
    private Hermano guardar(Hermano hermano) {
        try {
            return hermanos.saveAndFlush(hermano);
        } catch (DataIntegrityViolationException e) {
            String causa = String.valueOf(e.getMostSpecificCause().getMessage());
            if (causa.contains("uq_hermano_dni")) {
                throw new ExcepcionNegocio(CodigoError.DNI_DUPLICADO);
            }
            if (causa.contains("uq_hermano_numero")) {
                throw new ExcepcionNegocio(CodigoError.NUMERO_DUPLICADO);
            }
            throw e;
        }
    }

    private FichaHermano ficha(Hermano h) {
        Hermano pagador = h.getPagadorId() == null ? null : hermanos.findById(h.getPagadorId()).orElse(null);
        List<HermanoPeriodo> historial = periodos.findByHermanoIdOrderByFechaAlta(h.getId());
        MotivoBaja motivo = h.getEstado() == EstadoHermano.BAJA && !historial.isEmpty()
                ? historial.getLast().getMotivoBaja() : null;
        return new FichaHermano(h.getId(), h.getNumero(), h.getNombre(), h.getApellido1(), h.getApellido2(),
                h.getDni(), h.getFechaNacimiento(), h.getSexo(), h.getFechaAlta(), h.getEstado(), h.getEmail(),
                h.getTelefono(), h.getDireccion(), h.getCodigoPostal(), h.getLocalidad(), h.getProvincia(),
                h.ibanFinal(), h.getObservaciones(), h.getActualizado(), accesos.accesoDeHermano(h.getId()),
                h.getFechaBaja(), motivo,
                CalculoAntiguedad.antiguedad(h.getFechaAntiguedad(), h.getFechaBaja(), LocalDate.now(MADRID)),
                historial.stream().map(HermanoPeriodo::vista).toList(),
                categoria(h), h.getPagadorId() == null ? null : referencia(pagador),
                hermanos.findByPagadorIdOrderByNumero(h.getId()).stream().map(HermanoService::referencia).toList(),
                mandatos.vigente(h.getId()).map(MandatoSepa::vista).orElse(null),
                h.isSuprimido() ? List.of() : mandatos.avisos(h, pagador),
                h.isSuprimido() ? new SupresionHermano(h.getSuprimidoEl(), h.getConservarHasta(), h.getAnonimizadoEl())
                        : null);
    }

    private CategoriaCuotaResumen categoria(Hermano h) {
        CategoriaCuota c = categorias.buscarOpcional(h.getCategoriaCuotaId());
        return c == null ? null : new CategoriaCuotaResumen(c.getId(), c.getNombre(), c.isActiva(), c.isPorDefecto(), 0);
    }

    static HermanoReferencia referencia(Hermano h) {
        return h == null ? null
                : new HermanoReferencia(h.getId(), h.getNumero(), h.getNombre(), h.getApellido1(), h.getApellido2(),
                        h.getEstado());
    }

    /**
     * Pone o quita el pagador (D-S17-1). Bloquea la ficha y la del pagador antes de comprobar las reglas
     * para que dos asignaciones simultáneas no formen un ciclo. Un id que no es de la entidad activa
     * responde {@code 422}, igual que uno inexistente.
     */
    private void asignarPagador(Hermano hermano, UUID pagadorId, boolean nueva) {
        if (Objects.equals(pagadorId, hermano.getPagadorId())) {
            return;
        }
        if (pagadorId == null) {
            hermano.setPagadorId(null);
            return;
        }
        if (pagadorId.equals(hermano.getId())) {
            ReglasPagador.comprobar(hermano.getId(), false, pagadorId, EstadoHermano.ACTIVO, null);
        }
        List<UUID> bloquear = nueva ? List.of(pagadorId) : List.of(hermano.getId(), pagadorId);
        boolean existe = hermanos.bloquear(bloquear).stream().anyMatch(x -> x.getId().equals(pagadorId));
        if (!existe) {
            throw ExcepcionNegocio.campoInvalido(ReglasPagador.CAMPO, "Ese pagador no existe en la entidad.");
        }
        ReglasPagador.comprobar(hermano.getId(), !nueva && hermanos.existsByPagadorId(hermano.getId()), pagadorId,
                hermanos.estadoDe(pagadorId), hermanos.pagadorDe(pagadorId));
        hermano.setPagadorId(pagadorId);
    }

    /** Valores comparables de la ficha, solo para saber qué campos cambian (nunca se guardan). */
    private static Map<String, Object> huella(Hermano h) {
        Map<String, Object> valores = new LinkedHashMap<>();
        Map<String, Function<Hermano, Object>> campos = new LinkedHashMap<>();
        campos.put("numero", Hermano::getNumero);
        campos.put("nombre", Hermano::getNombre);
        campos.put("apellido1", Hermano::getApellido1);
        campos.put("apellido2", Hermano::getApellido2);
        campos.put("dni", Hermano::getDni);
        campos.put("fechaNacimiento", Hermano::getFechaNacimiento);
        campos.put("sexo", Hermano::getSexo);
        campos.put("email", Hermano::getEmail);
        campos.put("telefono", Hermano::getTelefono);
        campos.put("direccion", Hermano::getDireccion);
        campos.put("codigoPostal", Hermano::getCodigoPostal);
        campos.put("localidad", Hermano::getLocalidad);
        campos.put("provincia", Hermano::getProvincia);
        campos.put("iban", Hermano::getIban);
        campos.put("observaciones", Hermano::getObservaciones);
        campos.put("categoria", Hermano::getCategoriaCuotaId);
        campos.put("pagador", Hermano::getPagadorId);
        campos.forEach((nombre, lector) -> valores.put(nombre, lector.apply(h)));
        return valores;
    }

    private static List<String> cambiados(Map<String, Object> antes, Map<String, Object> despues) {
        List<String> cambiados = new ArrayList<>();
        antes.forEach((campo, valor) -> {
            if (!Objects.equals(valor, despues.get(campo))) {
                cambiados.add(campo);
            }
        });
        return cambiados;
    }

    private static Sort orden(OrdenCenso criterio) {
        return switch (criterio == null ? OrdenCenso.NUMERO : criterio) {
            case NUMERO -> Sort.by("numero", "id");
            case NOMBRE -> Sort.by("apellido1", "apellido2", "nombre", "numero");
            case ANTIGUEDAD -> Sort.by("estado", "fechaAntiguedad", "numero");
        };
    }

    /** Número de hermano si el texto lo es; si no, {@code -1} (ningún número es negativo). */
    private static int numero(String texto) {
        if (!texto.matches("^[0-9]{1,7}$")) {
            return -1;
        }
        return Integer.parseInt(texto);
    }

    private static String limpiar(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    private static String recortar(String texto, int maximo) {
        return texto.length() <= maximo ? texto : texto.substring(0, maximo);
    }

    private static UUID quien() {
        return ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("El censo exige una persona en el contexto"));
    }
}
