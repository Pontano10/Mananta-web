import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { fechaLarga, hora } from '../gestion/secretaria/convocatorias.service';
import { ConvocatoriasPortalService, MisConvocatorias } from './convocatorias-portal.service';

/** Mis convocatorias (S24): las próximas y las últimas pasadas. */
@Component({
  selector: 'mn-convocatorias-portal',
  imports: [EstadoContenido, RouterLink, TranslatePipe],
  templateUrl: './convocatorias.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConvocatoriasPortalPagina implements OnInit {
  private readonly servicio = inject(ConvocatoriasPortalService);

  protected readonly fechaLarga = fechaLarga;
  protected readonly hora = hora;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly mias = signal<MisConvocatorias | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const mias = await this.servicio.mias();
      this.mias.set(mias);
      this.estado.set(mias.proximas.length || mias.pasadas.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }
}
