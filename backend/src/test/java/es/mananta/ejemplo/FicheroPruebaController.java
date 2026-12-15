package es.mananta.ejemplo;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.ficheros.DescargaFichero;
import es.mananta.comun.ficheros.FicheroInfo;
import es.mananta.comun.ficheros.PoliticaFicheros;
import es.mananta.comun.ficheros.ServicioFicheros;
import es.mananta.comun.ficheros.TipoFichero;
import es.mananta.comun.seguridad.SoloSesion;

/** Endpoints de ejemplo, solo en pruebas: así usa un módulo el servicio de ficheros (S07). */
@RestController
@SoloSesion(motivo = "Solo en pruebas: ficheros por entidad sin matriz")
@RequestMapping("/api/pruebas/ficheros")
class FicheroPruebaController {

    static final PoliticaFicheros POLITICA = new PoliticaFicheros("pruebas", DataSize.ofKilobytes(64),
            Set.of(TipoFichero.PDF, TipoFichero.PNG, TipoFichero.CSV));
    /** Otro módulo de la misma entidad: sus ficheros no se ven desde estos endpoints. */
    static final PoliticaFicheros OTRO_MODULO = new PoliticaFicheros("otro", DataSize.ofKilobytes(64),
            Set.of(TipoFichero.PDF));

    private final ServicioFicheros ficheros;

    FicheroPruebaController(ServicioFicheros ficheros) {
        this.ficheros = ficheros;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    FicheroInfo subir(@RequestParam("fichero") MultipartFile fichero,
            @RequestParam(name = "modulo", required = false) String modulo) throws IOException {
        PoliticaFicheros politica = "otro".equals(modulo) ? OTRO_MODULO : POLITICA;
        return ficheros.guardar(politica, fichero.getOriginalFilename(), fichero.getInputStream());
    }

    @GetMapping("/{id}")
    FicheroInfo leer(@PathVariable UUID id) {
        return ficheros.buscar(POLITICA, id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    @GetMapping("/{id}/contenido")
    ResponseEntity<InputStreamResource> descargar(@PathVariable UUID id) {
        return DescargaFichero.comoAdjunto(ficheros.abrir(POLITICA, id));
    }

    @GetMapping("/{id}/enlace")
    Map<String, URI> enlace(@PathVariable UUID id, @RequestParam(defaultValue = "PT1M") Duration vida) {
        return Map.of("url", ficheros.urlTemporal(POLITICA, id, vida));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void borrar(@PathVariable UUID id) {
        ficheros.borrar(POLITICA, id);
    }
}
