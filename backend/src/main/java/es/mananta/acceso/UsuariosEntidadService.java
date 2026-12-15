package es.mananta.acceso;

import es.mananta.acceso.api.AccesoHermano;
import es.mananta.acceso.api.EstadoAccesoHermano;
import es.mananta.comun.seguridad.InterceptorPermisos;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import java.util.Collection;
import java.util.HashMap;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.acceso.api.InvitacionResumen;
import es.mananta.acceso.api.NuevaInvitacion;
import es.mananta.acceso.api.PaginaUsuarios;
import es.mananta.acceso.api.UsuarioEntidad;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;

/**
 * Usuarios de la entidad activa (S13): quién tiene acceso, con qué perfiles, y bloquear, desbloquear o
 * retirar ese acceso. {@code membresia} es una tabla de plataforma (no pasa por el filtro común), así
 * que cada consulta filtra por la entidad activa de forma explícita: una membresía de otra entidad
 * responde {@code 404}, igual que una inexistente.
 *
 * <p>Reglas que protegen la administración de la entidad:
 * <ul>
 *   <li>nadie se bloquea, se retira ni se quita el perfil de Administrador a sí mismo;</li>
 *   <li>solo un Administrador da o quita el perfil de Administrador, o cambia el acceso de otro
 *       Administrador (aunque otro perfil tenga {@code ACCESOS:EDITAR});</li>
 *   <li>la entidad conserva siempre al menos un Administrador activo. La comprobación bloquea antes
 *       las membresías de los Administradores para que dos cambios simultáneos no la dejen sin
 *       ninguno.</li>
 * </ul>
 * Los cambios se aplican en la siguiente petición de la persona afectada: el filtro de contexto solo
 * admite membresías {@code ACTIVA} y recalcula los permisos en cada petición.
 */
@Service
public class UsuariosEntidadService {

    static final int TAMANO_PAGINA = 50;
    private static final String RECURSO = "membresia";
    private static final String ADMINISTRADOR = CatalogoPerfiles.ADMINISTRADOR;

    private static final Logger LOG_SEGURIDAD = LoggerFactory.getLogger("es.mananta.seguridad");

    private final JdbcClient jdbc;
    private final MembresiaRepository membresias;
    private final InvitacionService invitaciones;
    private final Auditor auditor;

    UsuariosEntidadService(JdbcClient jdbc, MembresiaRepository membresias, InvitacionService invitaciones,
            Auditor auditor) {
        this.jdbc = jdbc;
        this.membresias = membresias;
        this.invitaciones = invitaciones;
        this.auditor = auditor;
    }

    // --- Consultas -------------------------------------------------------------------------------

    /** Personas con acceso (activas y bloqueadas), por nombre; {@code buscar} filtra por nombre o correo. */
    @Transactional(readOnly = true)
    public PaginaUsuarios listar(String buscar, int pagina) {
        return listar(buscar, pagina, false);
    }

    /** Como {@link #listar(String, int)}; con {@code sinFicha}, solo quien no tiene ficha de hermano (S15). */
    @Transactional(readOnly = true)
    public PaginaUsuarios listar(String buscar, int pagina, boolean sinFicha) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        String patron = buscar == null || buscar.isBlank() ? null : "%" + escaparLike(buscar.strip()) + "%";
        int desde = Math.max(pagina, 0);
        String filtro = """
                FROM membresia m JOIN usuario u ON u.id = m.usuario_id
                WHERE m.entidad_id = :entidad AND m.estado IN ('ACTIVA', 'BLOQUEADA')
                  AND (CAST(:patron AS TEXT) IS NULL OR u.nombre ILIKE CAST(:patron AS TEXT)
                       OR u.email ILIKE CAST(:patron AS TEXT))
                  AND (NOT :sinFicha OR m.hermano_id IS NULL)
                """;
        long total = jdbc.sql("SELECT count(*) " + filtro)
                .param("entidad", entidad)
                .param("patron", patron)
                .param("sinFicha", sinFicha)
                .query(Long.class)
                .single();
        List<UsuarioEntidad> elementos = jdbc.sql(SELECT_USUARIO + filtro + """
                ORDER BY lower(coalesce(u.nombre, u.email, '')), m.id
                LIMIT :limite OFFSET :desplazamiento
                """)
                .param("entidad", entidad)
                .param("patron", patron)
                .param("sinFicha", sinFicha)
                .param("limite", TAMANO_PAGINA)
                .param("desplazamiento", (long) desde * TAMANO_PAGINA)
                .query((RowMapper<UsuarioEntidad>) this::usuario)
                .list();
        return new PaginaUsuarios(elementos, desde, TAMANO_PAGINA, total);
    }

    /** Un usuario de la entidad activa; {@code 404} si la membresía no existe, es de otra entidad o es baja. */
    @Transactional(readOnly = true)
    public UsuarioEntidad usuario(UUID membresiaId) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return jdbc.sql(SELECT_USUARIO + """
                FROM membresia m JOIN usuario u ON u.id = m.usuario_id
                WHERE m.id = :id AND m.entidad_id = :entidad AND m.estado IN ('ACTIVA', 'BLOQUEADA')
                """)
                .param("id", membresiaId)
                .param("entidad", entidad)
                .query((RowMapper<UsuarioEntidad>) this::usuario)
                .optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    // --- Cambios ---------------------------------------------------------------------------------

    /**
     * Sustituye los perfiles de la persona por la lista indicada (al menos uno). {@code 422} si algún perfil
     * no existe en la entidad.
     */
    @Transactional
    public UsuarioEntidad cambiarPerfiles(UUID membresiaId, List<String> codigos) {
        Objetivo objetivo = objetivo(membresiaId);
        List<String> nuevos = List.copyOf(new LinkedHashSet<>(codigos));
        Map<String, UUID> perfiles = perfilesDeLaEntidad(objetivo.entidad(), nuevos);
        if (perfiles.size() != nuevos.size()) {
            throw new ExcepcionNegocio(CodigoError.VALIDACION, "Algún perfil no existe en esta entidad.");
        }
        Set<String> anteriores = Set.copyOf(objetivo.perfiles());
        boolean eraAdministrador = anteriores.contains(ADMINISTRADOR);
        boolean seraAdministrador = nuevos.contains(ADMINISTRADOR);
        if (eraAdministrador != seraAdministrador) {
            exigirAdministrador("usuario.perfiles", objetivo);
            if (eraAdministrador) {
                noSobreSiMismo("usuario.perfiles", objetivo);
                exigirOtroAdministrador("usuario.perfiles", objetivo);
            }
        }
        if (anteriores.equals(Set.copyOf(nuevos))) {
            return usuario(membresiaId);
        }
        jdbc.sql("DELETE FROM membresia_perfil WHERE membresia_id = :membresia AND entidad_id = :entidad")
                .param("membresia", membresiaId)
                .param("entidad", objetivo.entidad())
                .update();
        for (UUID perfil : perfiles.values()) {
            jdbc.sql("""
                    INSERT INTO membresia_perfil (membresia_id, perfil_id, entidad_id)
                    VALUES (:membresia, :perfil, :entidad)
                    """)
                    .param("membresia", membresiaId)
                    .param("perfil", perfil)
                    .param("entidad", objetivo.entidad())
                    .update();
        }
        tocar(membresiaId);
        auditor.registrar("usuario.perfiles", RECURSO, membresiaId, Map.of(
                "antes", String.join(",", ordenados(anteriores)),
                "despues", String.join(",", ordenados(Set.copyOf(nuevos)))));
        return usuario(membresiaId);
    }

    /** Bloquea a la persona en la entidad: deja de poder entrar, pero conserva sus perfiles. */
    @Transactional
    public UsuarioEntidad bloquear(UUID membresiaId, String motivo) {
        Objetivo objetivo = objetivo(membresiaId);
        noSobreSiMismo("usuario.bloquear", objetivo);
        protegerAdministrador("usuario.bloquear", objetivo);
        if (objetivo.estado() == EstadoMembresia.BLOQUEADA) {
            return usuario(membresiaId);
        }
        String limpio = limpiar(motivo);
        jdbc.sql("""
                UPDATE membresia SET estado = 'BLOQUEADA', motivo = :motivo, cambiado_por = :quien, actualizado = now()
                 WHERE id = :id AND entidad_id = :entidad
                """)
                .param("motivo", limpio)
                .param("quien", quien())
                .param("id", membresiaId)
                .param("entidad", objetivo.entidad())
                .update();
        LOG_SEGURIDAD.info("Membresía bloqueada (membresia={}, entidad={}, por={})", membresiaId, objetivo.entidad(),
                quien());
        auditor.registrar("usuario.bloquear", RECURSO, membresiaId, Map.of("conMotivo", limpio != null));
        return usuario(membresiaId);
    }

    /** Levanta el bloqueo: la persona vuelve a entrar con los perfiles que tenía. */
    @Transactional
    public UsuarioEntidad desbloquear(UUID membresiaId) {
        Objetivo objetivo = objetivo(membresiaId);
        if (objetivo.perfiles().contains(ADMINISTRADOR)) {
            exigirAdministrador("usuario.desbloquear", objetivo);
        }
        if (objetivo.estado() == EstadoMembresia.ACTIVA) {
            return usuario(membresiaId);
        }
        jdbc.sql("""
                UPDATE membresia SET estado = 'ACTIVA', motivo = NULL, cambiado_por = :quien, actualizado = now()
                 WHERE id = :id AND entidad_id = :entidad
                """)
                .param("quien", quien())
                .param("id", membresiaId)
                .param("entidad", objetivo.entidad())
                .update();
        auditor.registrar("usuario.desbloquear", RECURSO, membresiaId, Map.of());
        return usuario(membresiaId);
    }

    /**
     * Retira el acceso: la membresía queda de baja como historial y se le quitan los perfiles (quedan en
     * la auditoría). Para volver hay que invitarla de nuevo.
     */
    @Transactional
    public void retirar(UUID membresiaId) {
        Objetivo objetivo = objetivo(membresiaId);
        noSobreSiMismo("usuario.retirar", objetivo);
        protegerAdministrador("usuario.retirar", objetivo);
        jdbc.sql("DELETE FROM membresia_perfil WHERE membresia_id = :membresia AND entidad_id = :entidad")
                .param("membresia", membresiaId)
                .param("entidad", objetivo.entidad())
                .update();
        jdbc.sql("""
                UPDATE membresia SET estado = 'BAJA', hasta = GREATEST(CURRENT_DATE, desde), motivo = NULL,
                       cambiado_por = :quien, actualizado = now()
                 WHERE id = :id AND entidad_id = :entidad
                """)
                .param("quien", quien())
                .param("id", membresiaId)
                .param("entidad", objetivo.entidad())
                .update();
        LOG_SEGURIDAD.info("Acceso retirado (membresia={}, entidad={}, por={})", membresiaId, objetivo.entidad(),
                quien());
        auditor.registrar("usuario.retirar", RECURSO, membresiaId,
                Map.of("perfiles", String.join(",", ordenados(Set.copyOf(objetivo.perfiles())))));
    }

    // --- Invitaciones desde la entidad -----------------------------------------------------------

    /**
     * Invita a una persona a la entidad activa (S09) con las reglas de S13: solo un Administrador invita
     * con el perfil de Administrador, y no se invita a quien ya tiene acceso ({@code 409 ya_tiene_acceso}).
     */
    @Transactional
    public InvitacionResumen invitar(NuevaInvitacion nueva) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (nueva.perfiles().contains(ADMINISTRADOR) && !actorEsAdministrador(entidad)) {
            denegar("invitacion.crear", null);
        }
        comprobarSinAcceso(entidad, nueva.email());
        return invitaciones.invitar(nueva);
    }

    /** Reenvía una invitación; si da el perfil de Administrador, solo lo puede hacer un Administrador. */
    @Transactional
    public InvitacionResumen reenviar(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (invitaciones.invitacion(id).perfiles().contains(ADMINISTRADOR) && !actorEsAdministrador(entidad)) {
            denegar("invitacion.reenviar", id);
        }
        return invitaciones.reenviar(id);
    }

    // --- Fichas de hermano (S15) -----------------------------------------------------------------

    /**
     * Acceso vinculado a una ficha de la entidad activa: la persona con acceso o, si no hay, la invitación
     * pendiente. Quien llama (el censo) ya ha comprobado que la ficha es de la entidad activa.
     */
    @Transactional(readOnly = true)
    public AccesoHermano accesoDeHermano(UUID hermanoId) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Optional<AccesoHermano> conAcceso = jdbc.sql("""
                SELECT m.id, m.estado, u.email,
                       ARRAY(SELECT p.codigo FROM membresia_perfil mp
                               JOIN perfil p ON p.id = mp.perfil_id AND p.entidad_id = mp.entidad_id
                              WHERE mp.membresia_id = m.id AND mp.entidad_id = m.entidad_id
                              ORDER BY p.orden, p.nombre) AS perfiles
                  FROM membresia m JOIN usuario u ON u.id = m.usuario_id
                 WHERE m.entidad_id = :entidad AND m.hermano_id = :hermano AND m.estado IN ('ACTIVA', 'BLOQUEADA')
                """)
                .param("entidad", entidad)
                .param("hermano", hermanoId)
                .query((rs, n) -> new AccesoHermano(
                        "BLOQUEADA".equals(rs.getString("estado")) ? EstadoAccesoHermano.BLOQUEADO
                                : EstadoAccesoHermano.CON_ACCESO,
                        rs.getObject("id", UUID.class), null, rs.getString("email"), codigos(rs.getArray("perfiles")),
                        null))
                .optional();
        if (conAcceso.isPresent()) {
            return conAcceso.get();
        }
        return jdbc.sql("""
                SELECT id, email, perfiles, caduca FROM acceso_pendiente
                 WHERE entidad_id = :entidad AND hermano_id = :hermano AND estado = 'PENDIENTE' AND caduca > now()
                 ORDER BY creado DESC LIMIT 1
                """)
                .param("entidad", entidad)
                .param("hermano", hermanoId)
                .query((rs, n) -> new AccesoHermano(EstadoAccesoHermano.INVITACION_PENDIENTE, null,
                        rs.getObject("id", UUID.class), rs.getString("email"), codigos(rs.getArray("perfiles")),
                        rs.getTimestamp("caduca").toInstant()))
                .optional()
                .orElseGet(AccesoHermano::sinAcceso);
    }

    /** Situación del acceso de varias fichas de la entidad activa (para el listado del censo). */
    @Transactional(readOnly = true)
    public Map<UUID, EstadoAccesoHermano> estadosDeAcceso(Collection<UUID> hermanos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, EstadoAccesoHermano> estados = new HashMap<>();
        if (hermanos.isEmpty()) {
            return estados;
        }
        UUID[] ids = hermanos.toArray(UUID[]::new);
        jdbc.sql("""
                SELECT hermano_id, 'INVITACION_PENDIENTE' AS estado FROM acceso_pendiente
                 WHERE entidad_id = :entidad AND hermano_id = ANY(:ids) AND estado = 'PENDIENTE' AND caduca > now()
                """)
                .param("entidad", entidad)
                .param("ids", ids)
                .query((rs, n) -> estados.put(rs.getObject("hermano_id", UUID.class),
                        EstadoAccesoHermano.INVITACION_PENDIENTE))
                .list();
        jdbc.sql("""
                SELECT hermano_id, estado FROM membresia
                 WHERE entidad_id = :entidad AND hermano_id = ANY(:ids) AND estado IN ('ACTIVA', 'BLOQUEADA')
                """)
                .param("entidad", entidad)
                .param("ids", ids)
                .query((rs, n) -> estados.put(rs.getObject("hermano_id", UUID.class),
                        "BLOQUEADA".equals(rs.getString("estado")) ? EstadoAccesoHermano.BLOQUEADO
                                : EstadoAccesoHermano.CON_ACCESO))
                .list();
        return estados;
    }

    /**
     * Fichas de la entidad activa que tienen acceso o invitación pendiente, con su situación (S19, para
     * filtrar el censo). Las que no aparecen no tienen acceso.
     */
    @Transactional(readOnly = true)
    public Map<UUID, EstadoAccesoHermano> estadosDeAccesoDeLaEntidad() {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        Map<UUID, EstadoAccesoHermano> estados = new HashMap<>();
        jdbc.sql("""
                SELECT hermano_id FROM acceso_pendiente
                 WHERE entidad_id = :entidad AND hermano_id IS NOT NULL AND estado = 'PENDIENTE' AND caduca > now()
                """)
                .param("entidad", entidad)
                .query((rs, n) -> estados.put(rs.getObject("hermano_id", UUID.class),
                        EstadoAccesoHermano.INVITACION_PENDIENTE))
                .list();
        jdbc.sql("""
                SELECT hermano_id, estado FROM membresia
                 WHERE entidad_id = :entidad AND hermano_id IS NOT NULL AND estado IN ('ACTIVA', 'BLOQUEADA')
                """)
                .param("entidad", entidad)
                .query((rs, n) -> estados.put(rs.getObject("hermano_id", UUID.class),
                        "BLOQUEADA".equals(rs.getString("estado")) ? EstadoAccesoHermano.BLOQUEADO
                                : EstadoAccesoHermano.CON_ACCESO))
                .list();
        return estados;
    }

    /**
     * Invita a la persona de una ficha (S15) con las reglas de {@link #invitar}. Exige además
     * {@code ACCESOS:EDITAR} (el endpoint exige {@code CENSO:EDITAR}). {@code 409 ficha_ya_vinculada} si la
     * ficha ya tiene acceso; {@code 409 invitacion_duplicada} si ya tiene una invitación pendiente.
     */
    @Transactional
    public InvitacionResumen invitarHermano(UUID hermanoId, NuevaInvitacion nueva) {
        exigirEditarAccesos("hermano.invitar", hermanoId);
        AccesoHermano actual = accesoDeHermano(hermanoId);
        if (actual.estado() == EstadoAccesoHermano.CON_ACCESO || actual.estado() == EstadoAccesoHermano.BLOQUEADO) {
            throw new ExcepcionNegocio(CodigoError.FICHA_YA_VINCULADA);
        }
        if (actual.estado() == EstadoAccesoHermano.INVITACION_PENDIENTE) {
            throw new ExcepcionNegocio(CodigoError.INVITACION_DUPLICADA);
        }
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        if (nueva.perfiles().contains(ADMINISTRADOR) && !actorEsAdministrador(entidad)) {
            denegar("invitacion.crear", null);
        }
        comprobarSinAcceso(entidad, nueva.email());
        return invitaciones.invitar(nueva, hermanoId);
    }

    /**
     * Vincula a una persona que ya tiene acceso con una ficha de la entidad activa. Exige además
     * {@code ACCESOS:EDITAR}. {@code 404} si la membresía no es de la entidad; {@code 409
     * ficha_ya_vinculada} si la ficha o la persona ya están vinculadas a otra.
     */
    @Transactional
    public AccesoHermano vincularHermano(UUID hermanoId, UUID membresiaId) {
        exigirEditarAccesos("hermano.vincular", hermanoId);
        Objetivo objetivo = objetivo(membresiaId);
        UUID actual = jdbc.sql("SELECT hermano_id FROM membresia WHERE id = :id AND entidad_id = :entidad")
                .param("id", membresiaId)
                .param("entidad", objetivo.entidad())
                .query(UUID.class)
                .optional()
                .orElse(null);
        if (hermanoId.equals(actual)) {
            return accesoDeHermano(hermanoId);
        }
        if (actual != null) {
            throw new ExcepcionNegocio(CodigoError.FICHA_YA_VINCULADA);
        }
        boolean fichaOcupada = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM membresia WHERE entidad_id = :entidad AND hermano_id = :hermano
                                AND estado IN ('ACTIVA', 'BLOQUEADA'))
                """)
                .param("entidad", objetivo.entidad())
                .param("hermano", hermanoId)
                .query(Boolean.class)
                .single();
        if (fichaOcupada) {
            throw new ExcepcionNegocio(CodigoError.FICHA_YA_VINCULADA);
        }
        try {
            jdbc.sql("""
                    UPDATE membresia SET hermano_id = :hermano, cambiado_por = :quien, actualizado = now()
                     WHERE id = :id AND entidad_id = :entidad
                    """)
                    .param("hermano", hermanoId)
                    .param("quien", quien())
                    .param("id", membresiaId)
                    .param("entidad", objetivo.entidad())
                    .update();
        } catch (DataIntegrityViolationException e) {
            // Dos vínculos simultáneos con la misma ficha: el índice único decide.
            throw new ExcepcionNegocio(CodigoError.FICHA_YA_VINCULADA);
        }
        auditor.registrar("hermano.vincular", RECURSO, membresiaId, Map.of("hermano", hermanoId));
        return accesoDeHermano(hermanoId);
    }

    /**
     * Quita el vínculo entre la ficha y su acceso: la persona sigue entrando con sus perfiles, pero ya no
     * es «la persona de esa ficha». Exige además {@code ACCESOS:EDITAR}. Sin vínculo no hace nada.
     */
    @Transactional
    public void desvincularHermano(UUID hermanoId) {
        exigirEditarAccesos("hermano.desvincular", hermanoId);
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        List<UUID> membresiasVinculadas = jdbc.sql("""
                UPDATE membresia SET hermano_id = NULL, cambiado_por = :quien, actualizado = now()
                 WHERE entidad_id = :entidad AND hermano_id = :hermano
                RETURNING id
                """)
                .param("quien", quien())
                .param("entidad", entidad)
                .param("hermano", hermanoId)
                .query(UUID.class)
                .list();
        for (UUID membresia : membresiasVinculadas) {
            auditor.registrar("hermano.desvincular", RECURSO, membresia, Map.of("hermano", hermanoId));
        }
    }

    /**
     * Baja de una ficha en el censo (S16): retira el acceso vinculado con las reglas de {@link #retirar}
     * (nadie sobre sí mismo; a un Administrador solo otro Administrador y nunca al último) y anula sus
     * invitaciones pendientes. No exige {@code ACCESOS:EDITAR}: es consecuencia de la baja, que exige
     * {@code CENSO:EDITAR}. Devuelve si había un acceso que retirar.
     */
    @Transactional
    public boolean retirarPorBaja(UUID hermanoId) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        List<UUID> pendientes = jdbc.sql("""
                SELECT id FROM acceso_pendiente
                 WHERE entidad_id = :entidad AND hermano_id = :hermano AND estado = 'PENDIENTE'
                """)
                .param("entidad", entidad)
                .param("hermano", hermanoId)
                .query(UUID.class)
                .list();
        pendientes.forEach(invitaciones::anular);
        Optional<UUID> membresia = jdbc.sql("""
                SELECT id FROM membresia
                 WHERE entidad_id = :entidad AND hermano_id = :hermano AND estado IN ('ACTIVA', 'BLOQUEADA')
                """)
                .param("entidad", entidad)
                .param("hermano", hermanoId)
                .query(UUID.class)
                .optional();
        membresia.ifPresent(this::retirar);
        return membresia.isPresent();
    }

    private void exigirEditarAccesos(String accion, UUID hermanoId) {
        if (!InterceptorPermisos.cumple(ContextoEntidad.permisos(), Modulo.ACCESOS, NivelPermiso.EDITAR)) {
            throw new AccessDeniedException("Sin permiso " + NivelPermiso.EDITAR.de(Modulo.ACCESOS) + " en " + accion);
        }
    }

    private void comprobarSinAcceso(UUID entidad, String email) {
        boolean yaTieneAcceso = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM membresia m JOIN usuario u ON u.id = m.usuario_id
                                WHERE m.entidad_id = :entidad AND m.estado IN ('ACTIVA', 'BLOQUEADA')
                                  AND lower(u.email) = :email)
                """)
                .param("entidad", entidad)
                .param("email", InvitacionService.normalizar(email))
                .query(Boolean.class)
                .single();
        if (yaTieneAcceso) {
            throw new ExcepcionNegocio(CodigoError.YA_TIENE_ACCESO);
        }
    }

    // --- Reglas ----------------------------------------------------------------------------------

    /** Membresía objetivo de un cambio, bloqueada para el resto de la transacción. */
    private record Objetivo(UUID id, UUID entidad, UUID usuario, EstadoMembresia estado, List<String> perfiles) {
    }

    private Objetivo objetivo(UUID membresiaId) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        record Fila(UUID usuario, EstadoMembresia estado) {
        }
        Fila fila = jdbc.sql("""
                SELECT usuario_id, estado FROM membresia
                 WHERE id = :id AND entidad_id = :entidad AND estado IN ('ACTIVA', 'BLOQUEADA')
                 FOR UPDATE
                """)
                .param("id", membresiaId)
                .param("entidad", entidad)
                .query((rs, n) -> new Fila(rs.getObject("usuario_id", UUID.class),
                        EstadoMembresia.valueOf(rs.getString("estado"))))
                .optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        List<String> perfiles = jdbc.sql("""
                SELECT p.codigo FROM membresia_perfil mp JOIN perfil p ON p.id = mp.perfil_id AND p.entidad_id = mp.entidad_id
                 WHERE mp.membresia_id = :membresia AND mp.entidad_id = :entidad
                """)
                .param("membresia", membresiaId)
                .param("entidad", entidad)
                .query(String.class)
                .list();
        return new Objetivo(membresiaId, entidad, fila.usuario(), fila.estado(), perfiles);
    }

    /** Bloquear o retirar a un Administrador: solo otro Administrador, y nunca al último. */
    private void protegerAdministrador(String accion, Objetivo objetivo) {
        if (objetivo.perfiles().contains(ADMINISTRADOR)) {
            exigirAdministrador(accion, objetivo);
            exigirOtroAdministrador(accion, objetivo);
        }
    }

    private void noSobreSiMismo(String accion, Objetivo objetivo) {
        if (objetivo.usuario().equals(quien())) {
            auditor.registrarDenegado(accion, RECURSO, objetivo.id(), Map.of("motivo", "sobre_si_mismo"));
            throw new ExcepcionNegocio(CodigoError.ACCION_SOBRE_SI_MISMO);
        }
    }

    private void exigirAdministrador(String accion, Objetivo objetivo) {
        if (!actorEsAdministrador(objetivo.entidad())) {
            denegar(accion, objetivo.id());
        }
    }

    private void denegar(String accion, UUID recurso) {
        LOG_SEGURIDAD.warn("Cambio sobre el perfil de Administrador sin serlo (usuario={}, accion={})", quien(), accion);
        auditor.registrarDenegado(accion, RECURSO, recurso, Map.of("motivo", "solo_administrador"));
        throw new ExcepcionNegocio(CodigoError.SOLO_ADMINISTRADOR);
    }

    /**
     * Tras quitar a {@code objetivo} de la administración, ¿queda otro Administrador activo? Bloquea antes
     * las membresías activas con ese perfil: dos Administradores que se retiran el uno al otro a la vez
     * se ordenan aquí, y el segundo ve que ya no queda nadie más.
     */
    private void exigirOtroAdministrador(String accion, Objetivo objetivo) {
        List<UUID> administradores = jdbc.sql("""
                SELECT m.id FROM membresia m
                  JOIN membresia_perfil mp ON mp.membresia_id = m.id AND mp.entidad_id = m.entidad_id
                  JOIN perfil p ON p.id = mp.perfil_id AND p.entidad_id = m.entidad_id
                 WHERE m.entidad_id = :entidad AND m.estado = 'ACTIVA' AND p.codigo = :codigo
                 ORDER BY m.id
                 FOR UPDATE OF m
                """)
                .param("entidad", objetivo.entidad())
                .param("codigo", ADMINISTRADOR)
                .query(UUID.class)
                .list();
        if (administradores.stream().noneMatch(id -> !id.equals(objetivo.id()))) {
            auditor.registrarDenegado(accion, RECURSO, objetivo.id(), Map.of("motivo", "ultimo_administrador"));
            throw new ExcepcionNegocio(CodigoError.ULTIMO_ADMINISTRADOR);
        }
    }

    private boolean actorEsAdministrador(UUID entidad) {
        return membresias.codigosDePerfiles(quien(), entidad).contains(ADMINISTRADOR);
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private static final String SELECT_USUARIO = """
            SELECT m.id, u.id AS usuario_id, u.nombre, u.email, m.estado, m.desde, m.motivo, m.hermano_id,
                   ARRAY(SELECT p.codigo FROM membresia_perfil mp
                           JOIN perfil p ON p.id = mp.perfil_id AND p.entidad_id = mp.entidad_id
                          WHERE mp.membresia_id = m.id AND mp.entidad_id = m.entidad_id
                          ORDER BY p.orden, p.nombre) AS perfiles
            """;

    private UsuarioEntidad usuario(ResultSet rs, int fila) throws SQLException {
        return new UsuarioEntidad(
                rs.getObject("id", UUID.class),
                rs.getString("nombre"),
                rs.getString("email"),
                codigos(rs.getArray("perfiles")),
                rs.getString("estado"),
                rs.getObject("desde", LocalDate.class),
                rs.getString("motivo"),
                rs.getObject("usuario_id", UUID.class).equals(ContextoEntidad.usuario().orElse(null)),
                rs.getObject("hermano_id", UUID.class));
    }

    private static List<String> codigos(Array array) throws SQLException {
        return array == null ? List.of() : List.of((String[]) array.getArray());
    }

    private Map<String, UUID> perfilesDeLaEntidad(UUID entidad, List<String> codigos) {
        record Encontrado(String codigo, UUID id) {
        }
        return jdbc.sql("SELECT codigo, id FROM perfil WHERE entidad_id = :entidad AND codigo = ANY(:codigos)")
                .param("entidad", entidad)
                .param("codigos", codigos.toArray(String[]::new))
                .query((rs, n) -> new Encontrado(rs.getString("codigo"), rs.getObject("id", UUID.class)))
                .list().stream()
                .collect(java.util.stream.Collectors.toMap(Encontrado::codigo, Encontrado::id));
    }

    private void tocar(UUID membresiaId) {
        jdbc.sql("UPDATE membresia SET actualizado = now(), cambiado_por = :quien WHERE id = :id")
                .param("quien", quien())
                .param("id", membresiaId)
                .update();
    }

    private static UUID quien() {
        return ContextoEntidad.usuario()
                .orElseThrow(() -> new IllegalStateException("La gestión de usuarios exige una persona en el contexto"));
    }

    private static List<String> ordenados(Set<String> codigos) {
        List<String> lista = new ArrayList<>(codigos);
        lista.sort(null);
        return lista;
    }

    private static String limpiar(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    private static String escaparLike(String texto) {
        return texto.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

}
