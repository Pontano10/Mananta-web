package es.mananta.secretaria;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.api.FichaContacto;
import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.ContenidoFichero;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.LimitadorPeticiones;
import es.mananta.documentos.DocumentosService;
import es.mananta.entidad.EntidadService;
import es.mananta.entidad.api.EntidadResumen;
import es.mananta.secretaria.api.ElementoEnlaceVista;
import es.mananta.secretaria.api.EnlaceVista;
import es.mananta.secretaria.api.TipoElementoEnvio;

/**
 * Página pública de un enlace de envío (S26), sin sesión. El token es la credencial: se busca por su hash y la
 * entidad sale de la fila del enlace, nunca de la petición. Un enlace inexistente, mal formado, caducado,
 * revocado, de un hermano dado de baja o de una entidad suspendida responde exactamente igual
 * ({@code 404 enlace_no_disponible}). Límites en PostgreSQL: por IP y por enlace.
 *
 * <p>No es transaccional: la entidad se fija con {@link ContextoEntidad#ejecutarPara} <em>antes</em> de abrir
 * la transacción, para que el filtro común de entidades valga igual que en una petición con sesión.
 */
@Service
public class EnlacesPublicosService {

    static final int PETICIONES_POR_MINUTO_Y_IP = 30;
    static final int DESCARGAS_POR_MINUTO_Y_ENLACE = 20;

    private final EnvioDestinatarioRepository destinatarios;
    private final EnvioRepository envios;
    private final EnvioElementoRepository elementos;
    private final EnvioAccesoRepository accesos;
    private final ActasService actas;
    private final DocumentosService documentos;
    private final ContactosCensoService censo;
    private final EntidadService entidades;
    private final LimitadorPeticiones limitador;
    private final Auditor auditor;
    private final TransactionTemplate transaccion;

    EnlacesPublicosService(EnvioDestinatarioRepository destinatarios, EnvioRepository envios,
            EnvioElementoRepository elementos, EnvioAccesoRepository accesos, ActasService actas,
            DocumentosService documentos, ContactosCensoService censo, EntidadService entidades,
            LimitadorPeticiones limitador, Auditor auditor, PlatformTransactionManager gestor) {
        this.destinatarios = destinatarios;
        this.envios = envios;
        this.elementos = elementos;
        this.accesos = accesos;
        this.actas = actas;
        this.documentos = documentos;
        this.censo = censo;
        this.entidades = entidades;
        this.limitador = limitador;
        this.auditor = auditor;
        this.transaccion = new TransactionTemplate(gestor);
    }

    /** Datos de la página del enlace; registra la consulta. */
    public EnlaceVista consultar(String token, String ip) {
        limitarIp(ip);
        Localizado enlace = localizar(token);
        return ContextoEntidad.ejecutarPara(enlace.entidadId(), () -> transaccion.execute(estado -> {
            Vigente v = vigente(enlace);
            v.destinatario().anotarAcceso(false);
            destinatarios.saveAndFlush(v.destinatario());
            accesos.saveAndFlush(new EnvioAcceso(v.destinatario().getId(), EnvioAcceso.CONSULTA, null));
            auditor.registrar("envio.consultar", "envio", v.envio().getId(), Map.of());
            List<ElementoEnlaceVista> lista = elementos.findByEnvioIdOrderByOrden(v.envio().getId()).stream()
                    .map(e -> new ElementoEnlaceVista(e.getOrden(), e.getTipo(), e.getTitulo(),
                            e.getTipo() == TipoElementoEnvio.ACTA || e.getDocumentoVersionId() != null))
                    .toList();
            var apariencia = entidades.apariencia();
            return new EnlaceVista(v.entidad().nombre(), v.entidad().tipo(),
                    apariencia.map(a -> a.nombreSede()).orElse(null),
                    apariencia.map(a -> a.colorPrimario()).orElse(null), v.ficha().nombre(),
                    v.envio().getAsunto(), v.envio().getMensaje(), v.destinatario().getCaducaEl(), lista);
        }));
    }

    /** Abre un elemento del envío por su orden; registra la descarga. */
    public ContenidoFichero descargar(String token, Integer orden, String ip) {
        limitarIp(ip);
        Localizado enlace = localizar(token);
        if (orden == null) {
            throw noDisponible();
        }
        if (!limitador.permitir("enlace-descarga:" + enlace.destinatarioId(), DESCARGAS_POR_MINUTO_Y_ENLACE)) {
            ContextoEntidad.ejecutarPara(enlace.entidadId(), () -> {
                auditor.registrarDenegado("envio.denegado", "envio", enlace.destinatarioId(),
                        Map.of("motivo", "limite_descargas"));
                return null;
            });
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
        return ContextoEntidad.ejecutarPara(enlace.entidadId(), () -> transaccion.execute(estado -> {
            Vigente v = vigente(enlace);
            EnvioElemento elemento = elementos.findByEnvioIdOrderByOrden(v.envio().getId()).stream()
                    .filter(e -> e.getOrden() == orden).findFirst().orElseThrow(EnlacesPublicosService::noDisponible);
            ContenidoFichero contenido = (elemento.getTipo() == TipoElementoEnvio.ACTA
                    ? actas.pdfParaEnlace(elemento.getActaId())
                    : elemento.getDocumentoVersionId() == null ? java.util.Optional.<ContenidoFichero>empty()
                            : documentos.abrirParaEnlace(elemento.getDocumentoId(), elemento.getDocumentoVersionId()))
                    .orElseThrow(EnlacesPublicosService::noDisponible);
            v.destinatario().anotarAcceso(true);
            destinatarios.saveAndFlush(v.destinatario());
            accesos.saveAndFlush(new EnvioAcceso(v.destinatario().getId(), EnvioAcceso.DESCARGA, elemento.getOrden()));
            auditor.registrar("envio.descargar", "envio", v.envio().getId(), Map.of("elemento", elemento.getOrden()));
            return contenido;
        }));
    }

    // --- Apoyo -----------------------------------------------------------------------------------

    private void limitarIp(String ip) {
        if (!limitador.permitir(limitador.claveIp("enlace", ip), PETICIONES_POR_MINUTO_Y_IP)) {
            throw new ExcepcionNegocio(CodigoError.DEMASIADAS_PETICIONES);
        }
    }

    /** Entidad y fila del enlace con ese token; siempre se calcula el hash y se busca, exista o no. */
    private Localizado localizar(String token) {
        boolean formato = TokenEnlace.bienFormado(token);
        List<Object[]> filas = destinatarios.localizar(TokenEnlace.hash(formato ? token : TokenEnlace.nuevo()));
        if (!formato || filas.isEmpty()) {
            throw noDisponible();
        }
        return new Localizado(UUID.fromString((String) filas.get(0)[0]), UUID.fromString((String) filas.get(0)[1]));
    }

    /** Comprueba, ya dentro de la entidad del enlace, que sigue siendo válido en todos sus sentidos. */
    private Vigente vigente(Localizado enlace) {
        EnvioDestinatario d = destinatarios.findById(enlace.destinatarioId()).orElseThrow(EnlacesPublicosService::noDisponible);
        Envio envio = envios.findById(d.getEnvioId()).orElseThrow(EnlacesPublicosService::noDisponible);
        if (d.revocado() || envio.revocado() || d.getCaducaEl().isBefore(LocalDate.now(ConvocatoriasService.MADRID))) {
            throw noDisponible();
        }
        EntidadResumen entidad = entidades.buscar(enlace.entidadId()).filter(e -> e.estado().permiteEntrar())
                .orElseThrow(EnlacesPublicosService::noDisponible);
        FichaContacto ficha = censo.fichasActivas(List.of(d.getHermanoId())).stream().findFirst()
                .orElseThrow(EnlacesPublicosService::noDisponible);
        return new Vigente(d, envio, entidad, ficha);
    }

    private static ExcepcionNegocio noDisponible() {
        return new ExcepcionNegocio(CodigoError.ENLACE_NO_DISPONIBLE);
    }

    private record Localizado(UUID entidadId, UUID destinatarioId) {
    }

    private record Vigente(EnvioDestinatario destinatario, Envio envio, EntidadResumen entidad, FichaContacto ficha) {
    }
}
