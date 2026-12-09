import { HttpClient, HttpContext } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { SIN_REDIRECCION_401 } from '../api/interceptores';
import { cumplePermiso, Yo } from './yo';

/** Estado de la sesión del navegador; la sesión real vive en el backend (BFF). */
@Injectable({ providedIn: 'root' })
export class SesionService {
  private readonly http = inject(HttpClient);
  private readonly _yo = signal<Yo | null>(null);
  private readonly _cargada = signal(false);
  private carga: Promise<Yo | null> | null = null;

  /** Persona con sesión, o `null` si no ha iniciado sesión. */
  readonly yo = this._yo.asReadonly();
  /**
   * `true` cuando ya se sabe si hay sesión. Hasta entonces la interfaz no ofrece «Iniciar sesión»,
   * para no mostrárselo un instante a quien ya la tiene.
   */
  readonly cargada = this._cargada.asReadonly();
  readonly autenticado = computed(() => this._yo() !== null);
  readonly superAdmin = computed(() => this._yo()?.superAdmin === true);
  readonly entidadActiva = computed(() => this._yo()?.entidadActiva ?? null);

  /**
   * Carga `GET /api/yo` una sola vez. Sin sesión (401) o si el backend no responde, el resultado
   * es `null` y la parte pública sigue funcionando.
   */
  asegurarCargada(): Promise<Yo | null> {
    this.carga ??= firstValueFrom(
      this.http.get<Yo>('/api/yo', { context: new HttpContext().set(SIN_REDIRECCION_401, true) }),
    ).then(
      (yo) => {
        this._yo.set(yo);
        this._cargada.set(true);
        return yo;
      },
      () => {
        this._yo.set(null);
        this._cargada.set(true);
        return null;
      },
    );
    return this.carga;
  }

  /** Vuelve a pedir `/api/yo` (p. ej. tras cambiar de entidad activa, S05). */
  recargar(): Promise<Yo | null> {
    this.carga = null;
    return this.asegurarCargada();
  }

  tienePermiso(requerido: string): boolean {
    const yo = this._yo();
    return yo !== null && cumplePermiso(yo.permisos, requerido);
  }
}
