package es.mananta.censo.api;

/** Datos de la ficha que un hermano puede pedir cambiar desde el portal (S20). El IBAN no: exige mandato. */
public enum CampoSolicitud {
    EMAIL("email"),
    TELEFONO("telefono"),
    DIRECCION("direccion"),
    CODIGO_POSTAL("codigoPostal"),
    LOCALIDAD("localidad"),
    PROVINCIA("provincia");

    private final String nombre;

    CampoSolicitud(String nombre) {
        this.nombre = nombre;
    }

    /** Nombre del campo en la API y en la auditoría (igual que en la ficha). */
    public String nombre() {
        return nombre;
    }

    public static CampoSolicitud deNombre(String nombre) {
        for (CampoSolicitud campo : values()) {
            if (campo.nombre.equals(nombre)) {
                return campo;
            }
        }
        throw new IllegalArgumentException("Campo desconocido: " + nombre);
    }
}
