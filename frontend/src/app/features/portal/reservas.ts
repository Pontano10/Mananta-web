import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../core/api/error-api';
import { Enfocar, enfocarPorId } from '../../shared/enfocar/enfocar';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { Reserva, fechaReserva, hora } from '../gestion/reservas/reservas.service';
import { euros } from '../gestion/tesoreria/tesoreria.service';
import { ReservasPortalService } from './reservas-portal.service';

/** Mis reservas (S37): estado, importe y motivo; una pendiente se puede cancelar. */
@Component({
  selector: 'mn-reservas-portal',
  imports: [Enfocar, EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './reservas.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReservasPortalPagina implements OnInit {
  private readonly servicio = inject(ReservasPortalService);
  private readonly traductor = inject(TranslateService);

  protected readonly estado = signal<Estado>('cargando');
  protected readonly sinFicha = signal(false);
  protected readonly reservas = signal<Reserva[]>([]);
  protected readonly cancelando = signal<Reserva | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly mensaje = computed(() =>
    this.sinFicha() ? 'portal.sin_ficha' : 'portal.reservas.vacio',
  );

  async ngOnInit(): Promise<void> {
    const estadoHistoria = history.state as Record<string, unknown> | null;
    if (typeof estadoHistoria?.['aviso'] === 'string') this.aviso.set(estadoHistoria['aviso']);
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.sinFicha.set(false);
    try {
      const lista = await this.servicio.mias();
      this.reservas.set(lista);
      this.estado.set(lista.length ? 'listo' : 'vacio');
    } catch (e) {
      if (esErrorApi(e) && e.codigo === 'sin_ficha') {
        this.sinFicha.set(true);
        this.estado.set('vacio');
      } else {
        this.estado.set('error');
      }
    }
  }

  protected pedirCancelar(r: Reserva): void {
    this.error.set(null);
    this.aviso.set(null);
    this.cancelando.set(r);
  }

  /** Cierra la confirmación y devuelve el foco al botón «Cancelar la solicitud» (E8). */
  protected noCancelar(): void {
    const r = this.cancelando();
    this.cancelando.set(null);
    if (r) enfocarPorId(`cancelar-${r.id}`);
  }

  protected async cancelar(): Promise<void> {
    const r = this.cancelando();
    if (!r) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.cancelar(r.id);
      this.cancelando.set(null);
      this.aviso.set('portal.reservas.cancelada');
      await this.cargar();
      enfocarPorId('aviso-reservas');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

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
    if (r.importe === null || r.sinCoste) {
      return this.traductor.instant('reservas.franjas.gratis') as string;
    }
    return euros(r.importe);
  }
}
