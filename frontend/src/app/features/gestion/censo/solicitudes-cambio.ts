import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatSelectModule } from '@angular/material/select';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { claveCampo, fechaHora } from '../../portal/portal.service';
import { nombreCompleto } from './censo.service';
import {
  ESTADOS_SOLICITUD,
  EstadoSolicitud,
  SolicitudResumen,
  SolicitudesService,
} from './solicitudes.service';

/** Solicitudes de cambio de datos de los hermanos (S20): pendientes por orden de llegada. */
@Component({
  selector: 'mn-solicitudes-cambio',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatSelectModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './solicitudes-cambio.html',
  styleUrl: './solicitudes-cambio.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SolicitudesCambioPagina implements OnInit {
  private readonly servicio = inject(SolicitudesService);

  protected readonly estados = ESTADOS_SOLICITUD;
  protected readonly nombreCompleto = nombreCompleto;
  protected readonly claveCampo = claveCampo;
  protected readonly fechaHora = fechaHora;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly filtro = signal<EstadoSolicitud | 'TODAS'>('PENDIENTE');
  protected readonly solicitudes = signal<SolicitudResumen[]>([]);
  protected readonly pagina = signal(0);
  protected readonly total = signal(0);
  protected readonly tamano = signal(50);
  protected readonly hayAnterior = computed(() => this.pagina() > 0);
  protected readonly haySiguiente = computed(
    () => (this.pagina() + 1) * this.tamano() < this.total(),
  );

  ngOnInit(): void {
    void this.cargar();
  }

  protected cambiarFiltro(valor: EstadoSolicitud | 'TODAS'): void {
    this.filtro.set(valor);
    this.pagina.set(0);
    void this.cargar();
  }

  protected irA(delta: number): void {
    this.pagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const filtro = this.filtro();
      const r = await this.servicio.listar(filtro === 'TODAS' ? null : filtro, this.pagina());
      this.solicitudes.set(r.elementos);
      this.total.set(r.total);
      this.tamano.set(r.tamano);
      this.estado.set(r.elementos.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }
}
