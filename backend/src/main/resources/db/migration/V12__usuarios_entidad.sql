-- Usuarios de la entidad (S13): bloquear y retirar el acceso de una persona en una entidad.

-- `BLOQUEADA`: la persona no puede entrar en esta entidad, pero conserva sus perfiles para desbloquearla.
-- `BAJA`: acceso retirado; queda como historial (para volver hay que invitarla de nuevo).
ALTER TABLE membresia DROP CONSTRAINT ck_membresia_estado;
ALTER TABLE membresia
    ADD CONSTRAINT ck_membresia_estado CHECK (estado IN ('ACTIVA', 'BLOQUEADA', 'BAJA')),
    -- Motivo del bloqueo o de la retirada, opcional y visible solo para quien gestiona los accesos.
    ADD COLUMN motivo       VARCHAR(500),
    -- Quién hizo el último cambio de estado (el detalle completo queda en la auditoría).
    ADD COLUMN cambiado_por UUID,
    ADD CONSTRAINT fk_membresia_cambiado_por FOREIGN KEY (cambiado_por) REFERENCES usuario (id);

-- Una persona bloqueada sigue ocupando su sitio: una invitación nueva no puede crearle otra membresía
-- activa que salte el bloqueo.
DROP INDEX uq_membresia_activa;
CREATE UNIQUE INDEX uq_membresia_vigente ON membresia (entidad_id, usuario_id) WHERE estado IN ('ACTIVA', 'BLOQUEADA');

-- Listado de usuarios de una entidad por estado.
CREATE INDEX ix_membresia_entidad ON membresia (entidad_id, estado);
