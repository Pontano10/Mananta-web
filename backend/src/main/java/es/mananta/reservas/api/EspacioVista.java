package es.mananta.reservas.api;

import java.util.List;
import java.util.UUID;

/** Un espacio reservable con sus franjas (S36). En la lista, {@code franjas} viene vacía y cuenta {@code numFranjas}. */
public record EspacioVista(UUID id, String nombre, String descripcion, Integer aforo, String normas,
        int antelacionMinDias, int antelacionMaxDias, boolean archivado, int numFranjas, List<FranjaVista> franjas,
        long version) {
}
