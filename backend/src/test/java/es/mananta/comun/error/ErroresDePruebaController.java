package es.mananta.comun.error;

import java.util.UUID;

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
import es.mananta.comun.seguridad.SoloSesion;

/** Controlador solo de pruebas que provoca cada tipo de error. No existe en el código de producción. */
@RestController
@SoloSesion(motivo = "Solo en pruebas: formato de los errores")
@Validated
@RequestMapping("/api/prueba/errores")
class ErroresDePruebaController {

    static final UUID ENTIDAD_AJENA = UUID.fromString("00000000-0000-7000-8000-00000000abcd");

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

    /** Lo que lanza el listener de multientidad al tocar un dato de otra entidad. */
    @GetMapping("/acceso-cruzado")
    void accesoCruzado() {
        throw new AccesoCruzadoException("actualizar", "Nota", ENTIDAD_AJENA);
    }

    /** Igual, pero envuelto como llega al confirmar la transacción. */
    @GetMapping("/acceso-cruzado-envuelto")
    void accesoCruzadoEnvuelto() {
        throw new IllegalStateException("al confirmar", new AccesoCruzadoException("borrar", "Nota", ENTIDAD_AJENA));
    }

    @GetMapping("/inesperado")
    void inesperado() {
        throw new IllegalStateException("detalle interno que no debe salir");
    }
}
