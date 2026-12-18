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
import { FacturaDetalle, FacturasService, Proveedor } from './facturas.service';
import { CategoriaMovimiento } from './libro.service';
import { importeEditable } from './tesoreria.service';
import { Enfocar } from '../../../shared/enfocar/enfocar';

/** Tamaño máximo del fichero de una factura (el backend lo vuelve a comprobar). */
export const MAX_FICHERO_FACTURA = 10 * 1024 * 1024;

/** Alta o cambio de una factura recibida, con su fichero y alta rápida de proveedor (S34). */
@Component({
  selector: 'mn-factura-form',
  imports: [
    Enfocar,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './factura-form.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FacturaForm implements OnInit {
  private readonly servicio = inject(FacturasService);

  readonly proveedores = input.required<Proveedor[]>();
  readonly categorias = input.required<CategoriaMovimiento[]>();
  /** Factura a cambiar; sin ella, alta. */
  readonly factura = input<FacturaDetalle | null>(null);
  /** Proveedor elegido de entrada en un alta. */
  readonly proveedorInicial = input<string | null>(null);
  readonly hecho = output<FacturaDetalle>();
  readonly cancelado = output<void>();
  /** Proveedor creado desde el formulario, para que la pantalla lo añada a su lista. */
  readonly proveedorCreado = output<Proveedor>();

  protected readonly hoy = hoyMadrid();
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly fichero = signal<File | null>(null);
  protected readonly altaProveedor = signal(false);
  protected readonly nuevosProveedores = signal<Proveedor[]>([]);
  protected readonly categoriasGasto = computed(() =>
    this.categorias().filter(
      (c) => c.tipo === 'GASTO' && (!c.archivada || c.id === this.factura()?.factura.categoriaId),
    ),
  );
  protected readonly opcionesProveedor = computed(() => {
    const actual = this.factura()?.factura.proveedorId;
    return [...this.proveedores(), ...this.nuevosProveedores()].filter(
      (p) => !p.archivado || p.id === actual,
    );
  });
  /** Pagada o anulada: solo se cambia la nota. */
  protected readonly soloNota = computed(() => {
    const f = this.factura();
    return !!f && f.factura.estado !== 'PENDIENTE';
  });

  protected readonly nombreProveedor = new FormControl('', {
    nonNullable: true,
    validators: [Validators.maxLength(120)],
  });

  protected readonly formulario = new FormGroup({
    proveedorId: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
    numero: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(40)],
    }),
    fechaEmision: new FormControl(hoyMadrid(), {
      nonNullable: true,
      validators: [Validators.required],
    }),
    fechaVencimiento: new FormControl('', { nonNullable: true }),
    concepto: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(200)],
    }),
    categoriaId: new FormControl('', { nonNullable: true }),
    importe: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
    nota: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(500)] }),
  });

  ngOnInit(): void {
    const d = this.factura();
    if (d) {
      const f = d.factura;
      this.formulario.setValue({
        proveedorId: f.proveedorId,
        numero: f.numero,
        fechaEmision: f.fechaEmision,
        fechaVencimiento: f.fechaVencimiento,
        concepto: f.concepto,
        categoriaId: f.categoriaId,
        importe: importeEditable(f.importe),
        nota: d.nota ?? '',
      });
      if (this.soloNota()) {
        for (const [clave, control] of Object.entries(this.formulario.controls)) {
          if (clave !== 'nota') control.disable();
        }
      }
      return;
    }
    const inicial = this.proveedorInicial();
    if (inicial) this.elegirProveedor(inicial);
  }

  /** Al elegir proveedor en un alta, su categoría por defecto. */
  protected elegirProveedor(id: string): void {
    this.formulario.controls.proveedorId.setValue(id);
    if (this.factura()) return;
    const p = this.opcionesProveedor().find((x) => x.id === id);
    if (p?.categoriaId) this.formulario.controls.categoriaId.setValue(p.categoriaId);
  }

  protected elegirFichero(entrada: HTMLInputElement): void {
    const f = entrada.files?.[0] ?? null;
    this.error.set(null);
    if (f && f.size > MAX_FICHERO_FACTURA) {
      this.error.set('tesoreria.facturas.fichero_grande');
      entrada.value = '';
      this.fichero.set(null);
      return;
    }
    this.fichero.set(f);
  }

  protected async crearProveedor(): Promise<void> {
    const nombre = this.nombreProveedor.value.trim();
    if (!nombre || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const p = await this.servicio.crearProveedor({
        nombre,
        nif: null,
        correo: null,
        telefono: null,
        categoriaId: null,
        nota: null,
      });
      this.nuevosProveedores.update((l) => [...l, p]);
      this.proveedorCreado.emit(p);
      this.elegirProveedor(p.id);
      this.altaProveedor.set(false);
      this.nombreProveedor.setValue('');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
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
    if (v.fechaVencimiento && v.fechaVencimiento < v.fechaEmision) {
      this.error.set('tesoreria.facturas.vencimiento_anterior');
      return;
    }
    const d = this.factura();
    const datos = {
      proveedorId: v.proveedorId,
      numero: v.numero.trim(),
      fechaEmision: v.fechaEmision,
      fechaVencimiento: v.fechaVencimiento || null,
      concepto: v.concepto.trim(),
      categoriaId: v.categoriaId || null,
      importe,
      nota: v.nota.trim() || null,
      version: d?.factura.version,
    };
    this.ocupado.set(true);
    try {
      const r = d
        ? await this.servicio.modificar(d.factura.id, datos)
        : await this.servicio.crear(datos, this.fichero());
      this.hecho.emit(r);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
