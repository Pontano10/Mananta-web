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
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  CuentaTesoreria,
  DatosCuenta,
  LibroService,
  TIPOS_CUENTA,
  TipoCuenta,
  UsoCuenta,
} from './libro.service';
import { euros, importeEditable, textoAImporte } from './tesoreria.service';
import { Enfocar } from '../../../shared/enfocar/enfocar';

/** Cuentas de caja y bancos con su saldo, saldo de apertura y uso para los cobros (S33). */
@Component({
  selector: 'mn-cuentas-tesoreria',
  imports: [
    Enfocar,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './cuentas.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CuentasPagina implements OnInit {
  private readonly servicio = inject(LibroService);
  private readonly sesion = inject(SesionService);

  protected readonly euros = euros;
  protected readonly tipos = TIPOS_CUENTA;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly cuentas = signal<CuentaTesoreria[]>([]);
  /** null: cerrado; 'nueva': alta; una cuenta: edición. */
  protected readonly editando = signal<CuentaTesoreria | 'nueva' | null>(null);
  protected readonly archivando = signal<CuentaTesoreria | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly aperturaEditable = computed(() => {
    const e = this.editando();
    return e === 'nueva' || (e !== null && e.aperturaEditable);
  });

  protected readonly formulario = new FormGroup({
    tipo: new FormControl<TipoCuenta>('BANCO', { nonNullable: true }),
    nombre: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(80)],
    }),
    iban: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(40)] }),
    quitarIban: new FormControl(false, { nonNullable: true }),
    uso: new FormControl<UsoCuenta | ''>('', { nonNullable: true }),
    codigoPgc: new FormControl('', {
      nonNullable: true,
      validators: [Validators.maxLength(10), Validators.pattern(/^\d*$/)],
    }),
    saldoApertura: new FormControl('0,00', { nonNullable: true }),
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const lista = await this.servicio.cuentas();
      this.cuentas.set(lista);
      this.estado.set(lista.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected nueva(): void {
    this.aviso.set(null);
    this.error.set(null);
    this.formulario.reset();
    this.editando.set('nueva');
  }

  protected editar(c: CuentaTesoreria): void {
    this.aviso.set(null);
    this.error.set(null);
    this.formulario.setValue({
      tipo: c.tipo,
      nombre: c.nombre,
      iban: '',
      quitarIban: false,
      uso: c.uso ?? '',
      codigoPgc: c.codigoPgc ?? '',
      saldoApertura: importeEditable(c.saldoApertura),
    });
    this.editando.set(c);
  }

  protected async guardar(): Promise<void> {
    const e = this.editando();
    if (!e || this.ocupado()) return;
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      this.error.set('tesoreria.comun.revisa');
      return;
    }
    const v = this.formulario.getRawValue();
    const saldo = v.saldoApertura.trim() ? textoAImporte(v.saldoApertura.replace(/^-/, '')) : 0;
    if (saldo === null) {
      this.error.set('tesoreria.libro.importe_no_valido');
      return;
    }
    const negativo = v.saldoApertura.trim().startsWith('-');
    const datos: DatosCuenta = {
      tipo: v.tipo,
      nombre: v.nombre.trim(),
      iban: v.iban.trim() || undefined,
      quitarIban: v.quitarIban || undefined,
      uso: v.uso || null,
      codigoPgc: v.codigoPgc.trim() || undefined,
      saldoApertura: negativo ? -saldo : saldo,
      version: e === 'nueva' ? undefined : e.version,
    };
    this.ocupado.set(true);
    this.error.set(null);
    try {
      if (e === 'nueva') {
        await this.servicio.crearCuenta(datos);
      } else {
        await this.servicio.modificarCuenta(e.id, datos);
      }
      this.editando.set(null);
      this.aviso.set('tesoreria.cuentas.guardada');
      await this.cargar();
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async archivar(c: CuentaTesoreria, archivada: boolean): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.archivarCuenta(c.id, archivada);
      this.archivando.set(null);
      this.aviso.set(archivada ? 'tesoreria.cuentas.archivada' : 'tesoreria.cuentas.recuperada');
      await this.cargar();
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
