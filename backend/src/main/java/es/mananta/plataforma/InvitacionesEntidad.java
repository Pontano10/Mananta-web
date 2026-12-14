package es.mananta.plataforma;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;

import es.mananta.acceso.InvitacionService;
import es.mananta.acceso.api.InvitacionResumen;
import es.mananta.acceso.api.NuevaInvitacion;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ExcepcionNegocio;
import es.mananta.comun.multientidad.ContextoEntidad;
import es.mananta.entidad.EntidadService;

/**
 * Invitaciones de una entidad gestionadas por el SuperAdmin (S09). Todo se hace dentro de esa entidad
 * con {@link ContextoEntidad#ejecutarPara}: una invitación de otra entidad responde {@code 404}, igual
 * que una inexistente.
 */
@Component
class InvitacionesEntidad {

    /** Perfil con el que entra el Administrador invitado por el SuperAdmin. */
    static final String PERFIL_ADMINISTRADOR = "ADMINISTRADOR";

    private final EntidadService entidades;
    private final InvitacionService invitaciones;

    InvitacionesEntidad(EntidadService entidades, InvitacionService invitaciones) {
        this.entidades = entidades;
        this.invitaciones = invitaciones;
    }

    List<InvitacionResumen> listar(UUID entidad) {
        return en(entidad, invitaciones::invitaciones);
    }

    InvitacionResumen invitarAdministrador(UUID entidad, InvitacionAdministrador datos) {
        NuevaInvitacion nueva = new NuevaInvitacion(datos.email(), datos.nombre(), List.of(PERFIL_ADMINISTRADOR));
        return en(entidad, () -> actual(invitaciones.invitar(nueva)));
    }

    InvitacionResumen reenviar(UUID entidad, UUID id) {
        return en(entidad, () -> actual(invitaciones.reenviar(id)));
    }

    InvitacionResumen anular(UUID entidad, UUID id) {
        return en(entidad, () -> actual(invitaciones.anular(id)));
    }

    /**
     * La invitación tal como queda tras el envío inmediato a auth-server, que ocurre al confirmar la
     * transacción de la operación (antes de volver aquí): así la respuesta dice si ya salió.
     */
    private InvitacionResumen actual(InvitacionResumen tras) {
        return invitaciones.invitacion(tras.id());
    }

    private <T> T en(UUID entidad, Supplier<T> accion) {
        if (entidades.buscar(entidad).isEmpty()) {
            throw new ExcepcionNegocio(CodigoError.NO_ENCONTRADO);
        }
        return ContextoEntidad.ejecutarPara(entidad, accion);
    }
}
