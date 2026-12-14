import { HttpClient, HttpContext } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { SIN_REDIRECCION_401 } from '../api/contexto';
import { Navegador } from '../navegacion/navegador';
import { cumplePermiso, ModuloOpcional, Yo } from './yo';

/** Estado de la sesión del navegador; la sesión real vive en el backend (BFF). */
@Injectable({ providedIn: 'root' })
export class SesionService {
  private readonly http = inject(HttpClient);
  private readonly navegador = inject(Navegador);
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
  readonly entidades = computed(() => this._yo()?.entidades ?? []);
  /** Con varias entidades y ninguna activa, hay que elegir con cuál trabajar. */
  readonly debeElegirEntidad = computed(() => {
    const yo = this._yo();
    return yo !== null && yo.entidadActiva === null && yo.entidades.length > 1;
  });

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

  /**
   * Cambia la entidad activa (`PUT /api/yo/entidad-activa`, con token CSRF). El backend comprueba la
   * membresía y rota la sesión; la respuesta es el nuevo `Yo`.
   */
  async cambiarEntidad(entidadId: string): Promise<Yo> {
    const yo = await firstValueFrom(this.http.put<Yo>('/api/yo/entidad-activa', { entidadId }));
    this._yo.set(yo);
    this._cargada.set(true);
    this.carga = Promise.resolve(yo);
    return yo;
  }

  /** Vuelve a pedir `/api/yo` (p. ej. si la entidad activa deja de estar disponible). */
  recargar(): Promise<Yo | null> {
    this.carga = null;
    return this.asegurarCargada();
  }

  /**
   * Cierra la sesión en el BFF (`POST /api/salir`, con token CSRF) y lleva al cierre de sesión de
   * auth-server que indica el backend. Si el cierre falla, la sesión sigue abierta y se avisa.
   */
  async salir(): Promise<void> {
    const respuesta = await firstValueFrom(this.http.post<{ url: string }>('/api/salir', null));
    this._yo.set(null);
    this.carga = Promise.resolve(null);
    this.navegador.ir(respuesta.url);
  }

  /** El módulo opcional está activo en la entidad activa (S10). */
  moduloActivo(modulo: ModuloOpcional): boolean {
    return this._yo()?.modulos?.includes(modulo) ?? false;
  }

  tienePermiso(requerido: string): boolean {
    const yo = this._yo();
    return yo !== null && cumplePermiso(yo.permisos, requerido);
  }
}
