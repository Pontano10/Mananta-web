package es.mananta.acceso;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import es.mananta.acceso.api.PerfilResumen;
import es.mananta.acceso.api.TipoPerfil;
import es.mananta.comun.multientidad.EntidadScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Perfil de una entidad (ADR-0004). La matriz de permisos llega en S12. */
@Entity
@Table(name = "perfil")
class Perfil extends EntidadScoped {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String codigo;

    @Column(nullable = false)
    private String nombre;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private TipoPerfil tipo;

    @Column(nullable = false)
    private boolean editable;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(nullable = false)
    private int orden;

    @Column(nullable = false, updatable = false, insertable = false)
    private Instant creado;

    protected Perfil() {
    }

    Perfil(String codigo, String nombre, TipoPerfil tipo, boolean editable, int orden) {
        this.id = UUID.randomUUID();
        this.codigo = codigo;
        this.nombre = nombre;
        this.tipo = tipo;
        this.editable = editable;
        this.orden = orden;
    }

    PerfilResumen resumen() {
        return new PerfilResumen(id, codigo, nombre, tipo, editable);
    }
}
