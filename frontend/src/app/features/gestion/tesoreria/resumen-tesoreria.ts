import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { EstadoTesoreria, InformesService } from './informes.service';
import { euros } from './tesoreria.service';

/**
 * Tarjeta-resumen de la tesorería (S35) en la portada: resultado del ejercicio, saldo de las cuentas y lo pendiente de
 * cobro y de pago, con enlace a los informes. No se muestra si falla la consulta (no es imprescindible).
 */
@Component({
  selector: 'mn-resumen-tesoreria',
  imports: [RouterLink, TranslatePipe],
  templateUrl: './resumen-tesoreria.html',
  styleUrls: ['./tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ResumenTesoreria implements OnInit {
  private readonly servicio = inject(InformesService);

  protected readonly euros = euros;
  protected readonly estado = signal<EstadoTesoreria | null>(null);

  async ngOnInit(): Promise<void> {
    try {
      this.estado.set(await this.servicio.estado());
    } catch {
      this.estado.set(null);
    }
  }
}
