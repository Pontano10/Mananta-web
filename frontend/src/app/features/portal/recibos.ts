import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../core/api/error-api';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { euros, fechaCorta } from '../gestion/tesoreria/tesoreria.service';
import {
  ReciboPortal,
  RecibosPortalService,
  ResumenRecibosPortal,
  claveEstadoPortal,
} from './recibos-portal.service';

/**
 * Mis recibos (S32): los míos y los que pago por mis dependientes, por ejercicio, con lo que queda
 * pendiente. El ejercicio, «solo pendientes» y la página van en la URL.
 */
@Component({
  selector: 'mn-recibos-portal',
  imports: [EstadoContenido, MatButtonModule, MatCheckboxModule, RouterLink, TranslatePipe],
  templateUrl: './recibos.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RecibosPortalPagina implements OnInit {
  private readonly servicio = inject(RecibosPortalService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destruir = inject(DestroyRef);

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly claveEstado = claveEstadoPortal;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly sinFicha = signal(false);
  protected readonly mensaje = computed(() =>
    this.sinFicha()
      ? 'portal.sin_ficha'
      : this.soloPendientes()
        ? 'portal.recibos.vacio_pendientes'
        : 'portal.recibos.vacio',
  );
  protected readonly recibos = signal<ReciboPortal[]>([]);
  protected readonly ejercicio = signal<number | null>(null);
  protected readonly ejercicios = signal<number[]>([]);
  protected readonly soloPendientes = signal(false);
  protected readonly resumen = signal<ResumenRecibosPortal | null>(null);
  protected readonly pagina = signal(0);
  protected readonly total = signal(0);
  protected readonly tamano = signal(50);
  protected readonly error = signal<string | null>(null);
  protected readonly descargando = signal<string | null>(null);
  protected readonly hayAnterior = computed(() => this.pagina() > 0);
  protected readonly haySiguiente = computed(
    () => (this.pagina() + 1) * this.tamano() < this.total(),
  );
  /** Ejercicios del selector: los que tienen recibos y, si no está, el que se muestra. */
  protected readonly opcionesEjercicio = computed(() => {
    const lista = [...this.ejercicios()];
    const actual = this.ejercicio();
    if (actual !== null && !lista.includes(actual)) lista.push(actual);
    return lista.sort((a, b) => b - a);
  });

  ngOnInit(): void {
    this.ruta.queryParamMap.pipe(takeUntilDestroyed(this.destruir)).subscribe((params) => {
      const ejercicio = Number(params.get('ejercicio'));
      this.ejercicio.set(Number.isInteger(ejercicio) && ejercicio > 0 ? ejercicio : null);
      this.soloPendientes.set(params.get('pendientes') === '1');
      const pagina = Number(params.get('pagina'));
      this.pagina.set(Number.isInteger(pagina) && pagina > 0 ? pagina : 0);
      void this.cargar();
    });
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.error.set(null);
    this.sinFicha.set(false);
    try {
      const p = await this.servicio.listar(this.ejercicio(), this.soloPendientes(), this.pagina());
      this.recibos.set(p.elementos);
      this.ejercicio.set(p.ejercicio);
      this.ejercicios.set(p.ejercicios);
      this.resumen.set(p.resumen);
      this.total.set(p.total);
      this.tamano.set(p.tamano);
      this.estado.set(p.elementos.length ? 'listo' : 'vacio');
    } catch (e) {
      if (esErrorApi(e) && e.codigo === 'sin_ficha') {
        this.sinFicha.set(true);
        this.estado.set('vacio');
      } else {
        this.estado.set('error');
      }
    }
  }

  protected cambiarEjercicio(valor: string): void {
    void this.router.navigate([], {
      relativeTo: this.ruta,
      queryParams: { ejercicio: Number(valor), pagina: null },
      queryParamsHandling: 'merge',
    });
  }

  protected cambiarPendientes(marcado: boolean): void {
    void this.router.navigate([], {
      relativeTo: this.ruta,
      queryParams: { pendientes: marcado ? 1 : null, pagina: null },
      queryParamsHandling: 'merge',
    });
  }

  protected irA(delta: number): void {
    void this.router.navigate([], {
      relativeTo: this.ruta,
      queryParams: { pagina: Math.max(0, this.pagina() + delta) || null },
      queryParamsHandling: 'merge',
    });
  }

  protected async descargar(recibo: ReciboPortal): Promise<void> {
    this.error.set(null);
    this.descargando.set(recibo.id);
    try {
      await this.servicio.pdf(recibo.id);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.descargando.set(null);
    }
  }
}
