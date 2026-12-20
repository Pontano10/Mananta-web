import { ChangeDetectionStrategy, Component, OnInit, input, output, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { Enfocar } from '../../../shared/enfocar/enfocar';
import { DatosEspacio, Espacio } from './reservas.service';

/** Número entero del campo o `null` si está vacío. */
function entero(valor: string): number | null {
  const limpio = valor.trim();
  return limpio === '' ? null : Number(limpio);
}

/** Formulario de datos de un espacio (S36): alta desde la lista y cambios desde el detalle. */
@Component({
  selector: 'mn-espacio-formulario',
  imports: [
    Enfocar,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './espacio-formulario.html',
  styleUrls: ['../tablon/tablon.scss', '../tesoreria/tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EspacioFormulario implements OnInit {
  /** Espacio que se edita, o nada para el alta. */
  readonly espacio = input<Espacio | null>(null);
  /** Nombre que se propone en el alta (la sede de la entidad, si aún no hay espacios). */
  readonly nombrePropuesto = input('');
  readonly ocupado = input(false);
  readonly error = input<string | null>(null);
  readonly guardar = output<DatosEspacio>();
  readonly cancelar = output<void>();

  protected readonly formulario = new FormGroup({
    nombre: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(100)],
    }),
    descripcion: new FormControl('', {
      nonNullable: true,
      validators: [Validators.maxLength(500)],
    }),
    aforo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.pattern(/^\d*$/), Validators.min(1), Validators.max(10000)],
    }),
    normas: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(4000)] }),
    antelacionMinDias: new FormControl('2', {
      nonNullable: true,
      validators: [Validators.required, Validators.pattern(/^\d+$/), Validators.max(90)],
    }),
    antelacionMaxDias: new FormControl('180', {
      nonNullable: true,
      validators: [
        Validators.required,
        Validators.pattern(/^\d+$/),
        Validators.min(1),
        Validators.max(730),
      ],
    }),
  });

  protected readonly revisa = signal(false);

  ngOnInit(): void {
    const e = this.espacio();
    if (e) {
      this.formulario.reset({
        nombre: e.nombre,
        descripcion: e.descripcion ?? '',
        aforo: e.aforo === null ? '' : String(e.aforo),
        normas: e.normas ?? '',
        antelacionMinDias: String(e.antelacionMinDias),
        antelacionMaxDias: String(e.antelacionMaxDias),
      });
    } else {
      this.formulario.controls.nombre.setValue(this.nombrePropuesto());
    }
  }

  protected enviar(): void {
    const v = this.formulario.getRawValue();
    const min = entero(v.antelacionMinDias);
    const max = entero(v.antelacionMaxDias);
    // Máximo menor que mínimo: se marca en su campo con su propio mensaje (E8).
    if (min !== null && max !== null && max < min) {
      this.formulario.controls.antelacionMaxDias.setErrors({ menorQueMin: true });
    }
    this.revisa.set(this.formulario.invalid);
    if (this.revisa()) {
      this.formulario.markAllAsTouched();
      return;
    }
    const e = this.espacio();
    this.guardar.emit({
      nombre: v.nombre.trim(),
      descripcion: v.descripcion.trim() || null,
      aforo: entero(v.aforo),
      normas: v.normas.trim() || null,
      antelacionMinDias: min,
      antelacionMaxDias: max,
      ...(e ? { version: e.version } : {}),
    });
  }
}
