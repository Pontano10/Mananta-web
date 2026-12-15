-- Matriz de permisos por entidad (S12, ADR-0004): perfil × módulo × nivel. Sin fila, el perfil no tiene
-- acceso al módulo (NINGUNO). Los permisos fijos del Administrador viven en código y también se guardan.
CREATE TABLE permiso_perfil (
    id          UUID        NOT NULL,
    entidad_id  UUID        NOT NULL,
    perfil_id   UUID        NOT NULL,
    modulo      VARCHAR(30) NOT NULL,
    nivel       VARCHAR(10) NOT NULL,
    creado      TIMESTAMPTZ NOT NULL DEFAULT now(),
    actualizado TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_permiso_perfil PRIMARY KEY (id),
    CONSTRAINT fk_permiso_perfil_entidad FOREIGN KEY (entidad_id) REFERENCES entidad (id),
    CONSTRAINT fk_permiso_perfil_perfil FOREIGN KEY (perfil_id) REFERENCES perfil (id) ON DELETE CASCADE,
    CONSTRAINT uq_permiso_perfil UNIQUE (perfil_id, modulo),
    CONSTRAINT ck_permiso_perfil_modulo CHECK (modulo IN ('CONFIGURACION', 'ACCESOS', 'CENSO', 'TABLON',
        'CALENDARIO', 'DOCUMENTOS', 'SECRETARIA', 'TESORERIA', 'RESERVAS', 'DONATIVOS', 'FACTURACION')),
    CONSTRAINT ck_permiso_perfil_nivel CHECK (nivel IN ('VER', 'EDITAR'))
);

CREATE INDEX ix_permiso_perfil_entidad ON permiso_perfil (entidad_id);

-- Valores iniciales de los perfiles base en las entidades que ya existen (los mismos que
-- CatalogoPerfiles.permisosIniciales para las nuevas). Cargos y personalizados empiezan sin permisos.
INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel)
SELECT gen_random_uuid(), p.entidad_id, p.id, v.modulo, v.nivel
FROM perfil p
JOIN (VALUES
        ('ADMINISTRADOR', 'CONFIGURACION', 'EDITAR'), ('ADMINISTRADOR', 'ACCESOS', 'EDITAR'),
        ('ADMINISTRADOR', 'CENSO', 'EDITAR'), ('ADMINISTRADOR', 'TABLON', 'EDITAR'),
        ('ADMINISTRADOR', 'CALENDARIO', 'EDITAR'), ('ADMINISTRADOR', 'DOCUMENTOS', 'EDITAR'),
        ('ADMINISTRADOR', 'SECRETARIA', 'EDITAR'), ('ADMINISTRADOR', 'TESORERIA', 'EDITAR'),
        ('ADMINISTRADOR', 'RESERVAS', 'EDITAR'), ('ADMINISTRADOR', 'DONATIVOS', 'EDITAR'),
        ('ADMINISTRADOR', 'FACTURACION', 'EDITAR'),
        ('PRESIDENCIA', 'CONFIGURACION', 'VER'), ('PRESIDENCIA', 'CENSO', 'VER'),
        ('PRESIDENCIA', 'TABLON', 'VER'), ('PRESIDENCIA', 'CALENDARIO', 'VER'),
        ('PRESIDENCIA', 'DOCUMENTOS', 'VER'), ('PRESIDENCIA', 'SECRETARIA', 'VER'),
        ('PRESIDENCIA', 'TESORERIA', 'VER'), ('PRESIDENCIA', 'RESERVAS', 'VER'),
        ('PRESIDENCIA', 'DONATIVOS', 'VER'), ('PRESIDENCIA', 'FACTURACION', 'VER'),
        ('TESORERIA', 'TESORERIA', 'EDITAR'), ('TESORERIA', 'DONATIVOS', 'EDITAR'),
        ('TESORERIA', 'FACTURACION', 'EDITAR'), ('TESORERIA', 'CENSO', 'VER'),
        ('TESORERIA', 'TABLON', 'VER'), ('TESORERIA', 'CALENDARIO', 'VER'),
        ('TESORERIA', 'DOCUMENTOS', 'VER'),
        ('SECRETARIA', 'CENSO', 'EDITAR'), ('SECRETARIA', 'SECRETARIA', 'EDITAR'),
        ('SECRETARIA', 'TABLON', 'EDITAR'), ('SECRETARIA', 'CALENDARIO', 'EDITAR'),
        ('SECRETARIA', 'DOCUMENTOS', 'EDITAR'), ('SECRETARIA', 'RESERVAS', 'VER')
    ) AS v (codigo, modulo, nivel) ON v.codigo = p.codigo
WHERE p.tipo = 'BASE';
