import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { NivelPermiso } from '../../../core/sesion/yo';

/** Módulos de la matriz (ESPECIFICACION §3), en el orden en que se muestran. */
export type Modulo =
  | 'CONFIGURACION'
  | 'ACCESOS'
  | 'CENSO'
  | 'TABLON'
  | 'CALENDARIO'
  | 'DOCUMENTOS'
  | 'SECRETARIA'
  | 'TESORERIA'
  | 'RESERVAS'
  | 'DONATIVOS'
  | 'FACTURACION';

/** Nivel de una casilla: `NINGUNO` es la ausencia de permiso. */
export type Nivel = NivelPermiso | 'NINGUNO';

export type TipoPerfil = 'BASE' | 'CARGO' | 'PERSONALIZADO';

/** Fila de la matriz: un módulo que no aparece en `permisos` es `NINGUNO`. */
export interface FilaPermisos {
  id: string;
  codigo: string;
  nombre: string;
  tipo: TipoPerfil;
  permisos: Partial<Record<Modulo, NivelPermiso>>;
  /** Módulos con un permiso fijo que no se puede bajar (los del Administrador). */
  fijos: Modulo[];
}

export interface MatrizPermisos {
  modulos: Modulo[];
  perfiles: FilaPermisos[];
}

const API = '/api/entidad/permisos';

/** Matriz de permisos de la entidad activa (S12). */
@Injectable({ providedIn: 'root' })
export class PermisosService {
  private readonly http = inject(HttpClient);

  matriz(): Promise<MatrizPermisos> {
    return firstValueFrom(this.http.get<MatrizPermisos>(API));
  }

  /** Sustituye la fila completa del perfil; lo que no se envía queda en `NINGUNO`. */
  guardar(
    perfilId: string,
    permisos: Partial<Record<Modulo, NivelPermiso>>,
  ): Promise<FilaPermisos> {
    return firstValueFrom(
      this.http.put<FilaPermisos>(`${API}/${encodeURIComponent(perfilId)}`, { permisos }),
    );
  }
}
