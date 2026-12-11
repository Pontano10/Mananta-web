/**
 * Correo de las entidades (ARQUITECTURA §6): {@link es.mananta.comun.correo.ServicioCorreo} deja los
 * correos en una cola en la base de datos (outbox) y {@link es.mananta.comun.correo.EnvioCorreos} los
 * envía con sendmail por lotes, con reintentos y bloqueo entre instancias (ShedLock).
 */
package es.mananta.comun.correo;
