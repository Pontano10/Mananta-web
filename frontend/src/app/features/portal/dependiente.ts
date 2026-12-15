import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../core/api/error-api';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { Dependiente, PortalService, fechaCorta, nombrePersona } from './portal.service';

/** Hermano del que soy pagador, con datos reducidos (S20). */
@Component({
  selector: 'mn-dependiente',
  imports: [EstadoContenido, RouterLink, TranslatePipe],
  templateUrl: './dependiente.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DependientePagina implements OnInit {
  private readonly servicio = inject(PortalService);

  /** Parámetro de la ruta. */
  readonly id = input.required<string>();

  protected readonly nombrePersona = nombrePersona;
  protected readonly fechaCorta = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly mensaje = signal<string | null>(null);
  protected readonly dependiente = signal<Dependiente | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.mensaje.set(null);
    try {
      this.dependiente.set(await this.servicio.dependiente(this.id()));
      this.estado.set('listo');
    } catch (e) {
      if (esErrorApi(e) && (e.codigo === 'no_encontrado' || e.codigo === 'sin_ficha')) {
        this.mensaje.set(
          e.codigo === 'sin_ficha' ? 'portal.sin_ficha' : 'portal.familia.no_encontrado',
        );
        this.estado.set('vacio');
      } else {
        this.estado.set('error');
      }
    }
  }
}
