import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../core/api/error-api';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { Confirmacion, fechaLarga, hora } from '../gestion/secretaria/convocatorias.service';
import { ConvocatoriaPortal, ConvocatoriasPortalService } from './convocatorias-portal.service';

/** Una de mis convocatorias (S24): datos, orden del día y «Asistiré» / «No asistiré». */
@Component({
  selector: 'mn-convocatoria-portal',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './convocatoria.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConvocatoriaPortalPagina implements OnInit {
  private readonly servicio = inject(ConvocatoriasPortalService);

  /** Parámetro de la ruta. */
  readonly id = input.required<string>();

  protected readonly fechaLarga = fechaLarga;
  protected readonly hora = hora;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly mensaje = signal<string | null>(null);
  protected readonly convocatoria = signal<ConvocatoriaPortal | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.mensaje.set(null);
    try {
      this.convocatoria.set(await this.servicio.detalle(this.id()));
      this.estado.set('listo');
    } catch (e) {
      if (esErrorApi(e) && e.estado === 404) {
        this.mensaje.set('portal.convocatorias.no_encontrada');
        this.estado.set('vacio');
      } else {
        this.estado.set('error');
      }
    }
  }

  protected async confirmar(valor: Confirmacion): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      this.convocatoria.set(await this.servicio.confirmar(this.id(), valor));
      this.aviso.set(`portal.convocatorias.confirmado_${valor}`);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      if (esErrorApi(e) && e.codigo === 'estado_no_valido') await this.cargar();
    } finally {
      this.ocupado.set(false);
    }
  }
}
