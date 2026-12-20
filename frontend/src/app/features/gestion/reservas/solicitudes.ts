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
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Enfocar, enfocarPorId } from '../../../shared/enfocar/enfocar';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { euros } from '../tesoreria/tesoreria.service';
import {
  ESTADOS_RESERVA,
  EstadoReserva,
  Reserva,
  ReservasService,
  fechaReserva,
  hora,
} from './reservas.service';

type Accion = 'aprobar' | 'rechazar' | 'cancelar';

/**
 * Solicitudes de reserva (S37): pendientes primero, con la marca «choca con una aprobada». Con
 * `RESERVAS:EDITAR` se aprueban (con o sin coste), se rechazan con motivo o se cancelan las aprobadas.
 * El estado y la página van en la URL.
 */
@Component({
  selector: 'mn-solicitudes-reserva',
  imports: [Enfocar, EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './solicitudes.html',
  styleUrls: ['../tablon/tablon.scss', '../tesoreria/tesoreria.scss', './reservas.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SolicitudesReservaPagina implements OnInit {
  private readonly servicio = inject(ReservasService);
  private readonly sesion = inject(SesionService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly traductor = inject(TranslateService);
  private readonly destruir = inject(DestroyRef);

  protected readonly estados = ESTADOS_RESERVA;
  protected readonly euros = euros;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly reservas = signal<Reserva[]>([]);
  protected readonly filtro = signal<EstadoReserva | null>('PENDIENTE');
  /** Solo las canceladas con el recibo por revisar (E8). */
  protected readonly porRevisar = signal(false);
  protected readonly pagina = signal(0);
  protected readonly total = signal(0);
  protected readonly tamano = signal(50);
  /** Reserva y acción que se está confirmando. */
  protected readonly accion = signal<{ reserva: Reserva; tipo: Accion } | null>(null);
  protected readonly motivo = signal('');
  protected readonly sinCoste = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  /** Error de una acción directa sobre una reserva (sin confirmación), junto a ella. */
  protected readonly errorFila = signal<{ id: string; clave: string } | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('RESERVAS:EDITAR');
  });
  protected readonly hayAnterior = computed(() => this.pagina() > 0);
  protected readonly haySiguiente = computed(
    () => (this.pagina() + 1) * this.tamano() < this.total(),
  );
  protected readonly totalPaginas = computed(() =>
    Math.max(1, Math.ceil(this.total() / Math.max(1, this.tamano()))),
  );
  protected readonly mensajeVacio = computed(() =>
    this.porRevisar()
      ? 'reservas.solicitudes.vacio_por_revisar'
      : this.filtro() === 'PENDIENTE'
        ? 'reservas.solicitudes.vacio_pendientes'
        : 'reservas.solicitudes.vacio',
  );

  ngOnInit(): void {
    this.ruta.queryParamMap.pipe(takeUntilDestroyed(this.destruir)).subscribe((params) => {
      const estado = params.get('estado');
      this.porRevisar.set(estado === 'POR_REVISAR');
      this.filtro.set(
        estado === 'TODAS' || estado === 'POR_REVISAR'
          ? null
          : ESTADOS_RESERVA.includes(estado as EstadoReserva)
            ? (estado as EstadoReserva)
            : 'PENDIENTE',
      );
      const pagina = Number(params.get('pagina'));
      this.pagina.set(Number.isInteger(pagina) && pagina > 0 ? pagina : 0);
      void this.cargar();
    });
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const p = await this.servicio.solicitudes(this.filtro(), this.pagina(), this.porRevisar());
      this.reservas.set(p.elementos);
      this.total.set(p.total);
      this.tamano.set(p.tamano);
      this.estado.set(p.elementos.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected cambiarFiltro(valor: string): void {
    void this.router.navigate([], {
      relativeTo: this.ruta,
      queryParams: { estado: valor === 'PENDIENTE' ? null : valor, pagina: null },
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

  protected abrir(reserva: Reserva, tipo: Accion): void {
    this.error.set(null);
    this.errorFila.set(null);
    this.aviso.set(null);
    this.motivo.set('');
    this.sinCoste.set(false);
    this.accion.set({ reserva, tipo });
  }

  protected cerrar(): void {
    const a = this.accion();
    this.accion.set(null);
    this.error.set(null);
    // El foco vuelve al botón que abrió la confirmación (E8).
    if (a) enfocarPorId(`${a.tipo}-${a.reserva.id}`);
  }

  /** Tesorería ya resolvió el recibo de una reserva cancelada (E8). */
  protected async marcarRevisado(r: Reserva): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      await this.servicio.marcarReciboRevisado(r.id);
      this.aviso.set('reservas.solicitudes.revisado');
      await this.cargar();
      enfocarPorId('aviso-solicitudes');
    } catch (e) {
      this.errorFila.set({ id: r.id, clave: esErrorApi(e) ? e.clave : 'errores.desconocido' });
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async confirmar(): Promise<void> {
    const a = this.accion();
    if (!a) return;
    const motivo = this.motivo().trim();
    if (a.tipo !== 'aprobar' && !motivo) {
      this.error.set('reservas.solicitudes.motivo_obligatorio');
      return;
    }
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const r = a.reserva;
      if (a.tipo === 'aprobar') {
        await this.servicio.aprobar(r.id, r.version, this.sinCoste());
        this.aviso.set('reservas.solicitudes.aprobada');
      } else if (a.tipo === 'rechazar') {
        await this.servicio.rechazar(r.id, r.version, motivo);
        this.aviso.set('reservas.solicitudes.rechazada');
      } else {
        const resultado = await this.servicio.cancelar(r.id, r.version, motivo);
        this.aviso.set(
          resultado.reciboPorRevisar
            ? 'reservas.solicitudes.cancelada_recibo'
            : 'reservas.solicitudes.cancelada',
        );
      }
      this.accion.set(null);
      await this.cargar();
      // El aviso está siempre en la página (role="status"); el foco va a él para no perderse (E8).
      enfocarPorId('aviso-solicitudes');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  // --- Presentación ------------------------------------------------------------------------------

  protected fecha(r: Reserva): string {
    return fechaReserva(
      r.fecha,
      (d) => this.traductor.instant(`reservas.dias_cortos.${d}`) as string,
    );
  }

  protected horario(r: Reserva): string {
    if (!r.horaInicio) return this.traductor.instant('reservas.franjas.horario_dia') as string;
    return this.traductor.instant('reservas.franjas.horario_medio', {
      inicio: hora(r.horaInicio),
      fin: hora(r.horaFin),
    }) as string;
  }

  protected importe(r: Reserva): string {
    if (r.importe === null) return this.traductor.instant('reservas.franjas.gratis') as string;
    return r.sinCoste
      ? (this.traductor.instant('reservas.solicitudes.sin_coste_aplicado', {
          importe: euros(r.importe),
        }) as string)
      : euros(r.importe);
  }

  /** Una aprobada se cancela mientras no haya pasado su día. */
  protected cancelable(r: Reserva): boolean {
    return r.estado === 'APROBADA' && r.fecha >= hoyMadrid();
  }
}

/** Hoy en Madrid, «aaaa-mm-dd». */
export function hoyMadrid(): string {
  return new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Europe/Madrid',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(new Date());
}
