package es.mananta.tablon;

import java.util.List;
import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import es.mananta.acceso.PerfilService;
import es.mananta.acceso.api.PerfilResumen;
import es.mananta.censo.ContactosCensoService;
import es.mananta.censo.api.HermanoReferencia;
import es.mananta.comun.ficheros.DescargaFichero;
import es.mananta.comun.seguridad.Modulo;
import es.mananta.comun.seguridad.NivelPermiso;
import es.mananta.comun.seguridad.RequierePermiso;
import es.mananta.tablon.api.AlcanceAnuncio;
import es.mananta.tablon.api.AnuncioDetalle;
import es.mananta.tablon.api.DatosAnuncio;
import es.mananta.tablon.api.DatosPublicacion;
import es.mananta.tablon.api.FiltroAnuncios;
import es.mananta.tablon.api.PaginaAnuncios;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/** Gestión del tablón de anuncios (S21). Leer exige {@code TABLON:VER}; redactar y publicar, {@code EDITAR}. */
@RestController
@RequestMapping("/api/tablon")
@Tag(name = "Tablón", description = "Anuncios: redactar, publicar con aviso opcional, retirar y adjuntos")
class AnunciosController {

    private final AnunciosService anuncios;
    private final PerfilService perfiles;
    private final ContactosCensoService censo;

    AnunciosController(AnunciosService anuncios, PerfilService perfiles, ContactosCensoService censo) {
        this.anuncios = anuncios;
        this.perfiles = perfiles;
        this.censo = censo;
    }

    @GetMapping("/anuncios")
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver los anuncios", description = "De 50 en 50, filtrados por estado (todos si no se indica).")
    public PaginaAnuncios listar(@RequestParam(required = false) FiltroAnuncios estado,
            @RequestParam(defaultValue = "0") int pagina) {
        return anuncios.listar(estado, pagina);
    }

    @GetMapping("/anuncios/{id}")
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.VER)
    @Operation(summary = "Ver un anuncio", description = "Con destinatarios y adjuntos. 404 si no es de la entidad.")
    public AnuncioDetalle ver(@PathVariable UUID id) {
        return anuncios.detalle(id);
    }

    @PostMapping("/anuncios")
    @ResponseStatus(HttpStatus.CREATED)
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Redactar un anuncio", description = "Queda como borrador. El texto se sanea. 422 si algo no es válido.")
    public AnuncioDetalle crear(@Valid @RequestBody DatosAnuncio datos) {
        return anuncios.crear(datos);
    }

    @PutMapping("/anuncios/{id}")
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Cambiar un anuncio", description = "En cualquier estado. Corregir uno publicado no reenvía el aviso.")
    public AnuncioDetalle cambiar(@PathVariable UUID id, @Valid @RequestBody DatosAnuncio datos) {
        return anuncios.actualizar(id, datos);
    }

    @DeleteMapping("/anuncios/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Borrar un borrador", description = "409 anuncio_publicado si ya se publicó (hay que retirarlo).")
    public void borrar(@PathVariable UUID id) {
        anuncios.borrar(id);
    }

    @GetMapping("/anuncios/{id}/alcance")
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "A cuántos llega", description = "Personas que lo verán y correos que saldrían con el aviso.")
    public AlcanceAnuncio alcance(@PathVariable UUID id) {
        return anuncios.alcance(id);
    }

    @PostMapping("/anuncios/{id}/publicar")
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Publicar", description = "Con avisar, encola el aviso por correo (una sola vez por anuncio). "
            + "409 estado_no_valido si ya está publicado; 422 caducado.")
    public AnuncioDetalle publicar(@PathVariable UUID id, @RequestBody(required = false) DatosPublicacion datos) {
        return anuncios.publicar(id, datos != null && datos.conAviso());
    }

    @PostMapping("/anuncios/{id}/retirar")
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Retirar", description = "Deja de verse en el portal. 409 estado_no_valido si no está publicado.")
    public AnuncioDetalle retirar(@PathVariable UUID id) {
        return anuncios.retirar(id);
    }

    @PostMapping(path = "/anuncios/{id}/adjuntos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Adjuntar un fichero", description = "PDF, imagen, Word o Excel de hasta 10 MB; como mucho 5. "
            + "409 max_adjuntos; 413; 422 tipo_fichero_no_permitido.")
    public AnuncioDetalle adjuntar(@PathVariable UUID id, @RequestPart("fichero") MultipartFile fichero) {
        return anuncios.subirAdjunto(id, fichero);
    }

    @DeleteMapping("/anuncios/{id}/adjuntos/{ficheroId}")
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Quitar un adjunto")
    public AnuncioDetalle quitarAdjunto(@PathVariable UUID id, @PathVariable UUID ficheroId) {
        return anuncios.quitarAdjunto(id, ficheroId);
    }

    @GetMapping("/anuncios/{id}/adjuntos/{ficheroId}")
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.VER)
    @Operation(summary = "Descargar un adjunto", description = "404 si el fichero no es de ese anuncio.")
    public ResponseEntity<InputStreamResource> descargar(@PathVariable UUID id, @PathVariable UUID ficheroId) {
        return DescargaFichero.comoAdjunto(anuncios.adjunto(id, ficheroId));
    }

    @GetMapping("/destinatarios/perfiles")
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Perfiles y cargos que se pueden elegir como destinatarios")
    public List<PerfilResumen> perfiles() {
        return perfiles.perfiles();
    }

    @GetMapping("/destinatarios/hermanos")
    @RequierePermiso(modulo = Modulo.TABLON, nivel = NivelPermiso.EDITAR)
    @Operation(summary = "Buscar hermanos activos para la selección",
            description = "Por número o parte del nombre; como mucho 20, solo número y nombre.")
    public List<HermanoReferencia> buscarHermanos(@RequestParam(defaultValue = "") @Size(max = 100) String buscar) {
        return censo.buscarActivos(buscar);
    }
}
