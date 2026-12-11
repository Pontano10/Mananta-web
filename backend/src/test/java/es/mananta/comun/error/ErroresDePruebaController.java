package es.mananta.comun.error;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import es.mananta.comun.multientidad.AccesoCruzadoException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/** Controlador solo de pruebas que provoca cada tipo de error. No existe en el código de producción. */
@RestController
@Validated
@RequestMapping("/api/prueba/errores")
class ErroresDePruebaController {

    record Peticion(@NotBlank String nombre) {
    }

    @PostMapping("/validacion")
    void validacion(@Valid @RequestBody Peticion peticion) {
    }

    @GetMapping("/numero/{numero}")
    int numero(@PathVariable int numero) {
        return numero;
    }

    @GetMapping("/positivo")
    int positivo(@RequestParam @Positive int valor) {
        return valor;
    }

    @GetMapping("/negocio")
    void negocio() {
        throw new ExcepcionNegocio(CodigoError.CONFLICTO, "El recibo ya está cobrado.");
    }

    @GetMapping("/no-encontrado")
    void noEncontrado() {
        throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
    }

    @GetMapping("/prohibido")
    void prohibido() {
        throw new AccessDeniedException("prueba");
    }

    /** Como lo lanza el núcleo multientidad al cargar un dato de otra entidad (a veces un proxy). */
    @GetMapping("/acceso-cruzado")
    void accesoCruzado() {
        throw new AccesoCruzadoException("leer", "Nota$HibernateProxy$abc");
    }

    @GetMapping("/inesperado")
    void inesperado() {
        throw new IllegalStateException("detalle interno que no debe salir");
    }
}
