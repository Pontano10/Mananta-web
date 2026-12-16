import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { fechaHora } from '../../portal/portal.service';
import { fechaLarga } from './convocatorias.service';
import { DestinatarioEnvio, EnvioDetalle, EnviosService } from './envios.service';

/** Detalle de un envío (S26): elementos, registro de cada destinatario, revocar y reenviar. */
@Component({
  selector: 'mn-envio',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './envio.html',
  styleUrls: ['../tablon/tablon.scss', './secretaria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EnvioPagina implements OnInit {
  private readonly servicio = inject(EnviosService);
  private readonly sesion = inject(SesionService);
  private readonly traductor = inject(TranslateService);

  readonly id = input.required<string>();

  protected readonly fechaHora = fechaHora;
  protected readonly fechaLarga = fechaLarga;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly envio = signal<EnvioDetalle | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('SECRETARIA:EDITAR');
  });

  ngOnInit(): void {
    const previo: unknown = history.state?.aviso;
    if (typeof previo === 'string') this.aviso.set(previo);
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.envio.set(await this.servicio.detalle(this.id()));
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected async revocarEnvio(): Promise<void> {
    if (!window.confirm(this.traductor.instant('secretaria.envios.confirmar_revocar'))) return;
    await this.accion(() => this.servicio.revocar(this.id()), 'secretaria.envios.revocado_ok');
  }

  protected async revocar(d: DestinatarioEnvio): Promise<void> {
    if (
      !window.confirm(
        this.traductor.instant('secretaria.envios.confirmar_revocar_uno', { nombre: d.nombre }),
      )
    ) {
      return;
    }
    await this.accion(
      () => this.servicio.revocarDestinatario(this.id(), d.id),
      'secretaria.envios.revocado_ok',
    );
  }

  protected async reenviar(d: DestinatarioEnvio): Promise<void> {
    if (
      !window.confirm(
        this.traductor.instant('secretaria.envios.confirmar_reenviar', { nombre: d.nombre }),
      )
    ) {
      return;
    }
    await this.accion(
      () => this.servicio.reenviar(this.id(), d.id),
      'secretaria.envios.reenviado_ok',
    );
  }

  private async accion(hacer: () => Promise<EnvioDetalle>, aviso: string): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      this.envio.set(await hacer());
      this.aviso.set(aviso);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
