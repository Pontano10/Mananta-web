import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../core/api/error-api';
import { Evento, fechas, horario } from '../../shared/calendario/calendario';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { CalendarioPortalService } from './calendario-portal.service';

/** Un evento de mi calendario (S22). Si no me corresponde, «no encontrado». */
@Component({
  selector: 'mn-evento-portal',
  imports: [EstadoContenido, RouterLink, TranslatePipe],
  templateUrl: './evento.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EventoPortalPagina implements OnInit {
  private readonly servicio = inject(CalendarioPortalService);

  /** Parámetro de la ruta. */
  readonly id = input.required<string>();

  protected readonly fechas = fechas;
  protected readonly horario = horario;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly mensaje = signal<string | null>(null);
  protected readonly evento = signal<Evento | null>(null);
  /** Al volver, el calendario se abre en el día del evento. */
  protected readonly vuelta = computed(() => {
    const e = this.evento();
    return e ? { fecha: e.fechaInicio } : {};
  });

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.mensaje.set(null);
    try {
      this.evento.set(await this.servicio.detalle(this.id()));
      this.estado.set('listo');
    } catch (e) {
      if (esErrorApi(e) && e.estado === 404) {
        this.mensaje.set('portal.calendario.no_encontrado');
        this.estado.set('vacio');
      } else {
        this.estado.set('error');
      }
    }
  }
}
