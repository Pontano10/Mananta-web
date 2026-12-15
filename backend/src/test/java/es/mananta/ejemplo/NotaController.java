package es.mananta.ejemplo;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.comun.seguridad.SoloSesion;

/** CRUD de ejemplo, solo en pruebas: así debe ser un endpoint de negocio respecto a la entidad. */
@RestController
@SoloSesion(motivo = "Solo en pruebas: ejemplo de filtro por entidad sin matriz")
@RequestMapping("/api/pruebas/notas")
class NotaController {

    private final NotaRepository notas;

    NotaController(NotaRepository notas) {
        this.notas = notas;
    }

    @GetMapping
    List<NotaDto> listar() {
        ContextoEntidad.entidadActivaObligatoria();
        return notas.findAll().stream().map(NotaDto::de).toList();
    }

    @GetMapping("/{id}")
    NotaDto leer(@PathVariable UUID id) {
        return NotaDto.de(buscar(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    NotaDto crear(@RequestBody Cuerpo cuerpo) {
        ContextoEntidad.entidadActivaObligatoria();
        return NotaDto.de(notas.save(new Nota(cuerpo.texto())));
    }

    @PutMapping("/{id}")
    @Transactional
    NotaDto reemplazar(@PathVariable UUID id, @RequestBody Cuerpo cuerpo) {
        Nota nota = buscar(id);
        nota.setTexto(cuerpo.texto());
        return NotaDto.de(nota);
    }

    @PatchMapping("/{id}")
    @Transactional
    NotaDto modificar(@PathVariable UUID id, @RequestBody Cuerpo cuerpo) {
        return reemplazar(id, cuerpo);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void borrar(@PathVariable UUID id) {
        notas.delete(buscar(id));
    }

    private Nota buscar(UUID id) {
        return notas.findById(id).orElseThrow(() -> new ExcepcionNegocio(CodigoError.NO_ENCONTRADO));
    }

    record Cuerpo(String texto) {
    }

    record NotaDto(UUID id, String texto) {
        static NotaDto de(Nota nota) {
            return new NotaDto(nota.getId(), nota.getTexto());
        }
    }
}
