import { HttpErrorResponse } from '@angular/common/http';

/** Campo no válido devuelto por el backend en un error de validación. */
export interface CampoInvalido {
  campo: string;
  mensaje: string;
}

/**
 * Error de la API ya interpretado. `clave` es la clave de traducción del mensaje para la persona;
 * `codigo` es el código estable del backend (propiedad `error` del ProblemDetail, RFC 9457).
 */
export interface ErrorApi {
  estado: number;
  codigo: string;
  clave: string;
  detalle?: string;
  campos: CampoInvalido[];
  /** Cuerpo completo del error, para las respuestas que traen algo más (p. ej. el informe de S18). */
  cuerpo?: Record<string, unknown>;
}

/** Códigos que el backend devuelve hoy (`CodigoError`); el resto cae en un mensaje genérico. */
const CODIGOS_CONOCIDOS = new Set([
  'no_autenticado',
  'sin_permiso',
  'entidad_suspendida',
  'entidad_solo_lectura',
  'sin_entidad_activa',
  'no_encontrado',
  'metodo_no_permitido',
  'peticion_invalida',
  'validacion',
  'conflicto',
  'invitacion_duplicada',
  'ya_tiene_acceso',
  'ultimo_administrador',
  'accion_sobre_si_mismo',
  'solo_administrador',
  'nombre_repetido',
  'en_uso',
  'numero_duplicado',
  'dni_duplicado',
  'ficha_ya_vinculada',
  'ya_de_baja',
  'datos_suprimidos',
  'supresion_impedida',
  'remesa_purgada',
  'ya_activo',
  'reingreso_no_permitido',
  'renumeracion_desactualizada',
  'referencia_duplicada',
  'mandato_vigente_existe',
  'demasiadas_peticiones',
  'servicio_no_disponible',
  'fichero_demasiado_grande',
  'tipo_fichero_no_permitido',
  'fichero_no_valido',
  'fichero_vacio',
  'demasiadas_filas',
  'fichero_distinto',
  'importacion_en_curso',
  'importacion_con_errores',
  'listado_vacio',
  'sin_ficha',
  'solicitud_pendiente',
  'solicitud_resuelta',
  'anuncio_publicado',
  'estado_no_valido',
  'caducado',
  'max_adjuntos',
  'carpeta_no_vacia',
  'max_versiones',
  'version_vigente',
  'gestionado_por_convocatoria',
  'acta_aprobada',
  'ya_tiene_acta',
  'con_acta',
  'acta_no_aprobada',
  'url_publica_no_configurada',
  'revocado',
  'enlace_no_disponible',
  'periodo_no_valido',
  'importes_incompletos',
  'categoria_no_encontrada',
  'sin_importes_anteriores',
  'recibos_con_movimientos',
  'cuota_emitida',
  'ingreso_ya_cobrado',
  'seleccion_vacia',
  'convocatoria_no_encontrada',
  'asistencia_abierta',
  'hermano_no_encontrado',
  'recibo_no_cobrable',
  'recibo_con_cobros',
  'recibo_ya_anulado',
  'cobro_ya_anulado',
  'hermano_no_de_baja',
  'importe_excede_pendiente',
  'fecha_no_valida',
  'pagadores_distintos',
  'recibo_no_encontrado',
  'recibo_en_remesa',
  'fecha_cobro_invalida',
  'datos_acreedor_incompletos',
  'sin_recibos_remesables',
  'recibos_cambiados',
  'sin_cuotas_cobrables',
  'cuotas_cambiadas',
  'cuota_no_modificable',
  'impago_no_abierto',
  'entidad_ya_suspendida',
  'remesa_demasiado_grande',
  'remesa_no_generada',
  'antes_de_fecha_cobro',
  'remesa_manual',
  'formato_no_admitido',
  'fichero_ya_importado',
  'devoluciones_cambiadas',
  'remesa_no_cargada',
  'adeudo_ya_devuelto',
  'recibo_no_devuelto',
  'confirmacion_requerida',
  'cobro_domiciliado',
  'remesa_descargada',
  'sin_devoluciones',
  'remesa_con_devoluciones',
  'ejercicio_cerrado',
  'ejercicio_no_terminado',
  'ejercicio_anterior_abierto',
  'ejercicio_descuadrado',
  'confirmacion_incorrecta',
  'movimiento_automatico',
  'cuenta_en_uso',
  'categoria_sistema',
  'cuenta_no_valida',
  'categoria_no_valida',
  'nif_repetido',
  'ya_es_donante',
  'sin_dni',
  'donativo_anulado',
  'donativo_duplicado',
  'anio_declarado',
  'configuracion_incompleta',
  'modelo182_con_errores',
  'proveedor_no_valido',
  'factura_repetida',
  'factura_no_pendiente',
  'factura_no_pagada',
  'factura_anulada',
  'datos_fiscales_incompletos',
  'factura_sin_respuesta',
  'factura_con_rectificativas',
  'factura_no_rechazada',
  'factura_no_rectificable',
  'ejercicio_no_encontrado',
  'demasiados_ejercicios',
  'limite_alcanzado',
  'ocupado',
  'reserva_no_aprobable',
  'gestionado_por_reserva',
  'error_interno',
]);

function esObjeto(valor: unknown): valor is Record<string, unknown> {
  return typeof valor === 'object' && valor !== null;
}

function camposDe(valor: unknown): CampoInvalido[] {
  if (!Array.isArray(valor)) return [];
  return valor
    .filter(esObjeto)
    .filter((c) => typeof c['campo'] === 'string' && typeof c['mensaje'] === 'string')
    .map((c) => ({ campo: c['campo'] as string, mensaje: c['mensaje'] as string }));
}

/** Convierte cualquier error HTTP en un {@link ErrorApi} con un mensaje traducible. */
export function aErrorApi(respuesta: HttpErrorResponse): ErrorApi {
  if (respuesta.status === 0) {
    return { estado: 0, codigo: 'sin_conexion', clave: 'errores.sin_conexion', campos: [] };
  }
  const cuerpo: unknown = respuesta.error;
  const codigo =
    esObjeto(cuerpo) && typeof cuerpo['error'] === 'string' ? cuerpo['error'] : 'desconocido';
  const detalle =
    esObjeto(cuerpo) && typeof cuerpo['detail'] === 'string' ? cuerpo['detail'] : undefined;
  return {
    estado: respuesta.status,
    codigo,
    clave: CODIGOS_CONOCIDOS.has(codigo) ? `errores.${codigo}` : 'errores.desconocido',
    detalle,
    campos: esObjeto(cuerpo) ? camposDe(cuerpo['campos']) : [],
    ...(esObjeto(cuerpo) ? { cuerpo } : {}),
  };
}

export function esErrorApi(valor: unknown): valor is ErrorApi {
  return (
    esObjeto(valor) && typeof valor['clave'] === 'string' && typeof valor['estado'] === 'number'
  );
}
