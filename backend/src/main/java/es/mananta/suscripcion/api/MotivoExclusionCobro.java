package es.mananta.suscripcion.api;

/** Por qué una entidad no entra en la remesa de Mananta (S39). */
public enum MotivoExclusionCobro {
    EN_PRUEBA, SUSPENDIDA, ANTES_DEL_PRIMER_MES, SIN_PLAN, CUOTA_CERO, SIN_MANDATO, MANDATO_CADUCADO,
    CUOTAS_DEVUELTAS, YA_INCLUIDA
}
