import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { MODULOS_OPCIONALES, ModuloOpcional, NivelPermiso } from '../../../core/sesion/yo';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { ListaCatalogo } from '../catalogos/lista-catalogo';
import { FilaPermisos, Modulo, Nivel, PermisosService } from './permisos.service';

const NIVELES: readonly Nivel[] = ['NINGUNO', 'VER', 'EDITAR'];
const ORDEN_NIVEL: Record<Nivel, number> = { NINGUNO: 0, VER: 1, EDITAR: 2 };

/** Casillas de una fila mientras se editan: siempre con los once módulos. */
type Casillas = Record<Modulo, Nivel>;

/**
 * Matriz de permisos de la entidad (S12): qué ve y qué edita cada perfil en cada módulo, y los perfiles
 * personalizados. Cada fila se guarda por separado. Las casillas fijas del Administrador no se pueden
 * bajar. Un módulo opcional desactivado se muestra atenuado: su permiso se aplica cuando se active.
 */
@Component({
  selector: 'mn-permisos',
  imports: [EstadoContenido, ListaCatalogo, MatButtonModule, TranslatePipe],
  templateUrl: './permisos.html',
  styleUrl: './permisos.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PermisosPagina implements OnInit {
  private readonly servicio = inject(PermisosService);
  private readonly sesion = inject(SesionService);

  protected readonly niveles = NIVELES;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly modulos = signal<Modulo[]>([]);
  protected readonly filas = signal<FilaPermisos[]>([]);
  /** Casillas editadas, por id de perfil. */
  protected readonly borradores = signal<Record<string, Casillas>>({});
  protected readonly guardando = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<{ clave: string; nombre: string } | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('ACCESOS:EDITAR');
  });

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const matriz = await this.servicio.matriz();
      this.modulos.set(matriz.modulos);
      this.filas.set(matriz.perfiles);
      this.borradores.set(
        Object.fromEntries(matriz.perfiles.map((f) => [f.id, this.casillasDe(f)])),
      );
      this.estado.set(matriz.perfiles.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected nivel(fila: FilaPermisos, modulo: Modulo): Nivel {
    return this.borradores()[fila.id]?.[modulo] ?? 'NINGUNO';
  }

  protected esFijo(fila: FilaPermisos, modulo: Modulo): boolean {
    return fila.fijos.includes(modulo);
  }

  /** En una casilla fija solo se ofrecen niveles iguales o superiores al fijo. */
  protected nivelesDe(fila: FilaPermisos, modulo: Modulo): readonly Nivel[] {
    const fijo = this.esFijo(fila, modulo) ? fila.permisos[modulo] : undefined;
    return fijo ? NIVELES.filter((n) => ORDEN_NIVEL[n] >= ORDEN_NIVEL[fijo]) : NIVELES;
  }

  protected desactivado(modulo: Modulo): boolean {
    return (
      (MODULOS_OPCIONALES as readonly string[]).includes(modulo) &&
      !this.sesion.moduloActivo(modulo as ModuloOpcional)
    );
  }

  protected cambiar(fila: FilaPermisos, modulo: Modulo, valor: string): void {
    if (!NIVELES.includes(valor as Nivel)) return;
    this.aviso.set(null);
    this.borradores.update((b) => ({
      ...b,
      [fila.id]: { ...b[fila.id], [modulo]: valor as Nivel },
    }));
  }

  protected cambiada(fila: FilaPermisos): boolean {
    const original = this.casillasDe(fila);
    const borrador = this.borradores()[fila.id];
    return !!borrador && this.modulos().some((m) => original[m] !== borrador[m]);
  }

  protected deshacer(fila: FilaPermisos): void {
    this.borradores.update((b) => ({ ...b, [fila.id]: this.casillasDe(fila) }));
  }

  protected async guardar(fila: FilaPermisos): Promise<void> {
    if (this.guardando() || !this.puedeEditar()) return;
    const borrador = this.borradores()[fila.id];
    const permisos: Partial<Record<Modulo, NivelPermiso>> = {};
    for (const modulo of this.modulos()) {
      const nivel = borrador[modulo];
      if (nivel !== 'NINGUNO') permisos[modulo] = nivel;
    }
    this.guardando.set(fila.id);
    this.error.set(null);
    this.aviso.set(null);
    try {
      const guardada = await this.servicio.guardar(fila.id, permisos);
      this.filas.update((filas) => filas.map((f) => (f.id === guardada.id ? guardada : f)));
      this.borradores.update((b) => ({ ...b, [guardada.id]: this.casillasDe(guardada) }));
      this.aviso.set({ clave: 'permisos.guardado', nombre: guardada.nombre });
      // Si la persona tiene ese perfil, sus propios permisos han cambiado.
      void this.sesion.recargar();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.guardando.set(null);
    }
  }

  private casillasDe(fila: FilaPermisos): Casillas {
    return Object.fromEntries(
      this.modulos().map((m) => [m, fila.permisos[m] ?? 'NINGUNO']),
    ) as Casillas;
  }
}
