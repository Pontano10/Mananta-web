import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { hoyMadrid } from './cobro-form';
import { FacturaForm, MAX_FICHERO_FACTURA } from './factura-form';
import { FacturaDetalle, FacturasService, Proveedor } from './facturas.service';
import { CategoriaMovimiento, CuentaTesoreria, LibroService } from './libro.service';
import { euros, fechaCorta } from './tesoreria.service';
import { Enfocar } from '../../../shared/enfocar/enfocar';

type Accion = 'editar' | 'pagar' | 'deshacer' | 'anular' | null;

/** Una factura recibida: datos, fichero, pago y su historial (S34). */
@Component({
  selector: 'mn-factura',
  imports: [
    Enfocar,
    EstadoContenido,
    FacturaForm,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './factura.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FacturaPagina implements OnInit {
  private readonly servicio = inject(FacturasService);
  private readonly libro = inject(LibroService);
  private readonly sesion = inject(SesionService);
  private readonly ruta = inject(ActivatedRoute);

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly hoy = hoyMadrid();
  protected readonly estado = signal<Estado>('cargando');
  protected readonly detalle = signal<FacturaDetalle | null>(null);
  protected readonly proveedores = signal<Proveedor[]>([]);
  protected readonly categorias = signal<CategoriaMovimiento[]>([]);
  protected readonly cuentas = signal<CuentaTesoreria[]>([]);
  protected readonly accion = signal<Accion>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly descargando = signal(false);
  protected readonly ficheroPendiente = signal<File | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly cuentasActivas = computed(() => this.cuentas().filter((c) => !c.archivada));

  protected readonly pago = new FormGroup({
    fecha: new FormControl(hoyMadrid(), { nonNullable: true, validators: [Validators.required] }),
    cuentaId: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
    nota: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(500)] }),
  });
  protected readonly motivo = new FormGroup({
    texto: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(300)],
    }),
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    const id = this.ruta.snapshot.paramMap.get('id') ?? '';
    this.estado.set('cargando');
    try {
      this.detalle.set(await this.servicio.factura(id));
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected async abrir(accion: Accion): Promise<void> {
    this.error.set(null);
    this.ficheroPendiente.set(null);
    this.aviso.set(null);
    this.motivo.reset();
    try {
      if (accion === 'editar' && !this.categorias().length) {
        const [proveedores, categorias] = await Promise.all([
          this.servicio.proveedores('', true),
          this.libro.categorias(),
        ]);
        this.proveedores.set(proveedores.elementos);
        this.categorias.set(categorias);
      }
      if (accion === 'pagar') {
        if (!this.cuentas().length) this.cuentas.set(await this.libro.cuentas());
        const banco = this.cuentasActivas().find((c) => c.uso === 'BANCO');
        this.pago.reset({
          fecha: hoyMadrid(),
          cuentaId: banco?.id ?? this.cuentasActivas()[0]?.id ?? '',
          nota: '',
        });
      }
      this.accion.set(accion);
    } catch {
      this.error.set('errores.desconocido');
    }
  }

  protected editada(d: FacturaDetalle): void {
    this.detalle.set(d);
    this.accion.set(null);
    this.aviso.set('tesoreria.facturas.guardada');
  }

  protected async pagar(): Promise<void> {
    const d = this.detalle();
    if (!d) return;
    if (this.pago.invalid) {
      this.pago.markAllAsTouched();
      this.error.set(
        this.cuentasActivas().length ? 'tesoreria.comun.revisa' : 'tesoreria.facturas.sin_cuentas',
      );
      return;
    }
    const v = this.pago.getRawValue();
    await this.ejecutar(
      () => this.servicio.pagar(d.factura, v.fecha, v.cuentaId || null, v.nota.trim() || null),
      'tesoreria.facturas.pagada',
    );
  }

  protected async conMotivo(): Promise<void> {
    const d = this.detalle();
    const accion = this.accion();
    if (!d) return;
    if (this.motivo.invalid) {
      this.motivo.markAllAsTouched();
      this.error.set('tesoreria.facturas.falta_motivo');
      return;
    }
    const texto = this.motivo.getRawValue().texto.trim();
    if (accion === 'anular') {
      await this.ejecutar(
        () => this.servicio.anular(d.factura, texto),
        'tesoreria.facturas.anulada',
      );
    } else if (accion === 'deshacer') {
      await this.ejecutar(
        () => this.servicio.deshacerPago(d.factura, texto),
        'tesoreria.facturas.pago_deshecho',
      );
    }
  }

  private async ejecutar(paso: () => Promise<FacturaDetalle>, aviso: string): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      this.detalle.set(await paso());
      this.accion.set(null);
      this.aviso.set(aviso);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async descargar(): Promise<void> {
    const d = this.detalle();
    if (!d || this.descargando()) return;
    this.error.set(null);
    this.aviso.set(null);
    this.descargando.set(true);
    try {
      await this.servicio.descargar(d.factura.id);
      this.aviso.set('tesoreria.comun.descargado');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.descargando.set(false);
    }
  }

  /** Elegir un fichero no lo sube: se pide confirmación, porque el anterior se borra. */
  protected elegirFichero(entrada: HTMLInputElement): void {
    const f = entrada.files?.[0];
    entrada.value = '';
    this.error.set(null);
    this.aviso.set(null);
    if (!f) return;
    if (f.size > MAX_FICHERO_FACTURA) {
      this.error.set('tesoreria.facturas.fichero_grande');
      return;
    }
    this.accion.set(null);
    this.ficheroPendiente.set(f);
  }

  protected async subirFichero(): Promise<void> {
    const d = this.detalle();
    const f = this.ficheroPendiente();
    if (!d || !f) return;
    await this.ejecutar(
      () => this.servicio.cambiarFichero(d.factura.id, f),
      'tesoreria.facturas.fichero_guardado',
    );
    if (!this.error()) this.ficheroPendiente.set(null);
  }
}
