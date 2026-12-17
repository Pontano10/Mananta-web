import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import {
  MEDIOS_COBRO,
  MedioCobro,
  Recibo,
  TesoreriaService,
  euros,
  textoAImporte,
} from './tesoreria.service';

/** Número desde un texto con coma o punto decimal (como `textoAImporte`); `null` si no es un importe válido. */
export function importeDeTexto(texto: string): number | null {
  const n = textoAImporte(texto);
  return n !== null && n > 0 && n < 100_000_000 ? n : null;
}

/** Hoy en la zona de Madrid como AAAA-MM-DD. */
export function hoyMadrid(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid' }).format(new Date());
}

/**
 * Formulario de cobro manual (S29). Con un recibo deja elegir el importe (por defecto lo pendiente);
 * con varios (mismo pagador) cobra lo pendiente de cada uno.
 */
@Component({
  selector: 'mn-cobro-form',
  imports: [
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './cobro-form.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CobroForm {
  private readonly servicio = inject(TesoreriaService);

  readonly recibos = input.required<Recibo[]>();
  readonly hecho = output<number>();
  readonly cancelado = output<void>();

  protected readonly euros = euros;
  protected readonly medios = MEDIOS_COBRO;
  protected readonly hoy = hoyMadrid();
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly unico = computed(() => this.recibos().length === 1);
  protected readonly total = computed(() =>
    this.recibos().reduce((suma, r) => suma + r.pendiente, 0),
  );

  protected readonly formulario = new FormGroup({
    importe: new FormControl('', { nonNullable: true }),
    fecha: new FormControl(hoyMadrid(), { nonNullable: true, validators: [Validators.required] }),
    medio: new FormControl<MedioCobro>('EFECTIVO', { nonNullable: true }),
    nota: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(200)] }),
  });

  protected async enviar(): Promise<void> {
    if (this.ocupado() || this.formulario.invalid) return;
    const v = this.formulario.getRawValue();
    this.error.set(null);
    let importe: number | undefined;
    if (this.unico() && v.importe.trim()) {
      const n = importeDeTexto(v.importe);
      if (n === null) {
        this.error.set('tesoreria.cobro.importe_no_valido');
        return;
      }
      importe = n;
    }
    this.ocupado.set(true);
    try {
      const nota = v.nota.trim() || undefined;
      if (this.unico()) {
        const r = this.recibos()[0];
        const res = await this.servicio.cobrar(r.id, {
          fecha: v.fecha,
          importe,
          medio: v.medio,
          nota,
          version: r.version,
        });
        this.hecho.emit(res.importe);
      } else {
        const res = await this.servicio.cobrarConjunto(
          this.recibos().map((r) => ({ id: r.id, version: r.version })),
          v.medio,
          v.fecha,
          nota,
        );
        this.hecho.emit(res.importe);
      }
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
