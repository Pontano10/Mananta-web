import { Directive, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { Router } from '@angular/router';
import { Estado } from '../estado-contenido/estado-contenido';
import { Evento, Rango, esMovil, posicionInicial, rangoDe } from './calendario';
import { Posicion } from './vista-calendario';

/**
 * Lógica común de las páginas de calendario de Gestión y del portal (S22): la vista y el día van en la
 * URL (`?vista=mes&fecha=2030-03-01`) y los eventos se piden solo cuando cambia el rango que se ve.
 */
@Directive()
export abstract class PaginaCalendario {
  private readonly router = inject(Router);
  private readonly movil = esMovil();
  private rangoCargado: string | null = null;
  private peticion = 0;

  /** Parámetros de la URL (enlazados por el router). */
  readonly vista = input<string>();
  readonly fecha = input<string>();

  protected readonly posicion = computed(() =>
    posicionInicial(this.vista(), this.fecha(), this.movil),
  );
  protected readonly estado = signal<Estado>('cargando');
  protected readonly eventos = signal<Evento[]>([]);

  protected abstract pedir(rango: Rango): Promise<Evento[]>;

  constructor() {
    effect(() => {
      const { vista, dia } = this.posicion();
      const rango = rangoDe(vista, dia);
      untracked(() => void this.cargar(rango));
    });
  }

  protected navegar(p: Posicion): void {
    void this.router.navigate([], {
      queryParams: { vista: p.vista, fecha: p.dia },
      replaceUrl: true,
    });
  }

  protected recargar(): void {
    this.rangoCargado = null;
    const { vista, dia } = this.posicion();
    void this.cargar(rangoDe(vista, dia));
  }

  private async cargar(rango: Rango): Promise<void> {
    const clave = `${rango.desde}/${rango.hasta}`;
    if (clave === this.rangoCargado && this.estado() !== 'error') return;
    this.rangoCargado = clave;
    const numero = ++this.peticion;
    this.estado.set('cargando');
    try {
      const eventos = await this.pedir(rango);
      if (numero !== this.peticion) return;
      this.eventos.set(eventos);
      this.estado.set('listo');
    } catch {
      if (numero !== this.peticion) return;
      this.rangoCargado = null;
      this.estado.set('error');
    }
  }
}
