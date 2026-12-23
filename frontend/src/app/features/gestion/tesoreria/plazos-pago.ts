import { ChangeDetectionStrategy, Component, computed, input, model } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { FRACCIONAMIENTOS, Fraccionamiento, plazosPosibles } from './tesoreria.service';

let siguiente = 0;

/** Cada cuánto y en cuántos plazos se paga, sin pasar de la duración máxima de la entidad (S50). */
@Component({
  selector: 'mn-plazos-pago',
  imports: [TranslatePipe],
  templateUrl: './plazos-pago.html',
  styleUrl: './tesoreria.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlazosPago {
  readonly frecuencia = model.required<Fraccionamiento>();
  readonly plazos = model.required<number>();
  /** Meses que puede durar el pago como mucho. */
  readonly maximo = input.required<number>();
  readonly desactivado = input(false);

  protected readonly id = `plazos-pago-${siguiente++}`;
  protected readonly frecuencias = FRACCIONAMIENTOS;
  /** Las que caben y, si el máximo ha bajado después, también la que ya estaba puesta. */
  protected readonly opciones = computed(() => {
    const caben = plazosPosibles(this.frecuencia(), this.maximo());
    return caben.includes(this.plazos()) ? caben : [...caben, this.plazos()];
  });

  protected cambiarFrecuencia(valor: string): void {
    const nueva = valor as Fraccionamiento;
    this.frecuencia.set(nueva);
    this.plazos.set(Math.min(this.plazos(), plazosPosibles(nueva, this.maximo()).length));
  }
}
