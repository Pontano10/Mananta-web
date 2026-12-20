package es.mananta.tesoreria;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.pdf.DocumentoPdf;
import es.mananta.comun.seguridad.LimitadorPeticiones;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadDetalle;
import es.mananta.tesoreria.api.CobroVista;
import es.mananta.tesoreria.api.DetalleRecibo;
import es.mananta.tesoreria.api.EstadoRecibo;
import es.mananta.tesoreria.api.ReciboVista;

/** Recibo en PDF (S29): uno o varios en un solo fichero. Sin DNI ni IBAN. */
@Service
public class ReciboPdfService {

    static final int MAX_RECIBOS = 200;
    static final int DESCARGAS_POR_MINUTO = 30;

    /** PDF y nombre de fichero. */
    public record Pdf(byte[] contenido, String nombre) {
    }

    private final RecibosService recibos;
    private final EntidadService entidades;
    private final ServicioFicheros ficheros;
    private final LimitadorPeticiones limitador;
    private final Auditor auditor;
    private final RecibosPortalService portal;

    ReciboPdfService(RecibosService recibos, EntidadService entidades, ServicioFicheros ficheros,
            LimitadorPeticiones limitador, Auditor auditor, RecibosPortalService portal) {
        this.recibos = recibos;
        this.portal = portal;
        this.entidades = entidades;
        this.ficheros = ficheros;
        this.limitador = limitador;
        this.auditor = auditor;
    }

    @Transactional
    public Pdf uno(UUID id) {
        limitar();
        DetalleRecibo d = recibos.detalle(id);
        EntidadDetalle entidad = entidad();
        byte[] pdf = generar(entidad, logo(entidad), d);
        auditor.registrar("recibo.pdf", "recibo", id, Map.of("recibos", 1));
        return new Pdf(pdf, TextosTesoreria.texto("recibo.nombre", d.recibo().numero().replace('/', '-')));
    }

    /**
     * PDF de un recibo desde el portal (S32): solo uno propio o que pago y no anulado; {@code 404} igual para
     * cualquier otro. Sin notas internas ni cobros anulados. Comparte el límite de descargas con Tesorería.
     */
    @Transactional
    public Pdf delPortal(UUID id) {
        UUID yo = portal.miFicha();
        portal.comprobarVisible(id, yo);
        limitar();
        DetalleRecibo d = recibos.detalle(id);
        List<CobroVista> vigentes = d.cobros().stream().filter(c -> c.anulado() == null)
                .map(c -> new CobroVista(c.id(), c.fecha(), c.importe(), c.medio(), null, c.creado(), null, null))
                .toList();
        EntidadDetalle entidad = entidad();
        byte[] pdf = generar(entidad, logo(entidad), new DetalleRecibo(d.recibo(), vigentes, null));
        auditor.registrar("recibo.pdf_portal", "recibo", id, Map.of("recibos", 1));
        return new Pdf(pdf, TextosTesoreria.texto("recibo.nombre", d.recibo().numero().replace('/', '-')));
    }

    @Transactional
    public Pdf varios(List<UUID> ids) {
        limitar();
        LinkedHashSet<UUID> unicos = new LinkedHashSet<>(ids);
        if (unicos.isEmpty() || unicos.size() > MAX_RECIBOS) {
            throw new ExcepcionNegocio(CodigoError.PETICION_INVALIDA);
        }
        List<ReciboVista> vistas = recibos.porIds(unicos);
        if (vistas.size() != unicos.size()) {
            throw new ExcepcionNegocio(CodigoError.RECIBO_NO_ENCONTRADO);
        }
        EntidadDetalle entidad = entidad();
        byte[] logo = logo(entidad);
        List<byte[]> partes = new ArrayList<>();
        for (ReciboVista v : vistas) {
            partes.add(generar(entidad, logo, recibos.detalle(v.id())));
        }
        auditor.registrar("recibo.pdf", "recibo", null, Map.of("recibos", vistas.size()));
        return new Pdf(unir(partes), TextosTesoreria.texto("recibo.nombre.varios"));
    }

    private void limitar() {
        UUID usuario = ContextoEntidad.usuario().orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_AUTENTICADO));
        if (!limitador.permitir("recibo-pdf:" + usuario, DESCARGAS_POR_MINUTO)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
    }

    private static byte[] generar(EntidadDetalle entidad, byte[] logo, DetalleRecibo d) {
        ReciboVista r = d.recibo();
        String cif = entidad.datos().cif();
        DocumentoPdf.Membrete membrete = new DocumentoPdf.Membrete(entidad.datos().nombre(),
                cif == null || cif.isBlank() ? null : TextosTesoreria.texto("membrete.cif", cif), logo);
        List<DocumentoPdf.Dato> datos = new ArrayList<>();
        datos.add(new DocumentoPdf.Dato(TextosTesoreria.texto("recibo.dato.concepto"), r.concepto()));
        datos.add(new DocumentoPdf.Dato(TextosTesoreria.texto("recibo.dato.hermano"), r.hermanoNombre()));
        datos.add(new DocumentoPdf.Dato(TextosTesoreria.texto("recibo.dato.pagador"), r.pagadorNombre()));
        if ("EXTRAORDINARIA".equals(r.tipo()) || "RESERVA".equals(r.tipo())) {
            datos.add(new DocumentoPdf.Dato(TextosTesoreria.texto("recibo.dato.fechaCargo"),
                    TextosTesoreria.fecha(r.fechaInicio())));
        } else {
            datos.add(new DocumentoPdf.Dato(TextosTesoreria.texto("recibo.dato.periodo"), TextosTesoreria
                    .texto("recibo.periodo", TextosTesoreria.fecha(r.fechaInicio()), TextosTesoreria.fecha(r.fechaFin()))));
        }
        datos.add(new DocumentoPdf.Dato(TextosTesoreria.texto("recibo.dato.importe"), euros(r.importe())));
        datos.add(new DocumentoPdf.Dato(TextosTesoreria.texto("recibo.dato.cobrado"), euros(r.importeCobrado())));
        datos.add(new DocumentoPdf.Dato(TextosTesoreria.texto("recibo.dato.pendiente"), euros(r.pendiente())));
        datos.add(new DocumentoPdf.Dato(TextosTesoreria.texto("recibo.dato.formaPago"),
                TextosTesoreria.texto("recibo.forma." + r.formaPago())));
        datos.add(new DocumentoPdf.Dato(TextosTesoreria.texto("recibo.dato.estado"),
                TextosTesoreria.texto("recibo.estado." + r.estado())));
        List<DocumentoPdf.Bloque> bloques = new ArrayList<>();
        bloques.add(new DocumentoPdf.Datos(datos));
        bloques.add(new DocumentoPdf.Seccion(TextosTesoreria.texto("recibo.seccion.cobros")));
        List<CobroVista> vigentes = d.cobros();
        if (vigentes.isEmpty()) {
            bloques.add(new DocumentoPdf.Texto(TextosTesoreria.texto("recibo.sin.cobros")));
        }
        for (CobroVista c : vigentes) {
            String linea = c.nota() == null
                    ? TextosTesoreria.texto("recibo.cobro", TextosTesoreria.fecha(c.fecha()),
                            euros(c.importe()), TextosTesoreria.texto("recibo.medio." + c.medio()))
                    : TextosTesoreria.texto("recibo.cobro.nota", TextosTesoreria.fecha(c.fecha()), euros(c.importe()),
                            TextosTesoreria.texto("recibo.medio." + c.medio()), c.nota());
            bloques.add(new DocumentoPdf.Texto(c.anulado() == null ? linea
                    : TextosTesoreria.texto("recibo.cobro.anulado", linea)));
        }
        if (r.estado() == EstadoRecibo.ANULADO && d.anulacionMotivo() != null) {
            bloques.add(new DocumentoPdf.Seccion(TextosTesoreria.texto("recibo.seccion.anulacion")));
            bloques.add(new DocumentoPdf.Texto(d.anulacionMotivo()));
        }
        String marca = r.estado() == EstadoRecibo.ANULADO ? TextosTesoreria.texto("recibo.marca.anulado")
                : r.estado() == EstadoRecibo.COBRADO ? TextosTesoreria.texto("recibo.marca.cobrado") : null;
        return DocumentoPdf.generar(new DocumentoPdf.Documento(membrete,
                TextosTesoreria.texto("recibo.titulo", r.numero()), marca, bloques,
                TextosTesoreria.texto("recibo.pie", entidad.datos().nombre()), TextosTesoreria.texto("recibo.pagina")));
    }

    private static String euros(java.math.BigDecimal importe) {
        return TextosTesoreria.texto("recibo.importe", TextosTesoreria.importe(importe));
    }

    private static byte[] unir(List<byte[]> partes) {
        if (partes.size() == 1) {
            return partes.get(0);
        }
        try (ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            PDFMergerUtility fusion = new PDFMergerUtility();
            for (byte[] parte : partes) {
                fusion.addSource(new RandomAccessReadBuffer(parte));
            }
            fusion.setDestinationStream(salida);
            fusion.mergeDocuments(IOUtils.createMemoryOnlyStreamCache());
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    EntidadDetalle entidad() {
        return entidades.detalle(ContextoEntidad.entidadActivaObligatoria())
                .orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    byte[] logo(EntidadDetalle entidad) {
        if (entidad.logoFicheroId() == null) {
            return null;
        }
        return ficheros.paraAdjuntar(entidad.logoFicheroId()).map(f -> {
            try (InputStream entrada = f.abrir().get()) {
                return entrada.readAllBytes();
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }).orElse(null);
    }
}
