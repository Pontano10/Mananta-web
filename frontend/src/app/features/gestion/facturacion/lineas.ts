import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { FormArray, FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { enfocarPorId } from '../../../shared/enfocar/enfocar';
import { errorDe } from '../../../shared/formulario/formulario';
import { importeValido } from '../donativos/donativos';
import { importeDeTexto } from '../tesoreria/cobro-form';
import { DatosLinea, TRATAMIENTOS, TratamientoIva, totalConIva } from './facturacion.service';

export type LineaForm = FormGroup<{
  descripcion: FormControl<string>;
  base: FormControl<string>;
  tratamiento: FormControl<TratamientoIva>;
}>;

const MAX_LINEAS = 50;

export function nuevaLinea(tratamiento: TratamientoIva = 'IVA_21'): LineaForm {
  return new FormGroup({
    descripcion: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(200)],
    }),
    base: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, importeValido],
    }),
    tratamiento: new FormControl<TratamientoIva>(tratamiento, { nonNullable: true }),
  });
}

/** Líneas listas para la API; `signo` negativo en las rectificativas que descuentan. */
export function datosDe(lineas: FormArray<LineaForm>, signo: 1 | -1 = 1): DatosLinea[] {
  return lineas.getRawValue().map((l) => ({
    descripcion: l.descripcion.trim(),
    base: (signo * (importeDeTexto(l.base) ?? 0)).toFixed(2),
    tratamiento: l.tratamiento,
  }));
}

/** Total con IVA de lo escrito hasta ahora; las líneas sin importe válido no suman. */
export function totalDe(lineas: FormArray<LineaForm>): number {
  return totalConIva(
    lineas
      .getRawValue()
      .map((l) => ({ base: importeDeTexto(l.base) ?? 0, tratamiento: l.tratamiento })),
  );
}

/** «lineas[0].base» (servidor) → «lineas.0.base» (ruta de un control). */
export function rutaControl(campo: string): string {
  return campo.replace(/\[(\d+)\]/g, '.$1');
}

/** Conceptos de una factura o de su rectificativa (S43). */
@Component({
  selector: 'mn-lineas-factura',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './lineas.html',
  styleUrls: ['../tablon/tablon.scss', '../tesoreria/tesoreria.scss', './facturacion.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LineasFactura {
  readonly lineas = input.required<FormArray<LineaForm>>();
  protected readonly tratamientos = TRATAMIENTOS;
  protected readonly errorDe = errorDe;
  protected readonly maximo = MAX_LINEAS;

  protected anadir(): void {
    const lineas = this.lineas();
    // Lo normal es que toda la factura lleve el mismo IVA.
    lineas.push(nuevaLinea(lineas.at(-1)?.controls.tratamiento.value));
    enfocarPorId(`linea-${lineas.length - 1}`);
  }

  protected quitar(i: number): void {
    this.lineas().removeAt(i);
    enfocarPorId('linea-anadir');
  }
}
