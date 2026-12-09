-- Base de Mananta web.
-- Tabla de bloqueos de tareas programadas (ShedLock): garantiza que solo una instancia ejecuta
-- cada tarea cuando haya varias réplicas del backend (ADR-0005).
CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL,
    lock_until TIMESTAMPTZ  NOT NULL,
    locked_at  TIMESTAMPTZ  NOT NULL,
    locked_by  VARCHAR(255) NOT NULL,
    CONSTRAINT pk_shedlock PRIMARY KEY (name)
);
