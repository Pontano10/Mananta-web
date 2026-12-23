import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { fechaCorta } from '../tesoreria/tesoreria.service';
import { DeclaracionResponsable, FacturacionService } from './facturacion.service';

/** Declaración responsable del sistema (S43): el orden y el contenido son los del art. 15 de la Orden HAC/1177/2024. */
@Component({
  selector: 'mn-declaracion-responsable',
  imports: [EstadoContenido, RouterLink, TranslatePipe],
  templateUrl: './declaracion.html',
  styleUrl: './facturacion.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DeclaracionPagina implements OnInit {
  private readonly servicio = inject(FacturacionService);

  protected readonly fechaCorta = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly declaracion = signal<DeclaracionResponsable | null>(null);

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.declaracion.set(await this.servicio.declaracion());
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }
}
