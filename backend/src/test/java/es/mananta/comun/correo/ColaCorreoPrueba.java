package es.mananta.comun.correo;

import org.springframework.context.ApplicationContext;

/** Para pruebas de otros paquetes: ejecuta la tarea de envío, que es interna de {@code comun.correo}. */
public final class ColaCorreoPrueba {

    private ColaCorreoPrueba() {
    }

    public static void enviarPendientes(ApplicationContext contexto) {
        contexto.getBean(EnvioCorreos.class).enviarPendientes();
    }
}
