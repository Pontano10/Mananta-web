package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.Charset;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import es.mananta.censo.LectorFicheroCenso.Contenido;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;

class LectorFicheroCensoTest {

    @Test
    void leeUnExcelConSuEncabezadoYNumerosDeFila() throws Exception {
        byte[] fichero = FicherosPrueba.xlsx(List.of(
                List.of("Número", "Nombre", "Primer apellido", "Fecha de nacimiento"),
                List.of(7, "Ana", "Ruiz", LocalDate.of(1990, 5, 3)),
                List.of(),
                List.of(8.0, "  Luis ", "Pérez")));
        Contenido contenido = LectorFicheroCenso.leer(fichero);
        assertThat(contenido.encabezado()).containsExactly("Número", "Nombre", "Primer apellido", "Fecha de nacimiento");
        assertThat(contenido.filas()).hasSize(2);
        assertThat(contenido.filas().get(0).fila()).isEqualTo(2);
        assertThat(contenido.filas().get(0).celdas()).startsWith("7", "Ana", "Ruiz");
        // La fecha de Excel llega como su número de serie y la valida después el validador.
        assertThat(ValidadorImportacion.fecha(contenido.filas().get(0).celdas().get(3))).contains(LocalDate.of(1990, 5, 3));
        assertThat(contenido.filas().get(1).fila()).isEqualTo(4);
        assertThat(contenido.filas().get(1).celdas()).startsWith("8", "Luis", "Pérez");
    }

    @Test
    void leeCsvConPuntoYComaYConComas() {
        Contenido puntoYComa = LectorFicheroCenso.leer(FicherosPrueba.csv("﻿Nombre;Primer apellido\nAna;\"Ruiz; de la Torre\"\n"));
        assertThat(puntoYComa.encabezado()).containsExactly("Nombre", "Primer apellido");
        assertThat(puntoYComa.filas().getFirst().celdas()).containsExactly("Ana", "Ruiz; de la Torre");

        Contenido comas = LectorFicheroCenso.leer(FicherosPrueba.csv("Nombre,Primer apellido,Observaciones\r\n"
                + "Ana,Ruiz,\"Dice \"\"hola\"\"\nen dos líneas\"\r\n\r\nLuis,Pérez,\r\n"));
        assertThat(comas.filas()).hasSize(2);
        assertThat(comas.filas().get(0).celdas()).containsExactly("Ana", "Ruiz", "Dice \"hola\"\nen dos líneas");
        assertThat(comas.filas().get(1).fila()).isEqualTo(5);
    }

    @Test
    void leeCsvGuardadoPorExcelEnWindows1252() {
        byte[] fichero = "Nombre;Primer apellido\nMaría;Muñoz\n".getBytes(Charset.forName("windows-1252"));
        assertThat(LectorFicheroCenso.leer(fichero).filas().getFirst().celdas()).containsExactly("María", "Muñoz");
    }

    @Test
    void rechazaFicherosVaciosAntiguosODeOtroTipo() {
        assertThat(codigo(() -> LectorFicheroCenso.leer(new byte[0]))).isEqualTo(CodigoError.FICHERO_VACIO);
        assertThat(codigo(() -> LectorFicheroCenso.leer(FicherosPrueba.csv("Nombre;Primer apellido\n"))))
                .isEqualTo(CodigoError.FICHERO_VACIO);
        byte[] xls = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, 0, 0, 0, 0};
        assertThat(codigo(() -> LectorFicheroCenso.leer(xls))).isEqualTo(CodigoError.FICHERO_NO_VALIDO);
        byte[] binario = {'M', 'Z', 0, 0, 1, 2, 3};
        assertThat(codigo(() -> LectorFicheroCenso.leer(binario))).isEqualTo(CodigoError.FICHERO_NO_VALIDO);
        assertThat(codigo(() -> LectorFicheroCenso.leer(FicherosPrueba.csv("Nombre;Apellido\n\"Ana;Ruiz\n"))))
                .isEqualTo(CodigoError.FICHERO_NO_VALIDO);
    }

    @Test
    void rechazaUnZipQueNoEsExcelOQueDescomprimidoEsEnorme() throws Exception {
        assertThat(codigo(() -> LectorFicheroCenso.leer(FicherosPrueba.bombaZip()))).isEqualTo(CodigoError.FICHERO_NO_VALIDO);
        byte[] zipCualquiera = new java.io.ByteArrayOutputStream() {
            {
                try (var zip = new java.util.zip.ZipOutputStream(this)) {
                    zip.putNextEntry(new java.util.zip.ZipEntry("documento.txt"));
                    zip.write("hola".getBytes());
                }
            }
        }.toByteArray();
        assertThat(codigo(() -> LectorFicheroCenso.leer(zipCualquiera))).isEqualTo(CodigoError.FICHERO_NO_VALIDO);
    }

    @Test
    void rechazaFicherosDemasiadoGrandesODeMasDe5000Filas() {
        assertThat(codigo(() -> LectorFicheroCenso.leer(new byte[LectorFicheroCenso.TAMANO_MAXIMO + 1])))
                .isEqualTo(CodigoError.FICHERO_DEMASIADO_GRANDE);
        StringBuilder csv = new StringBuilder("Nombre;Primer apellido\n");
        for (int i = 0; i <= LectorFicheroCenso.FILAS_MAXIMAS; i++) {
            csv.append("N").append(i).append(";A\n");
        }
        assertThat(codigo(() -> LectorFicheroCenso.leer(FicherosPrueba.csv(csv.toString()))))
                .isEqualTo(CodigoError.DEMASIADAS_FILAS);
        List<List<Object>> filas = new ArrayList<>();
        filas.add(List.of("Nombre", "Primer apellido"));
        for (int i = 0; i <= LectorFicheroCenso.FILAS_MAXIMAS; i++) {
            filas.add(List.of("N" + i, "A"));
        }
        assertThat(codigo(() -> LectorFicheroCenso.leer(FicherosPrueba.xlsx(filas)))).isEqualTo(CodigoError.DEMASIADAS_FILAS);
    }

    private static CodigoError codigo(ThrowingRunnable accion) {
        try {
            accion.run();
        } catch (ExcepcionNegocio e) {
            return e.codigo();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        throw new AssertionError("No ha fallado");
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
