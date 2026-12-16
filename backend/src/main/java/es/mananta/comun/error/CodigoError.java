package es.mananta.comun.error;

import org.springframework.http.HttpStatus;

/**
 * Códigos de error estables de la API. El frontend y los clientes deciden por {@link #codigo()},
 * nunca por el texto del mensaje. Un código publicado no cambia de significado.
 */
public enum CodigoError {

    NO_AUTENTICADO("no_autenticado", HttpStatus.UNAUTHORIZED, "Hay que iniciar sesión."),
    SIN_PERMISO("sin_permiso", HttpStatus.FORBIDDEN, "No tienes permiso para esta acción."),
    CSRF_INVALIDO("csrf_invalido", HttpStatus.FORBIDDEN,
            "La comprobación de seguridad ha fallado. Recarga la página e inténtalo de nuevo."),
    ENTIDAD_SUSPENDIDA("entidad_suspendida", HttpStatus.FORBIDDEN,
            "Esta entidad está suspendida. Habla con Mananta o elige otra entidad."),
    ENTIDAD_SOLO_LECTURA("entidad_solo_lectura", HttpStatus.CONFLICT,
            "Esta entidad está en modo de solo lectura: se pueden consultar los datos, pero no cambiarlos."),
    SIN_ENTIDAD_ACTIVA("sin_entidad_activa", HttpStatus.CONFLICT, "Elige primero con qué entidad quieres trabajar."),
    NO_ENCONTRADO("no_encontrado", HttpStatus.NOT_FOUND, "El recurso no existe."),
    METODO_NO_PERMITIDO("metodo_no_permitido", HttpStatus.METHOD_NOT_ALLOWED, "Método no permitido."),
    PETICION_INVALIDA("peticion_invalida", HttpStatus.BAD_REQUEST, "La petición no es válida."),
    VALIDACION("validacion", HttpStatus.UNPROCESSABLE_CONTENT, "Hay datos que no son válidos."),
    CONFLICTO("conflicto", HttpStatus.CONFLICT, "La operación entra en conflicto con el estado actual."),
    FICHERO_DEMASIADO_GRANDE("fichero_demasiado_grande", HttpStatus.CONTENT_TOO_LARGE,
            "El fichero es demasiado grande."),
    INVITACION_DUPLICADA("invitacion_duplicada", HttpStatus.CONFLICT,
            "Ya hay una invitación pendiente para ese correo. Puedes reenviarla desde la lista."),
    YA_TIENE_ACCESO("ya_tiene_acceso", HttpStatus.CONFLICT,
            "Esa persona ya tiene acceso a la entidad. Cambia sus perfiles desde la lista de usuarios."),
    ULTIMO_ADMINISTRADOR("ultimo_administrador", HttpStatus.CONFLICT,
            "La entidad tiene que conservar al menos un Administrador."),
    ACCION_SOBRE_SI_MISMO("accion_sobre_si_mismo", HttpStatus.CONFLICT,
            "No puedes bloquearte, retirarte el acceso ni quitarte el perfil de Administrador a ti mismo."),
    SOLO_ADMINISTRADOR("solo_administrador", HttpStatus.FORBIDDEN,
            "Solo un Administrador puede dar o quitar el perfil de Administrador o cambiar el acceso de otro."),
    NOMBRE_REPETIDO("nombre_repetido", HttpStatus.CONFLICT, "Ya hay otro con ese nombre."),
    EN_USO("en_uso", HttpStatus.CONFLICT, "Está en uso y no se puede borrar."),
    NUMERO_DUPLICADO("numero_duplicado", HttpStatus.CONFLICT,
            "Ya hay otro hermano con ese número. Elige otro (el siguiente libre se propone solo)."),
    DNI_DUPLICADO("dni_duplicado", HttpStatus.CONFLICT, "Ya hay otro hermano con ese DNI en la entidad."),
    FICHA_YA_VINCULADA("ficha_ya_vinculada", HttpStatus.CONFLICT,
            "Esta ficha ya está vinculada a un acceso, o esa persona ya tiene otra ficha."),
    YA_DE_BAJA("ya_de_baja", HttpStatus.CONFLICT, "Este hermano ya está de baja."),
    YA_ACTIVO("ya_activo", HttpStatus.CONFLICT, "Este hermano ya está de alta."),
    REINGRESO_NO_PERMITIDO("reingreso_no_permitido", HttpStatus.CONFLICT,
            "No se puede reingresar a un hermano dado de baja por fallecimiento."),
    RENUMERACION_DESACTUALIZADA("renumeracion_desactualizada", HttpStatus.CONFLICT,
            "El censo ha cambiado desde la vista previa. Revisa la nueva propuesta antes de confirmar."),
    REFERENCIA_DUPLICADA("referencia_duplicada", HttpStatus.CONFLICT,
            "Ya hay otro mandato con esa referencia en la entidad. Usa la que se propone o elige otra."),
    MANDATO_VIGENTE_EXISTE("mandato_vigente_existe", HttpStatus.CONFLICT,
            "Este hermano ya tiene un mandato vigente. Cancélalo antes de registrar uno nuevo."),
    DEMASIADAS_PETICIONES("demasiadas_peticiones", HttpStatus.TOO_MANY_REQUESTS,
            "Has hecho demasiadas peticiones seguidas. Espera un rato e inténtalo de nuevo."),
    SERVICIO_NO_DISPONIBLE("servicio_no_disponible", HttpStatus.SERVICE_UNAVAILABLE,
            "Un servicio necesario no responde ahora mismo. Inténtalo de nuevo más tarde."),
    TIPO_FICHERO_NO_PERMITIDO("tipo_fichero_no_permitido", HttpStatus.UNPROCESSABLE_CONTENT,
            "Este tipo de fichero no se admite aquí."),
    FICHERO_NO_VALIDO("fichero_no_valido", HttpStatus.BAD_REQUEST,
            "El fichero no se puede leer. Usa la plantilla en Excel (.xlsx) o guárdala como CSV."),
    FICHERO_VACIO("fichero_vacio", HttpStatus.UNPROCESSABLE_CONTENT, "El fichero no tiene ninguna fila de datos."),
    DEMASIADAS_FILAS("demasiadas_filas", HttpStatus.UNPROCESSABLE_CONTENT,
            "El fichero tiene demasiadas filas. Divídelo en varios más pequeños."),
    FICHERO_DISTINTO("fichero_distinto", HttpStatus.CONFLICT,
            "El fichero no es el mismo que se validó. Vuelve a validarlo antes de importar."),
    IMPORTACION_EN_CURSO("importacion_en_curso", HttpStatus.CONFLICT,
            "Ya hay otra importación en marcha en esta entidad. Espera a que termine e inténtalo de nuevo."),
    IMPORTACION_CON_ERRORES("importacion_con_errores", HttpStatus.UNPROCESSABLE_CONTENT,
            "El fichero tiene errores: no se ha importado nada. Corrígelos y vuelve a intentarlo."),
    LISTADO_VACIO("listado_vacio", HttpStatus.UNPROCESSABLE_CONTENT,
            "Ningún hermano cumple los filtros: no hay nada que sacar. Cambia los filtros e inténtalo de nuevo."),
    SIN_FICHA("sin_ficha", HttpStatus.NOT_FOUND,
            "Tu acceso no está unido a tu ficha de hermano. Pide a Secretaría que lo vincule."),
    SOLICITUD_PENDIENTE("solicitud_pendiente", HttpStatus.CONFLICT,
            "Ya tienes una solicitud de cambio pendiente. Espera a que Secretaría la resuelva o anúlala."),
    SOLICITUD_RESUELTA("solicitud_resuelta", HttpStatus.CONFLICT,
            "Esta solicitud ya está resuelta o anulada."),
    ANUNCIO_PUBLICADO("anuncio_publicado", HttpStatus.CONFLICT,
            "Este anuncio ya se ha publicado: no se puede borrar, solo retirar."),
    ESTADO_NO_VALIDO("estado_no_valido", HttpStatus.CONFLICT,
            "Ya no está en un estado que permita esta acción. Recarga la página para ver cómo está."),
    ANUNCIO_CADUCADO("caducado", HttpStatus.UNPROCESSABLE_CONTENT,
            "La fecha de caducidad ya ha pasado. Cámbiala o quítala antes de publicar."),
    MAX_ADJUNTOS("max_adjuntos", HttpStatus.CONFLICT, "El anuncio ya tiene el máximo de adjuntos (5)."),
    CARPETA_NO_VACIA("carpeta_no_vacia", HttpStatus.CONFLICT,
            "La carpeta tiene documentos o subcarpetas. Muévelos o bórralos antes."),
    MAX_VERSIONES("max_versiones", HttpStatus.CONFLICT,
            "El documento ya tiene el máximo de versiones (20). Borra alguna antigua antes de subir otra."),
    VERSION_VIGENTE("version_vigente", HttpStatus.CONFLICT,
            "No se puede borrar la versión vigente ni la única del documento."),
    GESTIONADO_POR_CONVOCATORIA("gestionado_por_convocatoria", HttpStatus.CONFLICT,
            "Este evento es de una convocatoria: cámbialo o cancélalo desde Secretaría."),
    ACTA_APROBADA("acta_aprobada", HttpStatus.CONFLICT,
            "El acta ya está aprobada y no se puede modificar ni borrar. Puedes añadirle una diligencia."),
    YA_TIENE_ACTA("ya_tiene_acta", HttpStatus.CONFLICT, "Esta convocatoria ya tiene acta."),
    CON_ACTA("con_acta", HttpStatus.CONFLICT, "La convocatoria ya tiene acta y su asistencia no se puede reabrir."),
    ACTA_NO_APROBADA("acta_no_aprobada", HttpStatus.UNPROCESSABLE_CONTENT,
            "Solo se pueden enviar actas aprobadas."),
    URL_PUBLICA_NO_CONFIGURADA("url_publica_no_configurada", HttpStatus.UNPROCESSABLE_CONTENT,
            "Falta configurar la dirección pública de Mananta: no se pueden enviar enlaces."),
    REVOCADO("revocado", HttpStatus.CONFLICT, "Este enlace ya está revocado."),
    ENLACE_NO_DISPONIBLE("enlace_no_disponible", HttpStatus.NOT_FOUND,
            "Este enlace no está disponible. Puede que haya caducado."),
    PERIODO_NO_VALIDO("periodo_no_valido", HttpStatus.BAD_REQUEST,
            "El ejercicio o el mes no son válidos: solo se puede trabajar con el ejercicio actual, el anterior o el siguiente."),
    IMPORTES_INCOMPLETOS("importes_incompletos", HttpStatus.UNPROCESSABLE_CONTENT,
            "Faltan las cuotas de alguna categoría con hermanos en este ejercicio. Ponlas en Cuotas antes de generar."),
    CATEGORIA_NO_ENCONTRADA("categoria_no_encontrada", HttpStatus.UNPROCESSABLE_CONTENT,
            "Alguna categoría no existe en esta entidad."),
    SIN_IMPORTES_ANTERIORES("sin_importes_anteriores", HttpStatus.UNPROCESSABLE_CONTENT,
            "El ejercicio anterior no tiene cuotas que copiar."),
    RECIBOS_CON_MOVIMIENTOS("recibos_con_movimientos", HttpStatus.CONFLICT,
            "Esos recibos ya tienen cobros o están en una remesa: no se pueden deshacer."),
    CUOTA_EMITIDA("cuota_emitida", HttpStatus.CONFLICT,
            "Esta cuota extraordinaria ya está emitida: solo se puede cambiar su descripción interna."),
    SELECCION_VACIA("seleccion_vacia", HttpStatus.UNPROCESSABLE_CONTENT,
            "La selección no incluye a ningún hermano de alta."),
    HERMANO_NO_ENCONTRADO("hermano_no_encontrado", HttpStatus.UNPROCESSABLE_CONTENT,
            "Algún hermano no existe, no es de esta entidad o está de baja."),
    RECIBO_NO_COBRABLE("recibo_no_cobrable", HttpStatus.CONFLICT,
            "Este recibo ya está cobrado o anulado: no se puede cobrar."),
    RECIBO_CON_COBROS("recibo_con_cobros", HttpStatus.CONFLICT,
            "El recibo tiene cobros: anula primero los cobros y luego el recibo."),
    RECIBO_YA_ANULADO("recibo_ya_anulado", HttpStatus.CONFLICT, "Este recibo ya está anulado."),
    COBRO_YA_ANULADO("cobro_ya_anulado", HttpStatus.CONFLICT, "Este cobro ya está anulado."),
    HERMANO_NO_DE_BAJA("hermano_no_de_baja", HttpStatus.CONFLICT,
            "Solo se pueden anular así los recibos pendientes de un hermano de baja."),
    IMPORTE_EXCEDE_PENDIENTE("importe_excede_pendiente", HttpStatus.UNPROCESSABLE_CONTENT,
            "El importe es mayor que lo que queda por cobrar de este recibo."),
    FECHA_NO_VALIDA("fecha_no_valida", HttpStatus.UNPROCESSABLE_CONTENT,
            "La fecha del cobro no puede ser futura ni de antes del ejercicio anterior."),
    PAGADORES_DISTINTOS("pagadores_distintos", HttpStatus.UNPROCESSABLE_CONTENT,
            "Para cobrar a la vez, todos los recibos deben ser del mismo pagador."),
    RECIBO_NO_ENCONTRADO("recibo_no_encontrado", HttpStatus.UNPROCESSABLE_CONTENT,
            "Algún recibo no existe o no es de esta entidad."),
    ERROR_INTERNO("error_interno", HttpStatus.INTERNAL_SERVER_ERROR, "Se ha producido un error inesperado.");

    private final String codigo;
    private final HttpStatus estado;
    private final String mensaje;

    CodigoError(String codigo, HttpStatus estado, String mensaje) {
        this.codigo = codigo;
        this.estado = estado;
        this.mensaje = mensaje;
    }

    public String codigo() {
        return codigo;
    }

    public HttpStatus estado() {
        return estado;
    }

    public String mensaje() {
        return mensaje;
    }
}
