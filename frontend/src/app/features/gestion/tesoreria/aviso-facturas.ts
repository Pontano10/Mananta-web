import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { FacturasService, ResumenVencimientos } from './facturas.service';
import { euros } from './tesoreria.service';

/**
 * Tarjeta de vencimientos de facturas (S34): cuántas están vencidas y cuántas vencen pronto, con enlace a la lista
 * filtrada. No se muestra si no hay ninguna ni si falla la consulta (no es imprescindible para la página).
 */
@Component({
  selector: 'mn-aviso-facturas',
  imports: [RouterLink, TranslatePipe],
  templateUrl: './aviso-facturas.html',
  styleUrls: ['./tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AvisoFacturas implements OnInit {
  private readonly servicio = inject(FacturasService);

  /** Con enlace a la lista de facturas (fuera de la propia lista). */
  readonly enlaces = input(true);
  protected readonly euros = euros;
  protected readonly resumen = signal<ResumenVencimientos | null>(null);

  async ngOnInit(): Promise<void> {
    try {
      this.resumen.set(await this.servicio.resumen());
    } catch {
      this.resumen.set(null);
    }
  }
}
