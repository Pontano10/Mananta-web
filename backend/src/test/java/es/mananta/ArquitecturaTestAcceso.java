package es.mananta;

import com.tngtech.archunit.lang.ArchRule;

/** Da acceso a las reglas de {@link ArquitecturaTest} desde las pruebas de las propias reglas. */
public final class ArquitecturaTestAcceso {

    private ArquitecturaTestAcceso() {
    }

    public static ArchRule endpointsDeclaranPermiso() {
        return ArquitecturaTest.ENDPOINTS_DECLARAN_PERMISO;
    }
}
