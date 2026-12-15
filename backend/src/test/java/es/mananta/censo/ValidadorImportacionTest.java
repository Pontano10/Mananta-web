package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import es.mananta.censo.LectorFicheroCenso.Contenido;
import es.mananta.censo.LectorFicheroCenso.FilaCruda;
import es.mananta.censo.ValidadorImportacion.Categoria;
import es.mananta.censo.ValidadorImportacion.Censo;
import es.mananta.censo.ValidadorImportacion.Existente;
import es.mananta.censo.ValidadorImportacion.FilaValidada;
import es.mananta.censo.api.EstadoHermano;
import es.mananta.censo.api.ResultadoFila;
import es.mananta.censo.api.Sexo;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

/** Reglas de la importación del censo sin base de datos (S18). Todos los datos son ficticios. */
class ValidadorImportacionTest {

    private static final LocalDate HOY = LocalDate.of(2026, 12, 15);
    private static final UUID ADULTO = UUID.randomUUID();
    private static final UUID MENOR = UUID.randomUUID();
    private static final UUID ANTIGUA = UUID.randomUUID();
    private static final List<Categoria> CATEGORIAS = List.of(new Categoria(ADULTO, "Adulto", true, true),
            new Categoria(MENOR, "Menor", true, false), new Categoria(ANTIGUA, "Antigua", false, false));
    private static final String IBAN = "ES9121000418450200051332";
    private static final List<String> ENCABEZADO = List.of("Número", "Nombre", "Primer apellido", "Segundo apellido",
            "DNI/NIE", "Fecha de nacimiento", "Sexo", "Fecha de alta", "IBAN", "Categoría", "Número del pagador",
            "Referencia del mandato", "Fecha de firma del mandato", "Correo electrónico");

    private static ValidatorFactory fabrica;
    private static ValidadorImportacion validador;

    @BeforeAll
    static void preparar() {
        fabrica = Validation.buildDefaultValidatorFactory();
        validador = new ValidadorImportacion(fabrica.getValidator(), dni -> "huella:" + dni);
    }

    @AfterAll
    static void cerrar() {
        fabrica.close();
    }

    @Test
    void unaFilaCorrectaEsNuevaConSusDatosConvertidos() {
        List<FilaValidada> filas = validar(censoVacio(),
                fila(2, "12", "maría", "garcía", "lópez", "12345678z", "15/03/1980", "M", "2010-01-01", IBAN,
                        "menor", "", "h000012-01", "01.02.2020", "Maria@Example.com"));
        FilaValidada fila = filas.getFirst();
        assertThat(fila.resultado()).isEqualTo(ResultadoFila.NUEVA);
        assertThat(fila.errores()).isEmpty();
        assertThat(fila.numero()).isEqualTo(12);
        assertThat(fila.datos().fechaNacimiento()).isEqualTo(LocalDate.of(1980, 3, 15));
        assertThat(fila.datos().fechaAlta()).isEqualTo(LocalDate.of(2010, 1, 1));
        assertThat(fila.datos().sexo()).isEqualTo(Sexo.MUJER);
        assertThat(fila.datos().categoriaId()).isEqualTo(MENOR);
        assertThat(fila.mandato().referencia()).isEqualTo("H000012-01");
        assertThat(fila.mandato().fechaFirma()).isEqualTo(LocalDate.of(2020, 2, 1));
    }

    @Test
    void cadaErrorDeFormatoSeÑalaFilaColumnaYMotivo() {
        List<FilaValidada> filas = validar(censoVacio(),
                fila(2, "abc", "", "Ruiz", "", "12345678A", "31/02/1990", "X", "", "ES00", "", "", "", "", "no-es-correo"),
                fila(3, "", "Ana", "Ruiz", "", "", "2030-01-01", "", "", "", "", "", "", "", ""),
                fila(4, "", "Eva", "Ruiz", "", "", "01/01/2000", "", "01/01/1990", "", "Antigua", "", "", "", ""));
        assertThat(errores(filas.get(0))).containsExactlyInAnyOrder("numero:numero_no_valido", "nombre:obligatorio",
                "dni:dni_no_valido", "fechaNacimiento:formato_fecha", "sexo:sexo_no_valido", "iban:iban_no_valido",
                "email:email_no_valido");
        assertThat(errores(filas.get(1))).containsExactly("fechaNacimiento:fecha_futura");
        assertThat(errores(filas.get(2))).containsExactlyInAnyOrder("fechaAlta:alta_anterior_nacimiento");
        assertThat(filas).allMatch(f -> f.resultado() == ResultadoFila.ERROR);
        assertThat(filas.get(0).errores()).allMatch(e -> e.fila() == 2);
    }

    @Test
    void laCategoriaDesactivadaNoSeAsignaYSinCategoriaVaLaDePorDefecto() {
        List<FilaValidada> filas = validar(censoVacio(),
                fila(2, "", "Ana", "Ruiz", "", "", "", "", "", "", "ANTIGUA", "", "", "", ""),
                fila(3, "", "Eva", "Ruiz", "", "", "", "", "", "", "", "", "", "", ""),
                fila(4, "", "Luz", "Ruiz", "", "", "", "", "", "", "Inexistente", "", "", "", ""));
        assertThat(errores(filas.get(0))).containsExactly("categoria:categoria_inactiva");
        assertThat(filas.get(1).datos().categoriaId()).isEqualTo(ADULTO);
        assertThat(errores(filas.get(2))).containsExactly("categoria:categoria_desconocida");
    }

    @Test
    void losEncabezadosSeReconocenSinTildesNiMayusculasYEnCualquierOrden() {
        Contenido contenido = new Contenido(List.of("PRIMER APELLIDO", "nombre", "N.º", "fecha nacimiento", ""),
                List.of(new FilaCruda(2, List.of("Ruiz", "Ana", "5", "1/2/2001", "ignorada"))));
        FilaValidada fila = validador.validar(contenido, censoVacio()).getFirst();
        assertThat(fila.resultado()).isEqualTo(ResultadoFila.NUEVA);
        assertThat(fila.numero()).isEqualTo(5);
        assertThat(fila.datos().nombre()).isEqualTo("Ana");
        assertThat(fila.datos().fechaNacimiento()).isEqualTo(LocalDate.of(2001, 2, 1));
    }

    @Test
    void unEncabezadoDesconocidoRepetidoOIncompletoRechazaElFichero() {
        assertThat(errorDeFichero(List.of("Nombre", "Primer apellido", "Mote"))).contains("Mote");
        assertThat(errorDeFichero(List.of("Nombre", "Primer apellido", "Apellido"))).contains("repetida");
        assertThat(errorDeFichero(List.of("Nombre", "Segundo apellido"))).contains("Primer apellido");
    }

    @Test
    void lasFechasAdmitenLosFormatosHabitualesYLaDeExcel() {
        assertThat(ValidadorImportacion.fecha("03/05/1990")).contains(LocalDate.of(1990, 5, 3));
        assertThat(ValidadorImportacion.fecha("3-5-1990")).contains(LocalDate.of(1990, 5, 3));
        assertThat(ValidadorImportacion.fecha("1990-05-03")).contains(LocalDate.of(1990, 5, 3));
        assertThat(ValidadorImportacion.fecha("32874")).contains(LocalDate.of(1990, 1, 1));
        assertThat(ValidadorImportacion.fecha("29/02/2023")).isEmpty();
        assertThat(ValidadorImportacion.fecha("03/05/90")).isEmpty();
        assertThat(ValidadorImportacion.sexo("Varón")).contains(Sexo.HOMBRE);
        assertThat(ValidadorImportacion.sexo("mujer")).contains(Sexo.MUJER);
        assertThat(ValidadorImportacion.sexo("F")).isEmpty();
    }

    // --- Hermanos que ya están en el censo (D-S18-1) ---------------------------------------------

    @Test
    void reconoceAlHermanoDelCensoPorNumeroPorDniOPorNombreYNacimiento() {
        Existente ana = existente(1, "12345678Z", "ana ruiz", LocalDate.of(1990, 1, 1));
        Existente luis = existente(2, "87654321X", "luis perez", null);
        Existente eva = existente(3, null, "eva garcia sanz", LocalDate.of(1985, 6, 1));
        Censo censo = censo(List.of(ana, luis, eva));
        List<FilaValidada> filas = validar(censo,
                // Mismo número y mismo nombre (sin DNI en el fichero).
                fila(2, "1", "Ana", "Ruiz", "", "", "", "", "", "", "", "", "", "", ""),
                // Sin número, mismo DNI aunque el nombre esté escrito distinto.
                fila(3, "", "Luis Mª", "Pérez", "", "87654321-x", "", "", "", "", "", "", "", "", ""),
                // Sin número ni DNI: nombre (sin tildes ni mayúsculas) y fecha de nacimiento.
                fila(4, "", "EVA", "García", "Sanz", "", "01/06/1985", "", "", "", "", "", "", "", ""),
                // El número 1 es de Ana, pero esta fila es otra persona.
                fila(5, "1", "Rosa", "Ruiz", "", "", "", "", "", "", "", "", "", "", ""),
                // El número 2 es de Luis y el DNI no coincide.
                fila(6, "2", "Luis", "Pérez", "", "12345678Z", "", "", "", "", "", "", "", "", ""),
                // Mismo nombre que Eva pero otra fecha de nacimiento: es otra persona.
                fila(7, "", "Eva", "García", "Sanz", "", "02/06/1985", "", "", "", "", "", "", "", ""));
        assertThat(filas.subList(0, 3)).extracting(FilaValidada::resultado).containsOnly(ResultadoFila.YA_EN_CENSO);
        assertThat(filas.subList(0, 3)).extracting(FilaValidada::numero).containsExactly(1, 2, 3);
        assertThat(errores(filas.get(3))).containsExactly("numero:numero_de_otro_hermano");
        assertThat(errores(filas.get(4))).containsExactly("numero:numero_de_otro_hermano");
        assertThat(filas.get(5).resultado()).isEqualTo(ResultadoFila.NUEVA);
        assertThat(filas.get(5).numero()).isEqualTo(4);
    }

    @Test
    void lasFilasRepetidasEnElFicheroSonUnError() {
        List<FilaValidada> filas = validar(censoVacio(),
                fila(2, "10", "Ana", "Ruiz", "", "", "", "", "", "", "", "", "", "", ""),
                fila(3, "10", "Rosa", "Ruiz", "", "", "", "", "", "", "", "", "", "", ""),
                fila(4, "", "Luis", "Pérez", "", "87654321X", "", "", "", "", "", "", "", "", ""),
                fila(5, "", "Luis", "Perez", "", "87654321X", "", "", "", "", "", "", "", "", ""),
                fila(6, "", "Ana", "Ruiz", "", "", "", "", "", "", "", "", "", "", ""));
        assertThat(filas).extracting(FilaValidada::resultado).containsExactly(ResultadoFila.NUEVA, ResultadoFila.ERROR,
                ResultadoFila.NUEVA, ResultadoFila.ERROR, ResultadoFila.ERROR);
        assertThat(errores(filas.get(1))).containsExactly("null:repetida_en_fichero");
    }

    @Test
    void sinNumeroSeAsignaElSiguienteLibreDelCensoYDelFicheroEnOrden() {
        List<FilaValidada> filas = validar(censo(List.of(existente(30, null, "ana ruiz", null))),
                fila(2, "", "Uno", "Ruiz", "", "", "", "", "", "", "", "", "", "", ""),
                fila(3, "45", "Dos", "Ruiz", "", "", "", "", "", "", "", "", "", "", ""),
                fila(4, "", "Tres", "Ruiz", "", "", "", "", "", "", "", "", "", "", ""));
        assertThat(filas).extracting(FilaValidada::numero).containsExactly(46, 45, 47);
        assertThat(filas.get(0).datos().numero()).isEqualTo(46);
    }

    // --- Pagador y mandato -----------------------------------------------------------------------

    @Test
    void elPagadorPuedeSerDelCensoODelFicheroYSeAplicanLasReglasDeS17() {
        Existente madre = existente(1, null, "madre ruiz", null);
        Existente pagada = new Existente(UUID.randomUUID(), 2, null, "pagada ruiz", null, EstadoHermano.ACTIVO, madre.id());
        Existente deBaja = new Existente(UUID.randomUUID(), 3, null, "baja ruiz", null, EstadoHermano.BAJA, null);
        List<FilaValidada> filas = validar(censo(List.of(madre, pagada, deBaja)),
                fila(2, "10", "Hijo", "Ruiz", "", "", "", "", "", "", "", "1", "", "", ""),
                fila(3, "11", "Padre", "Gil", "", "", "", "", "", "", "", "", "", "", ""),
                fila(4, "12", "Hija", "Gil", "", "", "", "", "", "", "", "11", "", "", ""),
                fila(5, "13", "Nieto", "Ruiz", "", "", "", "", "", "", "", "2", "", "", ""),
                fila(6, "14", "Otro", "Ruiz", "", "", "", "", "", "", "", "3", "", "", ""),
                fila(7, "15", "Solo", "Ruiz", "", "", "", "", "", "", "", "15", "", "", ""),
                fila(8, "16", "Nadie", "Ruiz", "", "", "", "", "", "", "", "99", "", "", ""),
                // Cadena dentro del fichero: 18 paga a 17, pero 18 tiene a su vez pagador.
                fila(9, "17", "Cadena", "Ruiz", "", "", "", "", "", "", "", "18", "", "", ""),
                fila(10, "18", "Medio", "Ruiz", "", "", "", "", "", "", "", "11", "", "", ""));
        assertThat(filas.get(0).resultado()).isEqualTo(ResultadoFila.NUEVA);
        assertThat(filas.get(0).numeroPagador()).isEqualTo(1);
        assertThat(filas.get(2).resultado()).isEqualTo(ResultadoFila.NUEVA);
        assertThat(errores(filas.get(3))).containsExactly("numeroPagador:pagador_no_valido");
        assertThat(errores(filas.get(4))).containsExactly("numeroPagador:pagador_no_valido");
        assertThat(errores(filas.get(5))).containsExactly("numeroPagador:pagador_no_valido");
        assertThat(errores(filas.get(6))).containsExactly("numeroPagador:pagador_desconocido");
        assertThat(errores(filas.get(7))).containsExactly("numeroPagador:pagador_no_valido");
        assertThat(errores(filas.get(8))).containsExactly("numeroPagador:pagador_no_valido");
    }

    @Test
    void elMandatoExigeReferenciaFechaEIbanYUnaReferenciaLibre() {
        Censo censo = new Censo(List.of(), CATEGORIAS, Set.of("USADA-1"), HOY);
        List<FilaValidada> filas = validar(censo,
                fila(2, "", "A", "Ruiz", "", "", "", "", "", IBAN, "", "", "REF-1", "", ""),
                fila(3, "", "B", "Ruiz", "", "", "", "", "", IBAN, "", "", "", "01/01/2020", ""),
                fila(4, "", "C", "Ruiz", "", "", "", "", "", "", "", "", "REF-2", "01/01/2020", ""),
                fila(5, "", "D", "Ruiz", "", "", "", "", "", IBAN, "", "", "con espacio", "01/01/2020", ""),
                fila(6, "", "E", "Ruiz", "", "", "", "", "", IBAN, "", "", "usada-1", "01/01/2020", ""),
                fila(7, "", "F", "Ruiz", "", "", "", "", "", IBAN, "", "", "REF-3", "01/01/2020", ""),
                fila(8, "", "G", "Ruiz", "", "", "", "", "", IBAN, "", "", "ref-3", "01/01/2020", ""),
                fila(9, "", "H", "Ruiz", "", "", "", "", "", IBAN, "", "", "REF-4", "01/01/2027", ""),
                fila(10, "", "I", "Ruiz", "", "", "", "", "", IBAN, "", "", "", "", ""));
        assertThat(errores(filas.get(0))).containsExactly("fechaFirmaMandato:mandato_incompleto");
        assertThat(errores(filas.get(1))).containsExactly("referenciaMandato:mandato_incompleto");
        assertThat(errores(filas.get(2))).containsExactly("iban:mandato_sin_iban");
        assertThat(errores(filas.get(3))).containsExactly("referenciaMandato:referencia_no_valida");
        assertThat(errores(filas.get(4))).containsExactly("referenciaMandato:referencia_duplicada");
        assertThat(filas.get(5).resultado()).isEqualTo(ResultadoFila.NUEVA);
        assertThat(errores(filas.get(6))).containsExactly("referenciaMandato:referencia_duplicada");
        assertThat(errores(filas.get(7))).contains("fechaFirmaMandato:fecha_futura");
        assertThat(filas.get(8).resultado()).isEqualTo(ResultadoFila.NUEVA);
        assertThat(filas.get(8).mandato()).isNull();
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private static List<FilaValidada> validar(Censo censo, FilaCruda... filas) {
        return validador.validar(new Contenido(ENCABEZADO, Arrays.asList(filas)), censo);
    }

    private static String errorDeFichero(List<String> encabezado) {
        try {
            validador.validar(new Contenido(encabezado, List.of(new FilaCruda(2, List.of("Ana", "Ruiz", "x")))),
                    censoVacio());
        } catch (ExcepcionNegocio e) {
            assertThat(e.codigo()).isEqualTo(CodigoError.FICHERO_NO_VALIDO);
            return e.getMessage();
        }
        throw new AssertionError("El fichero se ha aceptado");
    }

    private static FilaCruda fila(int numero, String... celdas) {
        return new FilaCruda(numero, new ArrayList<>(Arrays.asList(celdas)));
    }

    private static List<String> errores(FilaValidada fila) {
        return fila.errores().stream().map(e -> e.columna() + ":" + e.codigo()).collect(Collectors.toList());
    }

    private static Existente existente(int numero, String dni, String nombreBusqueda, LocalDate nacimiento) {
        return new Existente(UUID.randomUUID(), numero, dni == null ? null : "huella:" + dni, nombreBusqueda, nacimiento,
                EstadoHermano.ACTIVO, null);
    }

    private static Censo censoVacio() {
        return censo(List.of());
    }

    private static Censo censo(List<Existente> hermanos) {
        return new Censo(hermanos, CATEGORIAS, Set.of(), HOY);
    }
}
