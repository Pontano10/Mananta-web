import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';

/** Tramo de un plan: hasta `hastaHermanos` hermanos activos (sin límite si es `null`) se paga `importe` al mes. */
export interface TramoPlan {
  hastaHermanos: number | null;
  importe: number;
}

const FORMATO_EUROS = new Intl.NumberFormat('es-ES', { style: 'currency', currency: 'EUR' });

/** Un importe con formato español: «1.234,50 €»; «—» si no hay. */
export function euros(valor: number | null | undefined): string {
  return valor === null || valor === undefined ? '—' : FORMATO_EUROS.format(valor);
}

interface LineaTramo {
  clave: string;
  desde: number;
  hasta: number | null;
  importe: string;
  aplicado: boolean;
}

/**
 * Tramos de un plan en palabras: «De 1 a 50 hermanos: 15,00 € al mes» (S38). Marca el tramo aplicado, si se
 * indica, con texto y no solo con color.
 */
@Component({
  selector: 'mn-tramos-plan',
  imports: [TranslatePipe],
  templateUrl: './tramos-plan.html',
  styleUrl: './tramos-plan.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TramosPlan {
  readonly tramos = input.required<readonly TramoPlan[]>();
  /** Número de orden (desde 1) del tramo que se aplica hoy, si se quiere marcar. */
  readonly aplicado = input<number | null>(null);

  protected readonly lineas = computed<LineaTramo[]>(() => {
    let desde = 0;
    return this.tramos().map((t, i) => {
      const linea: LineaTramo = {
        // El primer tramo empieza en 0 hermanos (una entidad sin hermanos activos también paga el primero): «Hasta N».
        clave:
          i === 0
            ? t.hastaHermanos === null
              ? 'suscripcion.tramo_unico'
              : 'suscripcion.tramo_primero'
            : t.hastaHermanos === null
              ? 'suscripcion.tramo_sin_limite'
              : 'suscripcion.tramo_hasta',
        desde,
        hasta: t.hastaHermanos,
        importe: euros(t.importe),
        aplicado: this.aplicado() === i + 1,
      };
      desde = (t.hastaHermanos ?? desde) + 1;
      return linea;
    });
  });
}
