import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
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
import { hoyMadrid, importeDeTexto } from './cobro-form';
import {
  CategoriaMovimiento,
  CuentaTesoreria,
  LibroService,
  Movimiento,
  TipoMovimiento,
} from './libro.service';
import { importeEditable } from './tesoreria.service';
import { Enfocar } from '../../../shared/enfocar/enfocar';

/** Alta o cambio de un ingreso, un gasto o un traspaso entre cuentas (S33). */
@Component({
  selector: 'mn-movimiento-form',
  imports: [
    Enfocar,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './movimiento-form.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MovimientoForm implements OnInit {
  private readonly servicio = inject(LibroService);

  readonly tipo = input.required<TipoMovimiento>();
  readonly cuentas = input.required<CuentaTesoreria[]>();
  readonly categorias = input.required<CategoriaMovimiento[]>();
  /** Movimiento a cambiar; sin él, alta. */
  readonly movimiento = input<Movimiento | null>(null);
  readonly hecho = output<Movimiento>();
  readonly cancelado = output<void>();

  protected readonly hoy = hoyMadrid();
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly esTraspaso = computed(() => this.tipo() === 'TRASPASO');
  protected readonly cuentasActivas = computed(() => this.cuentas().filter((c) => !c.archivada));
  protected readonly categoriasDelTipo = computed(() =>
    this.categorias().filter((c) => c.tipo === this.tipo() && !c.archivada),
  );

  protected readonly formulario = new FormGroup({
    fecha: new FormControl(hoyMadrid(), { nonNullable: true, validators: [Validators.required] }),
    cuentaId: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
    cuentaDestinoId: new FormControl('', { nonNullable: true }),
    categoriaId: new FormControl('', { nonNullable: true }),
    importe: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
    concepto: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(200)],
    }),
    nota: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(500)] }),
  });

  ngOnInit(): void {
    const m = this.movimiento();
    if (m) {
      this.formulario.setValue({
        fecha: m.fecha,
        cuentaId: m.cuentaId,
        cuentaDestinoId: m.cuentaDestinoId ?? '',
        categoriaId: m.categoriaId ?? '',
        importe: importeEditable(m.importe),
        concepto: m.concepto,
        nota: m.nota ?? '',
      });
      return;
    }
    const activas = this.cuentasActivas();
    const efectivo = activas.find((c) => c.uso === 'EFECTIVO');
    const banco = activas.find((c) => c.uso === 'BANCO');
    if (this.esTraspaso()) {
      this.formulario.patchValue({
        cuentaId: efectivo?.id ?? activas[0]?.id ?? '',
        cuentaDestinoId: banco?.id ?? '',
      });
    } else {
      this.formulario.patchValue({ cuentaId: banco?.id ?? activas[0]?.id ?? '' });
    }
  }

  protected async enviar(): Promise<void> {
    if (this.ocupado()) return;
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      this.error.set('tesoreria.comun.revisa');
      return;
    }
    const v = this.formulario.getRawValue();
    this.error.set(null);
    const importe = importeDeTexto(v.importe);
    if (importe === null) {
      this.error.set('tesoreria.libro.importe_no_valido');
      return;
    }
    if (this.esTraspaso() && (!v.cuentaDestinoId || v.cuentaDestinoId === v.cuentaId)) {
      this.error.set('tesoreria.libro.destino_no_valido');
      return;
    }
    if (!this.esTraspaso() && !v.categoriaId) {
      this.error.set('tesoreria.libro.falta_categoria');
      return;
    }
    this.ocupado.set(true);
    const m = this.movimiento();
    const datos = {
      tipo: this.tipo(),
      fecha: v.fecha,
      cuentaId: v.cuentaId,
      cuentaDestinoId: this.esTraspaso() ? v.cuentaDestinoId : null,
      categoriaId: this.esTraspaso() ? null : v.categoriaId,
      importe,
      concepto: v.concepto.trim(),
      nota: v.nota.trim() || null,
      version: m?.version,
    };
    try {
      const r = m
        ? await this.servicio.modificarMovimiento(m.id, datos)
        : await this.servicio.crearMovimiento(datos);
      this.hecho.emit(r);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
