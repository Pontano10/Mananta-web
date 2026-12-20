package es.mananta.reservas;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.reservas.api.DatosEspacio;
import es.mananta.reservas.api.DatosFranja;
import es.mananta.reservas.api.EspacioVista;
import es.mananta.reservas.api.FranjaVista;
import es.mananta.reservas.api.TipoFranja;

/**
 * Espacios reservables y sus franjas (S36). La entidad sale siempre del contexto validado en el servidor: un espacio
 * o una franja de otra entidad no se encuentra (404), como si no existiera. Una franja se busca siempre dentro de su
 * espacio.
 */
@Service
public class EspaciosService {

    static final int MAX_ESPACIOS = 50;
    static final int MAX_FRANJAS = 20;
    static final int ANTELACION_MIN_DEFECTO = 2;
    static final int ANTELACION_MAX_DEFECTO = 180;
    static final int TODOS_LOS_DIAS = 127;
    static final String FRANJA_INICIAL = "Día completo";

    private static final String RECURSO_ESPACIO = "espacio";
    private static final String RECURSO_FRANJA = "franja_espacio";

    private final JdbcClient jdbc;
    private final Auditor auditor;

    EspaciosService(JdbcClient jdbc, Auditor auditor) {
        this.jdbc = jdbc;
        this.auditor = auditor;
    }

    // --- Espacios --------------------------------------------------------------------------------

    private static final String SELECT_ESPACIO = """
            SELECT s.id, s.nombre, s.descripcion, s.aforo, s.normas, s.antelacion_min_dias, s.antelacion_max_dias,
                   s.archivado, s.version,
                   (SELECT count(*) FROM franja_espacio f WHERE f.entidad_id = s.entidad_id AND f.espacio_id = s.id)
                       AS num_franjas
              FROM espacio s
            """;

    @Transactional(readOnly = true)
    public List<EspacioVista> listar(boolean archivados) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return jdbc.sql(SELECT_ESPACIO + " WHERE s.entidad_id = :e" + (archivados ? "" : " AND NOT s.archivado")
                + " ORDER BY s.archivado, lower(s.nombre), s.id")
                .param("e", entidad).query((rs, n) -> espacio(rs, List.of())).list();
    }

    @Transactional(readOnly = true)
    public EspacioVista detalle(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        return leer(entidad, id);
    }

    /** Crea el espacio con la franja inicial «Día completo», todos los días y sin coste. */
    @Transactional
    public EspacioVista crear(DatosEspacio datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        bloquearEntidad(entidad);
        long hay = jdbc.sql("SELECT count(*) FROM espacio WHERE entidad_id = :e").param("e", entidad)
                .query(Long.class).single();
        if (hay >= MAX_ESPACIOS) {
            throw new ExcepcionNegocio(CodigoError.LIMITE_ALCANZADO,
                    "La entidad ya tiene " + MAX_ESPACIOS + " espacios, que es el máximo.");
        }
        Espacio e = normalizar(datos);
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("""
                    INSERT INTO espacio (id, entidad_id, nombre, descripcion, aforo, normas, antelacion_min_dias,
                           antelacion_max_dias)
                    VALUES (:id, :e, :n, :d, :a, :no, :amin, :amax)""")
                    .param("id", id).param("e", entidad).param("n", e.nombre()).param("d", e.descripcion())
                    .param("a", e.aforo()).param("no", e.normas()).param("amin", e.antelacionMin())
                    .param("amax", e.antelacionMax()).update();
        } catch (DuplicateKeyException ex) {
            throw new ExcepcionNegocio(CodigoError.NOMBRE_REPETIDO);
        }
        jdbc.sql("""
                INSERT INTO franja_espacio (id, entidad_id, espacio_id, nombre, tipo, dias_semana)
                VALUES (:id, :e, :s, :n, 'DIA_COMPLETO', :d)""")
                .param("id", UUID.randomUUID()).param("e", entidad).param("s", id).param("n", FRANJA_INICIAL)
                .param("d", TODOS_LOS_DIAS).update();
        auditor.registrar("espacio.crear", RECURSO_ESPACIO, id, Map.of("nombre", e.nombre()));
        return leer(entidad, id);
    }

    @Transactional
    public EspacioVista modificar(UUID id, DatosEspacio datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        comprobarVersion(versionEspacio(entidad, id), datos.version(), "este espacio");
        Espacio e = normalizar(datos);
        try {
            jdbc.sql("""
                    UPDATE espacio SET nombre = :n, descripcion = :d, aforo = :a, normas = :no,
                           antelacion_min_dias = :amin, antelacion_max_dias = :amax, version = version + 1
                     WHERE entidad_id = :e AND id = :id""")
                    .param("n", e.nombre()).param("d", e.descripcion()).param("a", e.aforo()).param("no", e.normas())
                    .param("amin", e.antelacionMin()).param("amax", e.antelacionMax())
                    .param("e", entidad).param("id", id).update();
        } catch (DuplicateKeyException ex) {
            throw new ExcepcionNegocio(CodigoError.NOMBRE_REPETIDO);
        }
        auditor.registrar("espacio.modificar", RECURSO_ESPACIO, id, Map.of("nombre", e.nombre()));
        return leer(entidad, id);
    }

    @Transactional
    public EspacioVista archivar(UUID id, boolean archivado) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        int filas = jdbc.sql("UPDATE espacio SET archivado = :a, version = version + 1 WHERE entidad_id = :e AND id = :id")
                .param("a", archivado).param("e", entidad).param("id", id).update();
        if (filas == 0) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        auditor.registrar(archivado ? "espacio.archivar" : "espacio.recuperar", RECURSO_ESPACIO, id, Map.of());
        return leer(entidad, id);
    }

    /** Borra el espacio y sus franjas. Con reservas no se borra ({@code 409 en_uso}): se archiva. */
    @Transactional
    public void borrar(UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        EspacioVista espacio = leer(entidad, id);
        bloquearReservas(id); // una solicitud que entre a la vez espera y no deja la FK a medias (E8)
        if (tieneReservas(entidad, "espacio_id", id)) {
            throw new ExcepcionNegocio(CodigoError.EN_USO,
                    "El espacio tiene reservas y no se puede borrar. Archívalo para que deje de ofrecerse.");
        }
        jdbc.sql("DELETE FROM espacio WHERE entidad_id = :e AND id = :id").param("e", entidad).param("id", id).update();
        auditor.registrar("espacio.borrar", RECURSO_ESPACIO, id, Map.of("nombre", espacio.nombre()));
    }

    // --- Franjas ---------------------------------------------------------------------------------

    @Transactional
    public FranjaVista crearFranja(UUID espacio, DatosFranja datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        versionEspacio(entidad, espacio); // 404 si no es de la entidad; bloquea el espacio para contar
        long hay = jdbc.sql("SELECT count(*) FROM franja_espacio WHERE entidad_id = :e AND espacio_id = :s")
                .param("e", entidad).param("s", espacio).query(Long.class).single();
        if (hay >= MAX_FRANJAS) {
            throw new ExcepcionNegocio(CodigoError.LIMITE_ALCANZADO,
                    "El espacio ya tiene " + MAX_FRANJAS + " franjas, que es el máximo.");
        }
        Franja f = normalizar(datos);
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("""
                    INSERT INTO franja_espacio (id, entidad_id, espacio_id, nombre, tipo, hora_inicio, hora_fin,
                           duracion_min_horas, duracion_max_horas, dias_semana, coste)
                    VALUES (:id, :e, :s, :n, :t, :hi, :hf, :dmin, :dmax, :d, :c)""")
                    .param("id", id).param("e", entidad).param("s", espacio).param("n", f.nombre())
                    .param("t", f.tipo().name()).param("hi", hora(f.inicio())).param("hf", hora(f.fin()))
                    .param("dmin", f.durMin()).param("dmax", f.durMax()).param("d", f.dias()).param("c", f.coste())
                    .update();
        } catch (DuplicateKeyException ex) {
            throw new ExcepcionNegocio(CodigoError.NOMBRE_REPETIDO);
        }
        auditor.registrar("franja_espacio.crear", RECURSO_FRANJA, id,
                Map.of("espacio", espacio, "nombre", f.nombre(), "tipo", f.tipo().name()));
        return leerFranja(entidad, espacio, id);
    }

    @Transactional
    public FranjaVista modificarFranja(UUID espacio, UUID id, DatosFranja datos) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        long version = jdbc.sql("""
                SELECT version FROM franja_espacio WHERE entidad_id = :e AND espacio_id = :s AND id = :id FOR UPDATE""")
                .param("e", entidad).param("s", espacio).param("id", id).query(Long.class).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
        comprobarVersion(version, datos.version(), "esta franja");
        Franja f = normalizar(datos);
        try {
            jdbc.sql("""
                    UPDATE franja_espacio SET nombre = :n, tipo = :t, hora_inicio = :hi, hora_fin = :hf,
                           duracion_min_horas = :dmin, duracion_max_horas = :dmax, dias_semana = :d, coste = :c,
                           version = version + 1
                     WHERE entidad_id = :e AND espacio_id = :s AND id = :id""")
                    .param("n", f.nombre()).param("t", f.tipo().name()).param("hi", hora(f.inicio()))
                    .param("hf", hora(f.fin())).param("dmin", f.durMin()).param("dmax", f.durMax())
                    .param("d", f.dias()).param("c", f.coste())
                    .param("e", entidad).param("s", espacio).param("id", id).update();
        } catch (DuplicateKeyException ex) {
            throw new ExcepcionNegocio(CodigoError.NOMBRE_REPETIDO);
        }
        auditor.registrar("franja_espacio.modificar", RECURSO_FRANJA, id,
                Map.of("espacio", espacio, "nombre", f.nombre(), "tipo", f.tipo().name()));
        return leerFranja(entidad, espacio, id);
    }

    /** Borra la franja. Con reservas no se borra ({@code 409 en_uso}). */
    @Transactional
    public void borrarFranja(UUID espacio, UUID id) {
        UUID entidad = ContextoEntidad.entidadActivaObligatoria();
        FranjaVista franja = leerFranja(entidad, espacio, id);
        bloquearReservas(espacio);
        if (tieneReservas(entidad, "franja_id", id)) {
            throw new ExcepcionNegocio(CodigoError.EN_USO,
                    "La franja tiene reservas y no se puede borrar. Quita sus días o cámbiale el nombre si ya no se ofrece.");
        }
        jdbc.sql("DELETE FROM franja_espacio WHERE entidad_id = :e AND espacio_id = :s AND id = :id")
                .param("e", entidad).param("s", espacio).param("id", id).update();
        auditor.registrar("franja_espacio.borrar", RECURSO_FRANJA, id,
                Map.of("espacio", espacio, "nombre", franja.nombre()));
    }

    // --- Apoyo -----------------------------------------------------------------------------------

    private boolean tieneReservas(UUID entidad, String columna, UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM reserva WHERE entidad_id = :e AND " + columna + " = :id)")
                .param("e", entidad).param("id", id).query(Boolean.class).single();
    }

    private record Espacio(String nombre, String descripcion, Integer aforo, String normas, int antelacionMin,
            int antelacionMax) {
    }

    private record Franja(String nombre, TipoFranja tipo, LocalTime inicio, LocalTime fin, Integer durMin,
            Integer durMax, int dias, BigDecimal coste) {
    }

    private static Espacio normalizar(DatosEspacio d) {
        int min = d.antelacionMinDias() == null ? ANTELACION_MIN_DEFECTO : d.antelacionMinDias();
        int max = d.antelacionMaxDias() == null ? ANTELACION_MAX_DEFECTO : d.antelacionMaxDias();
        if (max < min) {
            throw ExcepcionNegocio.campoInvalido("antelacionMaxDias",
                    "La antelación máxima no puede ser menor que la mínima.");
        }
        return new Espacio(nombre(d.nombre(), "nombre"), limpia(d.descripcion()), d.aforo(), limpiaNormas(d.normas()), min, max);
    }

    private static Franja normalizar(DatosFranja d) {
        LocalTime inicio = d.horaInicio();
        LocalTime fin = d.horaFin();
        Integer durMin = null;
        Integer durMax = null;
        if (d.tipo() == TipoFranja.DIA_COMPLETO) {
            inicio = null;
            fin = null;
        } else {
            if (inicio == null) {
                throw ExcepcionNegocio.campoInvalido("horaInicio", "Indica la hora de inicio.");
            }
            if (fin == null) {
                throw ExcepcionNegocio.campoInvalido("horaFin", "Indica la hora de fin.");
            }
            comprobarCuarto(inicio, "horaInicio");
            comprobarCuarto(fin, "horaFin");
            if (!fin.isAfter(inicio)) {
                throw ExcepcionNegocio.campoInvalido("horaFin", "La hora de fin tiene que ser posterior a la de inicio.");
            }
            if (d.tipo() == TipoFranja.HORAS) {
                durMin = d.duracionMinHoras() == null ? 1 : d.duracionMinHoras();
                durMax = d.duracionMaxHoras() == null ? durMin : d.duracionMaxHoras();
                if (durMax < durMin) {
                    throw ExcepcionNegocio.campoInvalido("duracionMaxHoras",
                            "La duración máxima no puede ser menor que la mínima.");
                }
                long ventana = Duration.between(inicio, fin).toMinutes();
                if ((long) durMax * 60 > ventana) {
                    throw ExcepcionNegocio.campoInvalido("duracionMaxHoras",
                            "La duración máxima no cabe entre la hora de inicio y la de fin.");
                }
            }
        }
        int dias = 0;
        for (int dia : new TreeSet<>(d.dias())) {
            dias |= 1 << (dia - 1);
        }
        return new Franja(nombre(d.nombre(), "nombre"), d.tipo(), inicio, fin, durMin, durMax, dias, d.coste());
    }

    /**
     * Nombre sin caracteres de control: va en el asunto de los avisos por correo, que los rechaza, y un salto de línea
     * dejaría sin poder aprobar, rechazar ni cancelar las reservas del espacio (E8).
     */
    private static String nombre(String valor, String campo) {
        String nombre = valor.strip();
        if (nombre.chars().anyMatch(Character::isISOControl)) {
            throw ExcepcionNegocio.campoInvalido(campo, "El nombre no puede llevar saltos de línea ni tabuladores.");
        }
        return nombre;
    }

    private static void comprobarCuarto(LocalTime hora, String campo) {
        if (hora.getSecond() != 0 || hora.getNano() != 0 || hora.getMinute() % 15 != 0) {
            throw ExcepcionNegocio.campoInvalido(campo, "Las horas van en tramos de 15 minutos (:00, :15, :30, :45).");
        }
    }

    static List<Integer> dias(int mascara) {
        List<Integer> dias = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            if ((mascara & (1 << i)) != 0) {
                dias.add(i + 1);
            }
        }
        return dias;
    }

    EspacioVista leer(UUID entidad, UUID id) {
        List<FranjaVista> franjas = jdbc.sql(SELECT_FRANJA + " WHERE entidad_id = :e AND espacio_id = :s " + ORDEN_FRANJAS)
                .param("e", entidad).param("s", id).query(EspaciosService::franja).list();
        return jdbc.sql(SELECT_ESPACIO + " WHERE s.entidad_id = :e AND s.id = :id").param("e", entidad).param("id", id)
                .query((rs, n) -> espacio(rs, franjas)).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static final String SELECT_FRANJA = """
            SELECT id, nombre, tipo, hora_inicio, hora_fin, duracion_min_horas, duracion_max_horas, dias_semana, coste,
                   version
              FROM franja_espacio""";

    private static final String ORDEN_FRANJAS = """
             ORDER BY CASE tipo WHEN 'DIA_COMPLETO' THEN 0 WHEN 'MEDIO_DIA' THEN 1 ELSE 2 END, hora_inicio NULLS FIRST,
                      lower(nombre), id""";

    private FranjaVista leerFranja(UUID entidad, UUID espacio, UUID id) {
        return jdbc.sql(SELECT_FRANJA + " WHERE entidad_id = :e AND espacio_id = :s AND id = :id")
                .param("e", entidad).param("s", espacio).param("id", id).query(EspaciosService::franja).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    private static EspacioVista espacio(ResultSet rs, List<FranjaVista> franjas) throws SQLException {
        return new EspacioVista(rs.getObject("id", UUID.class), rs.getString("nombre"), rs.getString("descripcion"),
                rs.getObject("aforo", Integer.class), rs.getString("normas"), rs.getInt("antelacion_min_dias"),
                rs.getInt("antelacion_max_dias"), rs.getBoolean("archivado"), rs.getInt("num_franjas"), franjas,
                rs.getLong("version"));
    }

    private static FranjaVista franja(ResultSet rs, int n) throws SQLException {
        Time inicio = rs.getTime("hora_inicio");
        Time fin = rs.getTime("hora_fin");
        return new FranjaVista(rs.getObject("id", UUID.class), rs.getString("nombre"),
                TipoFranja.valueOf(rs.getString("tipo")), inicio == null ? null : inicio.toLocalTime(),
                fin == null ? null : fin.toLocalTime(), rs.getObject("duracion_min_horas", Integer.class),
                rs.getObject("duracion_max_horas", Integer.class), dias(rs.getInt("dias_semana")),
                rs.getBigDecimal("coste"), rs.getLong("version"));
    }

    private long versionEspacio(UUID entidad, UUID id) {
        return jdbc.sql("SELECT version FROM espacio WHERE entidad_id = :e AND id = :id FOR UPDATE")
                .param("e", entidad).param("id", id).query(Long.class).optional()
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    /**
     * Serializa las altas de espacios de una entidad para que el límite no se pase con peticiones simultáneas. Bloqueo
     * consultivo propio: no toca la tabla {@code entidad}, que es de otro módulo (E8).
     */
    private void bloquearEntidad(UUID entidad) {
        bloqueo("espacios:" + entidad);
    }

    /**
     * Serializa solicitudes, aprobaciones y borrados que afectan a las reservas de un espacio (S37, E8). La
     * exclusión de la base de datos sigue siendo la red de seguridad contra solapes.
     */
    void bloquearReservas(UUID espacio) {
        bloqueo("reservas:" + espacio);
    }

    /** Bloqueo consultivo hasta el final de la transacción. */
    void bloqueo(String clave) {
        jdbc.sql("SELECT count(*) FROM (SELECT pg_advisory_xact_lock(hashtextextended(:clave, 0))) x")
                .param("clave", clave).query(Long.class).single();
    }

    private static void comprobarVersion(long actual, Long enviada, String que) {
        if (enviada == null || enviada != actual) {
            throw new ExcepcionNegocio(CodigoError.CONFLICTO,
                    "Otra persona ha cambiado " + que + ". Recarga la página y vuelve a intentarlo.");
        }
    }

    private static Time hora(LocalTime hora) {
        return hora == null ? null : Time.valueOf(hora);
    }

    private static String limpia(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }

    /** Normas en texto llano: saltos de línea normalizados a {@code \n}, sin espacios al principio ni al final. */
    private static String limpiaNormas(String texto) {
        String limpio = limpia(texto);
        return limpio == null ? null : limpio.replace("\r\n", "\n").replace('\r', '\n');
    }
}
