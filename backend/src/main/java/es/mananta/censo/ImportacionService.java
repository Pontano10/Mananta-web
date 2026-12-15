package es.mananta.censo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.censo.ValidadorImportacion.Categoria;
import es.mananta.censo.ValidadorImportacion.Censo;
import es.mananta.censo.ValidadorImportacion.Existente;
import es.mananta.censo.ValidadorImportacion.FilaValidada;
import es.mananta.censo.api.DatosHermano;
import es.mananta.censo.api.ErrorImportacion;
import es.mananta.censo.api.FilaImportacion;
import es.mananta.censo.api.InformeImportacion;
import es.mananta.censo.api.ResultadoFila;
import es.mananta.censo.api.ResultadoImportacion;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.cifrado.HuellaBusqueda;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import jakarta.validation.Validator;

/**
 * Importación del censo desde Excel o CSV (S18). Validar no guarda nada; confirmar vuelve a validar el
 * mismo fichero (comprobado por su huella) y da de alta todas las filas nuevas en una transacción, o
 * ninguna si queda algún error. Los hermanos que ya están en el censo se omiten sin tocarlos (D-S18-1), así
 * que importar dos veces el mismo fichero no duplica a nadie.
 */
@Service
public class ImportacionService {

    /** Validaciones por persona y minuto. */
    static final int VALIDACIONES_POR_MINUTO = 10;
    private static final String ACCION_VALIDAR = "censo.validar_importacion";
    private static final String RECURSO = "censo";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private final HermanoRepository hermanos;
    private final CategoriaCuotaRepository categorias;
    private final CategoriasCuotaService servicioCategorias;
    private final MandatoSepaRepository mandatos;
    private final HermanoService servicioHermanos;
    private final MandatosService servicioMandatos;
    private final Auditor auditor;
    private final JdbcTemplate jdbc;
    private final ValidadorImportacion validador;

    ImportacionService(HermanoRepository hermanos, CategoriaCuotaRepository categorias,
            CategoriasCuotaService servicioCategorias, MandatoSepaRepository mandatos, HermanoService servicioHermanos,
            MandatosService servicioMandatos, Auditor auditor, JdbcTemplate jdbc, HuellaBusqueda huellas,
            Validator validador) {
        this.hermanos = hermanos;
        this.categorias = categorias;
        this.servicioCategorias = servicioCategorias;
        this.mandatos = mandatos;
        this.servicioHermanos = servicioHermanos;
        this.servicioMandatos = servicioMandatos;
        this.auditor = auditor;
        this.jdbc = jdbc;
        this.validador = new ValidadorImportacion(validador, huellas::dni);
    }

    /** Valida el fichero sin guardar nada. {@code 429} si la persona valida demasiados seguidos. */
    @Transactional
    public InformeImportacion validar(byte[] fichero) {
        ContextoEntidad.entidadActivaObligatoria();
        if (auditor.contarRecientes(ACCION_VALIDAR, Duration.ofMinutes(1)) >= VALIDACIONES_POR_MINUTO) {
            auditor.registrarDenegado(ACCION_VALIDAR, RECURSO, null, Map.of("motivo", "limite_por_minuto"));
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        String huella = huella(fichero);
        auditor.registrar(ACCION_VALIDAR, RECURSO, null, Map.of("huella", huella.substring(0, 16)));
        return informe(huella, validarFilas(fichero));
    }

    /**
     * Importa el fichero validado. {@code 409 fichero_distinto} si no es el de la huella,
     * {@code 409 importacion_en_curso} si hay otra en marcha en la entidad y
     * {@link ImportacionConErrores} (422) si tiene algún error: entonces no se guarda nada.
     */
    @Transactional
    public ResultadoImportacion importar(byte[] fichero, String huellaValidada) {
        ContextoEntidad.entidadActivaObligatoria();
        String huella = huella(fichero);
        if (!huella.equalsIgnoreCase(huellaValidada == null ? "" : huellaValidada.strip())) {
            throw new ExcepcionNegocio(CodigoError.FICHERO_DISTINTO);
        }
        bloquearEntidad();
        List<FilaValidada> filas = validarFilas(fichero);
        InformeImportacion informe = informe(huella, filas);
        if (!informe.valido()) {
            throw new ImportacionConErrores(informe);
        }
        Map<Integer, UUID> idPorNumero = new HashMap<>();
        hermanos.findAll().forEach(h -> idPorNumero.put(h.getNumero(), h.getId()));
        List<FilaValidada> nuevas = filas.stream().filter(f -> f.resultado() == ResultadoFila.NUEVA).toList();
        // Primero quienes se pagan a sí mismos, para que los pagadores del fichero existan ya.
        List<FilaValidada> orden = new ArrayList<>(nuevas.stream().filter(f -> f.numeroPagador() == null).toList());
        orden.addAll(nuevas.stream().filter(f -> f.numeroPagador() != null).toList());
        for (FilaValidada fila : orden) {
            DatosHermano datos = fila.numeroPagador() == null ? fila.datos()
                    : conPagador(fila.datos(), idPorNumero.get(fila.numeroPagador()));
            Hermano creado = servicioHermanos.alta(datos);
            idPorNumero.put(creado.getNumero(), creado.getId());
            if (fila.mandato() != null) {
                servicioMandatos.crear(creado.getId(), fila.mandato());
            }
        }
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("creados", nuevas.size());
        detalle.put("omitidos", informe.omitidas());
        detalle.put("huella", huella.substring(0, 16));
        auditor.registrar("censo.importar", RECURSO, null, detalle);
        return new ResultadoImportacion(nuevas.size(), informe.omitidas());
    }

    /** Plantilla vacía en Excel, con una hoja de instrucciones y las categorías de la entidad. */
    @Transactional
    public byte[] plantilla() {
        ContextoEntidad.entidadActivaObligatoria();
        servicioCategorias.crearIniciales();
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try {
            Workbook libro = new Workbook(salida, "Mananta", "1.0");
            Worksheet datos = libro.newWorksheet(TextosCenso.texto("plantilla.hoja.datos"));
            ColumnaImportacion[] columnas = ColumnaImportacion.values();
            for (int c = 0; c < columnas.length; c++) {
                datos.value(0, c, TextosCenso.columna(columnas[c]));
                datos.style(0, c).bold().fillColor("DDEBF7").set();
                datos.width(c, Math.max(14, TextosCenso.columna(columnas[c]).length() + 4));
            }
            datos.freezePane(0, 1);

            Worksheet ayuda = libro.newWorksheet(TextosCenso.texto("plantilla.hoja.instrucciones"));
            int f = 0;
            ayuda.value(f, 0, TextosCenso.texto("plantilla.titulo"));
            ayuda.style(f++, 0).bold().fontSize(14).set();
            for (String nota : List.of("plantilla.nota1", "plantilla.nota2", "plantilla.nota3")) {
                ayuda.value(f++, 0, TextosCenso.texto(nota));
            }
            f++;
            String[] cabecera = {"plantilla.cabecera.columna", "plantilla.cabecera.ayuda", "plantilla.cabecera.ejemplo"};
            for (int c = 0; c < cabecera.length; c++) {
                ayuda.value(f, c, TextosCenso.texto(cabecera[c]));
                ayuda.style(f, c).bold().set();
            }
            f++;
            for (ColumnaImportacion columna : columnas) {
                ayuda.value(f, 0, TextosCenso.columna(columna));
                ayuda.value(f, 1, TextosCenso.texto("ayuda." + columna.codigo()));
                ayuda.value(f++, 2, TextosCenso.texto("ejemplo." + columna.codigo()));
            }
            f++;
            ayuda.value(f, 0, TextosCenso.texto("plantilla.categorias"));
            ayuda.style(f++, 0).bold().set();
            for (CategoriaCuota categoria : categorias.findAllByOrderByOrdenAscNombreAsc()) {
                if (categoria.isActiva()) {
                    ayuda.value(f++, 0, categoria.getNombre());
                }
            }
            ayuda.width(0, 28);
            ayuda.width(1, 90);
            ayuda.width(2, 22);
            libro.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return salida.toByteArray();
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private List<FilaValidada> validarFilas(byte[] fichero) {
        LectorFicheroCenso.Contenido contenido = LectorFicheroCenso.leer(fichero);
        servicioCategorias.crearIniciales();
        List<Existente> existentes = hermanos.findAll().stream()
                .map(h -> new Existente(h.getId(), h.getNumero(), h.getDniHuella(), h.getNombreBusqueda(),
                        h.getFechaNacimiento(), h.getEstado(), h.getPagadorId()))
                .toList();
        List<Categoria> lista = categorias.findAllByOrderByOrdenAscNombreAsc().stream()
                .map(c -> new Categoria(c.getId(), c.getNombre(), c.isActiva(), c.isPorDefecto())).toList();
        Censo censo = new Censo(existentes, lista, new HashSet<>(mandatos.referencias()), LocalDate.now(MADRID));
        return validador.validar(contenido, censo);
    }

    private static InformeImportacion informe(String huella, List<FilaValidada> filas) {
        int nuevas = 0;
        int omitidas = 0;
        int conErrores = 0;
        List<ErrorImportacion> errores = new ArrayList<>();
        List<FilaImportacion> vista = new ArrayList<>(filas.size());
        for (FilaValidada fila : filas) {
            switch (fila.resultado()) {
                case NUEVA -> nuevas++;
                case YA_EN_CENSO -> omitidas++;
                case ERROR -> conErrores++;
            }
            for (ErrorImportacion error : fila.errores()) {
                if (errores.size() < ValidadorImportacion.ERRORES_MAXIMOS) {
                    errores.add(error);
                }
            }
            vista.add(new FilaImportacion(fila.fila(), fila.numero(), fila.nombre(), fila.resultado()));
        }
        return new InformeImportacion(huella, filas.size(), nuevas, omitidas, conErrores, errores, vista);
    }

    /** Una sola importación a la vez por entidad, hasta el final de la transacción. */
    private void bloquearEntidad() {
        Boolean libre = jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(hashtext(?))", Boolean.class,
                "censo.importacion:" + ContextoEntidad.entidadActivaObligatoria());
        if (!Boolean.TRUE.equals(libre)) {
            throw new ExcepcionNegocio(CodigoError.IMPORTACION_EN_CURSO);
        }
    }

    static String huella(byte[] fichero) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(fichero));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static DatosHermano conPagador(DatosHermano d, UUID pagador) {
        return new DatosHermano(d.numero(), d.nombre(), d.apellido1(), d.apellido2(), d.dni(), d.fechaNacimiento(),
                d.sexo(), d.fechaAlta(), d.email(), d.telefono(), d.direccion(), d.codigoPostal(), d.localidad(),
                d.provincia(), d.iban(), null, d.observaciones(), d.categoriaId(), pagador);
    }

    /** El fichero tiene errores: no se ha importado nada. Lleva el informe para enseñarlos. */
    public static final class ImportacionConErrores extends ExcepcionNegocio {

        private final transient InformeImportacion informe;

        ImportacionConErrores(InformeImportacion informe) {
            super(CodigoError.IMPORTACION_CON_ERRORES);
            this.informe = informe;
        }

        public InformeImportacion informe() {
            return informe;
        }
    }
}
