package es.mananta.suscripcion.api;

import java.util.List;
import java.util.UUID;

/** Un plan con sus tramos, cuántas entidades lo tienen y si es el de por defecto (S38). */
public record PlanVista(UUID id, String nombre, String descripcion, List<TramoPlan> tramos, int entidades,
        boolean porDefecto) {
}
