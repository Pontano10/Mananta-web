package es.mananta.censo;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

import es.mananta.censo.LectorFicheroCenso.Contenido;
import es.mananta.censo.LectorFicheroCenso.FilaCruda;
import es.mananta.censo.api.DatosHermano;
import es.mananta.censo.api.DatosMandato;
import es.mananta.censo.api.ErrorImportacion;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.ResultadoFila;
import es.mananta.censo.api.Sexo;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.validacion.Identificadores;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

/**
 * Reglas de la importación del censo (S18), sin base de datos: recibe el contenido del fichero y una foto
 * del censo de la entidad y decide qué pasa con cada fila. Aplica las mismas restricciones que el alta
 * manual ({@link DatosHermano}, S15–S17) más las del fichero.
 *
 * <p>Un hermano «ya está en el censo» (D-S18-1) si coincide por número; si no trae número o no coincide,
 * por DNI; y si tampoco, por nombre completo y fecha de nacimiento (ambas vacías cuentan como iguales).
 * Si el número coincide pero el DNI o el nombre son de otra persona, es un error.
 */
final class ValidadorImportacion {

    static final int ERRORES_MAXIMOS = 1_000;

    private static final Pattern NUMERO = Pattern.compile("^[0-9]{1,7}$");
    private static final Pattern SERIE_EXCEL = Pattern.compile("^[0-9]{1,6}(\\.[0-9]+)?$");
    private static final Pattern REFERENCIA = Pattern.compile("^(?!/)(?!.*//)(?!.*/$)[A-Z0-9/?:().,'+-]{1,35}$");
    private static final LocalDate ORIGEN_EXCEL = LocalDate.of(1899, 12, 30);
    private static final List<DateTimeFormatter> FORMATOS_FECHA = List.of(
            DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("d-M-uuuu").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT),
            DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(ResolverStyle.STRICT));

    /** Hermano ya guardado en la entidad, con lo justo para cruzarlo con el fichero. */
    record Existente(UUID id, int numero, String dniHuella, String nombreBusqueda, LocalDate fechaNacimiento,
            EstadoHermano estado, UUID pagadorId) {
    }

    record Categoria(UUID id, String nombre, boolean activa, boolean porDefecto) {
    }

    /** Foto del censo de la entidad activa. */
    record Censo(List<Existente> hermanos, List<Categoria> categorias, Set<String> referencias, LocalDate hoy) {
    }

    /** Fila ya decidida. {@code datos}, {@code numeroPagador} y {@code mandato} solo en las nuevas. */
    record FilaValidada(int fila, Integer numero, String nombre, ResultadoFila resultado,
            List<ErrorImportacion> errores, DatosHermano datos, Integer numeroPagador, DatosMandato mandato) {
    }

    private final Validator validador;
    private final Function<String, String> huellaDni;

    /**
     * @param validador Bean Validation, para aplicar las anotaciones de {@link DatosHermano}
     * @param huellaDni huella de búsqueda de un DNI ya normalizado (la misma que guarda la ficha)
     */
    ValidadorImportacion(Validator validador, Function<String, String> huellaDni) {
        this.validador = validador;
        this.huellaDni = huellaDni;
    }

    List<FilaValidada> validar(Contenido contenido, Censo censo) {
        Map<ColumnaImportacion, Integer> columnas = columnas(contenido.encabezado());
        List<Borrador> borradores = contenido.filas().stream().map(f -> leer(f, columnas, censo.hoy())).toList();

        Map<Integer, Existente> porNumero = new HashMap<>();
        Map<String, Existente> porDni = new HashMap<>();
        Map<String, Existente> porNombre = new HashMap<>();
        for (Existente e : censo.hermanos()) {
            porNumero.put(e.numero(), e);
            if (e.dniHuella() != null) {
                porDni.put(e.dniHuella(), e);
            }
            porNombre.putIfAbsent(clavePersona(e.nombreBusqueda(), e.fechaNacimiento()), e);
        }

        // 1. Cruce con el censo y repetidas dentro del fichero.
        Set<Integer> numerosVistos = new HashSet<>();
        Set<String> dnisVistos = new HashSet<>();
        Set<String> personasVistas = new HashSet<>();
        for (Borrador b : borradores) {
            if (!b.errores.isEmpty()) {
                continue;
            }
            Existente porSuNumero = b.numero == null ? null : porNumero.get(b.numero);
            if (porSuNumero != null) {
                if (mismaPersona(b, porSuNumero)) {
                    b.existente = porSuNumero;
                } else {
                    b.error(ColumnaImportacion.NUMERO, "numero_de_otro_hermano");
                }
                continue;
            }
            Existente coincide = b.dniHuella == null ? porNombre.get(b.clavePersona()) : porDni.get(b.dniHuella);
            if (coincide != null) {
                b.existente = coincide;
                continue;
            }
            boolean repetida = (b.numero != null && !numerosVistos.add(b.numero))
                    | (b.dniHuella != null && !dnisVistos.add(b.dniHuella))
                    | !personasVistas.add(b.clavePersona());
            if (repetida) {
                b.error((String) null, "repetida_en_fichero");
            }
        }

        // 2. Números de las nuevas sin número: el siguiente libre, en el orden del fichero.
        int siguiente = 1 + Math.max(
                censo.hermanos().stream().mapToInt(Existente::numero).max().orElse(0),
                borradores.stream().filter(b -> b.numero != null).mapToInt(b -> b.numero).max().orElse(0));
        for (Borrador b : borradores) {
            if (b.nueva() && b.numero == null) {
                b.numeroAsignado = siguiente++;
            }
        }

        // 3. Categoría, pagador y mandato de las nuevas.
        Map<Integer, Borrador> nuevasPorNumero = new HashMap<>();
        Set<Integer> pagadoresEnFichero = new HashSet<>();
        for (Borrador b : borradores) {
            if (b.nueva() && b.numero != null) {
                nuevasPorNumero.put(b.numero, b);
            }
            if (b.nueva() && b.numeroPagador != null) {
                pagadoresEnFichero.add(b.numeroPagador);
            }
        }
        Set<String> referenciasVistas = new HashSet<>();
        for (Borrador b : borradores) {
            if (!b.nueva()) {
                continue;
            }
            categoria(b, censo.categorias());
            pagador(b, porNumero, nuevasPorNumero, pagadoresEnFichero);
            mandato(b, censo.referencias(), referenciasVistas);
        }
        return borradores.stream().map(Borrador::resultado).toList();
    }

    // --- Encabezado ------------------------------------------------------------------------------

    private static Map<ColumnaImportacion, Integer> columnas(List<String> encabezado) {
        Map<ColumnaImportacion, Integer> columnas = new EnumMap<>(ColumnaImportacion.class);
        for (int i = 0; i < encabezado.size(); i++) {
            String texto = encabezado.get(i);
            if (texto.isBlank()) {
                continue;
            }
            int posicion = i;
            ColumnaImportacion columna = ColumnaImportacion.deEncabezado(texto).orElseThrow(() -> new ExcepcionNegocio(
                    CodigoError.FICHERO_NO_VALIDO, "No se reconoce la columna «" + recortar(texto) + "» (columna "
                            + (posicion + 1) + "). Usa los nombres de la plantilla."));
            if (columnas.putIfAbsent(columna, i) != null) {
                throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO,
                        "La columna «" + TextosCenso.columna(columna) + "» está repetida.");
            }
        }
        for (ColumnaImportacion obligatoria : ColumnaImportacion.OBLIGATORIAS) {
            if (!columnas.containsKey(obligatoria)) {
                throw new ExcepcionNegocio(CodigoError.FICHERO_NO_VALIDO,
                        "Falta la columna «" + TextosCenso.columna(obligatoria) + "». Usa la plantilla.");
            }
        }
        return columnas;
    }

    // --- Lectura de una fila ---------------------------------------------------------------------

    private Borrador leer(FilaCruda fila, Map<ColumnaImportacion, Integer> columnas, LocalDate hoy) {
        Borrador b = new Borrador(fila.fila());
        Function<ColumnaImportacion, String> celda = c -> {
            Integer i = columnas.get(c);
            if (i == null || i >= fila.celdas().size()) {
                return null;
            }
            String valor = fila.celdas().get(i);
            return valor == null || valor.isBlank() ? null : valor.strip();
        };
        b.numero = entero(b, ColumnaImportacion.NUMERO, celda.apply(ColumnaImportacion.NUMERO));
        LocalDate nacimiento = fecha(b, ColumnaImportacion.FECHA_NACIMIENTO, celda.apply(ColumnaImportacion.FECHA_NACIMIENTO));
        LocalDate alta = fecha(b, ColumnaImportacion.FECHA_ALTA, celda.apply(ColumnaImportacion.FECHA_ALTA));
        Sexo sexo = sexo(b, celda.apply(ColumnaImportacion.SEXO));
        b.numeroPagador = entero(b, ColumnaImportacion.NUMERO_PAGADOR, celda.apply(ColumnaImportacion.NUMERO_PAGADOR));
        b.referencia = celda.apply(ColumnaImportacion.REFERENCIA_MANDATO);
        b.fechaFirma = fecha(b, ColumnaImportacion.FECHA_FIRMA_MANDATO, celda.apply(ColumnaImportacion.FECHA_FIRMA_MANDATO));
        b.categoria = celda.apply(ColumnaImportacion.CATEGORIA);

        DatosHermano datos = new DatosHermano(b.numero, celda.apply(ColumnaImportacion.NOMBRE),
                celda.apply(ColumnaImportacion.APELLIDO1), celda.apply(ColumnaImportacion.APELLIDO2),
                celda.apply(ColumnaImportacion.DNI), nacimiento, sexo, alta, celda.apply(ColumnaImportacion.EMAIL),
                celda.apply(ColumnaImportacion.TELEFONO), celda.apply(ColumnaImportacion.DIRECCION),
                celda.apply(ColumnaImportacion.CODIGO_POSTAL), celda.apply(ColumnaImportacion.LOCALIDAD),
                celda.apply(ColumnaImportacion.PROVINCIA), celda.apply(ColumnaImportacion.IBAN), null,
                celda.apply(ColumnaImportacion.OBSERVACIONES), null, null);
        Set<String> conError = new HashSet<>();
        for (ConstraintViolation<DatosHermano> v : validador.validate(datos)) {
            String campo = v.getPropertyPath().toString();
            if (conError.add(campo)) {
                b.error(campo, codigo(v));
            }
        }
        if (nacimiento != null && alta != null && alta.isBefore(nacimiento)) {
            b.error(ColumnaImportacion.FECHA_ALTA, "alta_anterior_nacimiento");
        }
        if (b.fechaFirma != null && b.fechaFirma.isAfter(hoy)) {
            b.error(ColumnaImportacion.FECHA_FIRMA_MANDATO, "fecha_futura");
        }
        b.datos = datos;
        b.nombre = nombreCompleto(datos);
        if (datos.nombre() != null && datos.apellido1() != null) {
            b.nombreBusqueda = Hermano.paraBuscar(String.join(" ", datos.nombre(), datos.apellido1(),
                    datos.apellido2() == null ? "" : datos.apellido2()));
        }
        b.fechaNacimiento = nacimiento;
        String dni = Identificadores.normalizarDocumento(datos.dni());
        b.dniHuella = dni == null || !Identificadores.esDniONieValido(dni) ? null : huellaDni.apply(dni);
        return b;
    }

    /** Código estable del error a partir de la anotación que falla. */
    private static String codigo(ConstraintViolation<?> v) {
        String anotacion = v.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName();
        return switch (anotacion) {
            case "NotBlank", "NotNull" -> "obligatorio";
            case "Size" -> "texto_largo";
            case "DniNie" -> "dni_no_valido";
            case "Iban" -> "iban_no_valido";
            case "Email" -> "email_no_valido";
            case "Past", "PastOrPresent" -> "fecha_futura";
            case "Positive", "Max" -> "numero_no_valido";
            default -> "formato_no_valido";
        };
    }

    private static Integer entero(Borrador b, ColumnaImportacion columna, String valor) {
        if (valor == null) {
            return null;
        }
        if (!NUMERO.matcher(valor).matches() || Integer.parseInt(valor) == 0) {
            b.error(columna, "numero_no_valido");
            return null;
        }
        return Integer.parseInt(valor);
    }

    /** dd/mm/aaaa, dd-mm-aaaa, dd.mm.aaaa, aaaa-mm-dd o una fecha de Excel (su número de serie). */
    static Optional<LocalDate> fecha(String valor) {
        if (SERIE_EXCEL.matcher(valor).matches()) {
            long dias = (long) Double.parseDouble(valor);
            return dias < 1 || dias > 2_958_465 ? Optional.empty() : Optional.of(ORIGEN_EXCEL.plusDays(dias));
        }
        for (DateTimeFormatter formato : FORMATOS_FECHA) {
            try {
                return Optional.of(LocalDate.parse(valor, formato));
            } catch (DateTimeParseException e) {
                // Se prueba el siguiente formato.
            }
        }
        return Optional.empty();
    }

    private static LocalDate fecha(Borrador b, ColumnaImportacion columna, String valor) {
        if (valor == null) {
            return null;
        }
        Optional<LocalDate> fecha = fecha(valor);
        if (fecha.isEmpty() || fecha.get().getYear() < 1900) {
            b.error(columna, "formato_fecha");
            return null;
        }
        return fecha.get();
    }

    static Optional<Sexo> sexo(String valor) {
        return switch (ColumnaImportacion.normalizar(valor)) {
            case "mujer", "m" -> Optional.of(Sexo.MUJER);
            case "hombre", "h", "varon" -> Optional.of(Sexo.HOMBRE);
            case "otro", "o" -> Optional.of(Sexo.OTRO);
            default -> Optional.empty();
        };
    }

    private static Sexo sexo(Borrador b, String valor) {
        if (valor == null) {
            return null;
        }
        Optional<Sexo> sexo = sexo(valor);
        if (sexo.isEmpty()) {
            b.error(ColumnaImportacion.SEXO, "sexo_no_valido");
        }
        return sexo.orElse(null);
    }

    // --- Cruce con el censo ----------------------------------------------------------------------

    /** El número coincide: es la misma persona si el DNI coincide o, si falta en alguno, el nombre. */
    private static boolean mismaPersona(Borrador b, Existente e) {
        if (b.dniHuella != null && e.dniHuella() != null) {
            return b.dniHuella.equals(e.dniHuella());
        }
        return Objects.equals(b.nombreBusqueda, e.nombreBusqueda());
    }

    private static String clavePersona(String nombreBusqueda, LocalDate nacimiento) {
        return nombreBusqueda + "|" + (nacimiento == null ? "" : nacimiento.toString());
    }

    private static void categoria(Borrador b, List<Categoria> categorias) {
        if (b.categoria == null) {
            categorias.stream().filter(Categoria::porDefecto).findFirst().ifPresent(c -> b.categoriaId = c.id());
            return;
        }
        String buscada = ColumnaImportacion.normalizar(b.categoria);
        Optional<Categoria> categoria = categorias.stream()
                .filter(c -> ColumnaImportacion.normalizar(c.nombre()).equals(buscada)).findFirst();
        if (categoria.isEmpty()) {
            b.error(ColumnaImportacion.CATEGORIA, "categoria_desconocida");
        } else if (!categoria.get().activa()) {
            b.error(ColumnaImportacion.CATEGORIA, "categoria_inactiva");
        } else {
            b.categoriaId = categoria.get().id();
        }
    }

    /**
     * Reglas de S17 (D-S17-1): el pagador es otro hermano de alta, del censo o de este fichero, que se paga a
     * sí mismo; y quien paga a otros no puede tener pagador.
     */
    private static void pagador(Borrador b, Map<Integer, Existente> censo, Map<Integer, Borrador> nuevas,
            Set<Integer> pagadoresEnFichero) {
        if (b.numeroPagador == null) {
            return;
        }
        int propio = b.numero != null ? b.numero : b.numeroAsignado;
        if (b.numeroPagador == propio) {
            b.error(ColumnaImportacion.NUMERO_PAGADOR, "pagador_no_valido");
            return;
        }
        if (b.numero != null && pagadoresEnFichero.contains(b.numero)) {
            b.error(ColumnaImportacion.NUMERO_PAGADOR, "pagador_no_valido");
            return;
        }
        Existente existente = censo.get(b.numeroPagador);
        if (existente != null) {
            if (existente.estado() != EstadoHermano.ACTIVO || existente.pagadorId() != null) {
                b.error(ColumnaImportacion.NUMERO_PAGADOR, "pagador_no_valido");
            }
            return;
        }
        Borrador otra = nuevas.get(b.numeroPagador);
        if (otra == null) {
            b.error(ColumnaImportacion.NUMERO_PAGADOR, "pagador_desconocido");
        } else if (otra.numeroPagador != null) {
            b.error(ColumnaImportacion.NUMERO_PAGADOR, "pagador_no_valido");
        }
    }

    private static void mandato(Borrador b, Set<String> referenciasCenso, Set<String> referenciasVistas) {
        boolean conReferencia = b.referencia != null;
        boolean conFecha = b.fechaFirma != null;
        if (!conReferencia && !conFecha) {
            return;
        }
        if (!conReferencia) {
            b.error(ColumnaImportacion.REFERENCIA_MANDATO, "mandato_incompleto");
            return;
        }
        String referencia = b.referencia.toUpperCase(Locale.ROOT);
        if (!REFERENCIA.matcher(referencia).matches()) {
            b.error(ColumnaImportacion.REFERENCIA_MANDATO, "referencia_no_valida");
            return;
        }
        if (referenciasCenso.contains(referencia) || !referenciasVistas.add(referencia)) {
            b.error(ColumnaImportacion.REFERENCIA_MANDATO, "referencia_duplicada");
            return;
        }
        if (!conFecha) {
            b.error(ColumnaImportacion.FECHA_FIRMA_MANDATO, "mandato_incompleto");
            return;
        }
        if (b.datos.iban() == null) {
            b.error(ColumnaImportacion.IBAN, "mandato_sin_iban");
            return;
        }
        b.mandato = new DatosMandato(referencia, b.fechaFirma, null);
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private static String nombreCompleto(DatosHermano d) {
        List<String> lista = new ArrayList<>();
        for (String parte : new String[] {d.nombre(), d.apellido1(), d.apellido2()}) {
            if (parte != null && !parte.isBlank()) {
                lista.add(parte.strip());
            }
        }
        String nombre = String.join(" ", lista);
        return nombre.length() > 200 ? nombre.substring(0, 200) : nombre;
    }

    private static String recortar(String texto) {
        String limpio = texto.strip().replaceAll("\\p{Cntrl}", "");
        return limpio.length() > 40 ? limpio.substring(0, 40) + "…" : limpio;
    }

    /** Estado de una fila mientras se valida. */
    private static final class Borrador {
        final int fila;
        final List<ErrorImportacion> errores = new ArrayList<>();
        Integer numero;
        Integer numeroAsignado;
        Integer numeroPagador;
        String referencia;
        LocalDate fechaFirma;
        String categoria;
        UUID categoriaId;
        DatosHermano datos;
        String nombre;
        String nombreBusqueda;
        LocalDate fechaNacimiento;
        String dniHuella;
        Existente existente;
        DatosMandato mandato;

        Borrador(int fila) {
            this.fila = fila;
        }

        void error(ColumnaImportacion columna, String codigo) {
            error(columna == null ? null : columna.codigo(), codigo);
        }

        void error(String columna, String codigo) {
            errores.add(new ErrorImportacion(fila, columna, codigo));
        }

        boolean nueva() {
            return errores.isEmpty() && existente == null;
        }

        String clavePersona() {
            return ValidadorImportacion.clavePersona(nombreBusqueda, fechaNacimiento);
        }

        FilaValidada resultado() {
            if (!errores.isEmpty()) {
                return new FilaValidada(fila, numero, nombre, ResultadoFila.ERROR, List.copyOf(errores), null, null,
                        null);
            }
            if (existente != null) {
                return new FilaValidada(fila, existente.numero(), nombre, ResultadoFila.YA_EN_CENSO, List.of(), null,
                        null, null);
            }
            int definitivo = numero != null ? numero : numeroAsignado;
            DatosHermano conNumero = new DatosHermano(definitivo, datos.nombre(), datos.apellido1(), datos.apellido2(),
                    datos.dni(), datos.fechaNacimiento(), datos.sexo(), datos.fechaAlta(), datos.email(),
                    datos.telefono(), datos.direccion(), datos.codigoPostal(), datos.localidad(), datos.provincia(),
                    datos.iban(), null, datos.observaciones(), categoriaId, null);
            return new FilaValidada(fila, definitivo, nombre, ResultadoFila.NUEVA, List.of(), conNumero, numeroPagador,
                    mandato);
        }
    }
}
