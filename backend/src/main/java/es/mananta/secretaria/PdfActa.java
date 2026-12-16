package es.mananta.secretaria;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import es.mananta.comun.pdf.DocumentoPdf;
import es.mananta.secretaria.api.DatosReunion;

/** Compone el PDF de un acta (S25) a partir de sus datos; el formato lo pone {@link DocumentoPdf}. */
final class PdfActa {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    /** Lo que sale en el PDF. {@code numero} y {@code fechaAprobacion} son nulos en un borrador. */
    record Contenido(String titulo, String cuerpo, DatosReunion reunion, Integer numero, int anio,
            LocalDate fechaAprobacion, String aprobadaEn, List<Diligencia> diligencias, byte[] logo) {
    }

    record Diligencia(Instant creado, String texto) {
    }

    private PdfActa() {
    }

    static byte[] generar(Contenido c) {
        DatosReunion r = c.reunion();
        boolean aprobada = c.numero() != null;
        String titulo = aprobada
                ? TextosActas.texto("titulo.aprobada", String.valueOf(c.numero()), String.valueOf(c.anio()))
                : TextosActas.texto("titulo.borrador");
        String detalle = r.cif() == null || r.cif().isBlank() ? null : TextosActas.texto("membrete.cif", r.cif());
        List<DocumentoPdf.Bloque> bloques = new ArrayList<>();
        bloques.add(new DocumentoPdf.Texto(c.titulo()));
        List<DocumentoPdf.Dato> datos = new ArrayList<>();
        datos.add(new DocumentoPdf.Dato(TextosActas.texto("dato.tipo"), r.tipoActo()));
        datos.add(new DocumentoPdf.Dato(TextosActas.texto("dato.convocatoria"), r.convocatoria()));
        datos.add(new DocumentoPdf.Dato(TextosActas.texto("dato.fecha"), TextosActas.fechaLarga(r.fecha())));
        String horas = r.horaSegunda() == null ? HORA.format(r.horaPrimera())
                : TextosActas.texto("dato.horas", HORA.format(r.horaPrimera()), HORA.format(r.horaSegunda()));
        datos.add(new DocumentoPdf.Dato(TextosActas.texto("dato.hora"), horas));
        datos.add(new DocumentoPdf.Dato(TextosActas.texto("dato.lugar"), r.lugar()));
        if (r.quorum() != null) {
            datos.add(new DocumentoPdf.Dato(TextosActas.texto("dato.quorum"), TextosActas.texto("quorum." + r.quorum())));
        }
        datos.add(new DocumentoPdf.Dato(TextosActas.texto("dato.asistencia"), TextosActas.texto("asistencia",
                String.valueOf(r.presentes()), String.valueOf(r.convocados()), String.valueOf(r.excusados()))));
        bloques.add(new DocumentoPdf.Datos(datos));
        bloques.add(new DocumentoPdf.Seccion(TextosActas.texto("seccion.orden")));
        bloques.add(new DocumentoPdf.Numerada(r.puntos()));
        bloques.add(new DocumentoPdf.Seccion(TextosActas.texto("seccion.desarrollo")));
        bloques.add(new DocumentoPdf.Html(c.cuerpo()));
        if (!r.asistentes().isEmpty()) {
            bloques.add(new DocumentoPdf.Seccion(TextosActas.texto("seccion.asistentes")));
            bloques.add(new DocumentoPdf.Texto(String.join(", ", r.asistentes()) + "."));
        }
        if (!r.excusadosNombres().isEmpty()) {
            bloques.add(new DocumentoPdf.Seccion(TextosActas.texto("seccion.excusados")));
            bloques.add(new DocumentoPdf.Texto(String.join(", ", r.excusadosNombres()) + "."));
        }
        bloques.add(new DocumentoPdf.Firmas(List.of(TextosActas.texto("firma.secretaria"),
                TextosActas.texto("firma.presidencia." + r.tipoEntidad()))));
        if (!c.diligencias().isEmpty()) {
            bloques.add(new DocumentoPdf.Seccion(TextosActas.texto("seccion.diligencias")));
            for (Diligencia d : c.diligencias()) {
                bloques.add(new DocumentoPdf.Texto(TextosActas.texto("diligencia",
                        TextosActas.fechaLarga(d.creado().atZone(ConvocatoriasService.MADRID).toLocalDate()), d.texto())));
            }
        }
        String pie;
        if (!aprobada) {
            pie = TextosActas.texto("pie.borrador");
        } else if (c.aprobadaEn() == null || c.aprobadaEn().isBlank()) {
            pie = TextosActas.texto("pie.aprobada", TextosActas.fechaCorta(c.fechaAprobacion()));
        } else {
            pie = TextosActas.texto("pie.aprobadaEn", TextosActas.fechaCorta(c.fechaAprobacion()), c.aprobadaEn());
        }
        return DocumentoPdf.generar(new DocumentoPdf.Documento(new DocumentoPdf.Membrete(r.entidad(), detalle, c.logo()),
                titulo, aprobada ? null : TextosActas.texto("marca.borrador"), bloques, pie, TextosActas.texto("pagina")));
    }
}
