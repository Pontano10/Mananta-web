package es.mananta.censo.api;

/** Avisos de la ficha sobre cómo se cobrarán las cuotas (S17). No impiden guardar. */
public enum AvisoCobro {
    /** Paga sus cuotas, tiene cuenta y no tiene mandato vigente: no se le podrá domiciliar. */
    CUENTA_SIN_MANDATO,
    /** La cuenta cambió después de registrar el mandato: se comunicará al banco en el próximo cobro. */
    CUENTA_CAMBIADA,
    /** El mandato lleva más de 36 meses sin adeudos y caducará (hay que firmar uno nuevo). */
    MANDATO_SIN_USO,
    /** Su pagador no tiene cuenta o mandato vigente: sus cuotas no se podrán domiciliar. */
    PAGADOR_SIN_MANDATO
}
