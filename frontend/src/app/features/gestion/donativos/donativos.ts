import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Enfocar, enfocarPorId } from '../../../shared/enfocar/enfocar';
import { errorDe } from '../../../shared/formulario/formulario';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { hoyMadrid, importeDeTexto } from '../tesoreria/cobro-form';
import { euros, fechaCorta } from '../tesoreria/tesoreria.service';
import {
  Donante,
  Donativo,
  DonativosService,
  MedioDonativo,
  PaginaDonativos,
  TipoDonativo,
} from './donativos.service';
import { NavegacionDonativos } from './navegacion';

/** Años que se ofrecen en los filtros: el actual y los cinco anteriores. */
export function aniosRecientes(hoy: string = hoyMadrid()): number[] {
  const actual = Number(hoy.slice(0, 4));
  return Array.from({ length: 6 }, (_, i) => actual - i);
}

/** Importe en euros con hasta dos decimales («50», «12,50»); vacío lo controla `required` (E10). */
export function importeValido(control: AbstractControl): ValidationErrors | null {
  const valor = String(control.value ?? '').trim();
  if (!valor) return null;
  const importe = importeDeTexto(valor);
  return importe !== null && importe > 0 ? null : { importe: true };
}

/** Registro de donativos (S41): lista por año, alta y anulación. */
@Component({
  selector: 'mn-donativos',
  imports: [
    Enfocar,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    NavegacionDonativos,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './donativos.html',
  styleUrls: ['../tablon/tablon.scss', '../tesoreria/tesoreria.scss', './donativos.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DonativosPagina implements OnInit {
  private readonly servicio = inject(DonativosService);
  private readonly sesion = inject(SesionService);

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly errorDe = errorDe;
  /** La API respondió `anio_declarado`: se pide confirmar antes de repetir (E10). */
  protected readonly pideConfirmarDeclarado = signal(false);
  protected readonly hoy = hoyMadrid();
  protected readonly anios = aniosRecientes(this.hoy);
  protected readonly estado = signal<Estado>('cargando');
  protected readonly pagina = signal<PaginaDonativos | null>(null);
  protected readonly anio = signal<number>(this.anios[0]);
  protected readonly numeroPagina = signal(0);
  protected readonly nuevo = signal(false);
  protected readonly anulando = signal<Donativo | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly candidatos = signal<Donante[] | null>(null);
  protected readonly donante = signal<Donante | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('DONATIVOS:EDITAR');
  });
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.pagina();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });

  protected readonly formulario = new FormGroup({
    buscar: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(100)] }),
    fecha: new FormControl(this.hoy, { nonNullable: true, validators: [Validators.required] }),
    tipo: new FormControl<TipoDonativo>('DINERARIO', { nonNullable: true }),
    importe: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, importeValido],
    }),
    medio: new FormControl<MedioDonativo>('EFECTIVO', { nonNullable: true }),
    yaEnLibro: new FormControl(false, { nonNullable: true }),
    descripcion: new FormControl('', {
      nonNullable: true,
      validators: [Validators.maxLength(500)],
    }),
    documento: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(200)] }),
    concepto: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(200)] }),
  });
  protected readonly motivo = new FormGroup({
    motivo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(500)],
    }),
  });
  protected readonly tipo = signal<TipoDonativo>('DINERARIO');

  constructor() {
    const descripcion = this.formulario.controls.descripcion;
    this.formulario.controls.tipo.valueChanges
      .pipe(takeUntilDestroyed(inject(DestroyRef)))
      .subscribe((t) => {
        this.tipo.set(t);
        descripcion.setValidators(
          t === 'ESPECIE'
            ? [Validators.required, Validators.maxLength(500)]
            : [Validators.maxLength(500)],
        );
        descripcion.updateValueAndValidity();
      });
  }

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  private cargaActual = 0;

  protected async cargar(): Promise<void> {
    const carga = ++this.cargaActual;
    this.estado.set('cargando');
    try {
      const p = await this.servicio.donativos(this.anio(), null, this.numeroPagina());
      if (carga !== this.cargaActual) return;
      this.pagina.set(p);
      this.estado.set(p.total ? 'listo' : 'vacio');
    } catch {
      if (carga === this.cargaActual) this.estado.set('error');
    }
  }

  protected elegirAnio(valor: string): void {
    this.anio.set(Number(valor));
    this.numeroPagina.set(0);
    void this.cargar();
  }

  protected irA(delta: number): void {
    this.numeroPagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected abrirNuevo(): void {
    this.formulario.reset({ fecha: this.hoy, tipo: 'DINERARIO', medio: 'EFECTIVO' });
    this.donante.set(null);
    this.candidatos.set(null);
    this.error.set(null);
    this.aviso.set(null);
    this.anulando.set(null);
    this.pideConfirmarDeclarado.set(false);
    this.nuevo.set(true);
  }

  protected cancelarNuevo(): void {
    this.nuevo.set(false);
    enfocarPorId('don-nuevo');
  }

  protected cancelarAnular(): void {
    const d = this.anulando();
    this.anulando.set(null);
    if (d) enfocarPorId('anular-' + d.id);
  }

  protected async buscarDonantes(): Promise<void> {
    const texto = this.formulario.controls.buscar.value.trim();
    this.error.set(null);
    try {
      const p = await this.servicio.donantes(texto, false, 0);
      this.candidatos.set(p.elementos.slice(0, 20));
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    }
  }

  protected elegir(d: Donante): void {
    this.donante.set(d);
    this.candidatos.set(null);
  }

  protected async registrar(confirmarDeclarado = false): Promise<void> {
    if (this.ocupado()) return;
    const v = this.formulario.getRawValue();
    const donante = this.donante();
    const importe = importeDeTexto(v.importe);
    if (!donante) {
      this.error.set('donativos.registro.falta_donante');
      return;
    }
    if (this.formulario.invalid || importe === null) {
      this.formulario.markAllAsTouched();
      this.error.set('tesoreria.comun.revisa');
      return;
    }
    const dinerario = v.tipo === 'DINERARIO';
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.registrar({
        donanteId: donante.id,
        fecha: v.fecha,
        tipo: v.tipo,
        importe: importe.toFixed(2),
        medio: dinerario ? v.medio : null,
        yaEnLibro: dinerario && v.yaEnLibro,
        descripcion: dinerario ? null : v.descripcion.trim(),
        documento: dinerario ? null : v.documento.trim() || null,
        concepto: v.concepto.trim() || null,
        confirmarDeclarado,
      });
      this.nuevo.set(false);
      this.pideConfirmarDeclarado.set(false);
      this.aviso.set(
        dinerario && !v.yaEnLibro ? 'donativos.registro.creado_libro' : 'donativos.registro.creado',
      );
      enfocarPorId('don-aviso');
      await this.cargar();
    } catch (err) {
      this.tratarError(err);
    } finally {
      this.ocupado.set(false);
    }
  }

  protected abrirAnular(d: Donativo): void {
    this.motivo.reset();
    this.error.set(null);
    this.aviso.set(null);
    this.nuevo.set(false);
    this.pideConfirmarDeclarado.set(false);
    this.anulando.set(d);
  }

  protected async anular(confirmarDeclarado = false): Promise<void> {
    const d = this.anulando();
    if (!d || this.ocupado()) return;
    if (this.motivo.invalid) {
      this.motivo.markAllAsTouched();
      this.error.set('donativos.registro.falta_motivo');
      return;
    }
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.anular(d.id, this.motivo.getRawValue().motivo.trim(), confirmarDeclarado);
      this.anulando.set(null);
      this.pideConfirmarDeclarado.set(false);
      this.aviso.set('donativos.registro.anulado_ok');
      enfocarPorId('don-aviso');
      await this.cargar();
    } catch (err) {
      this.tratarError(err);
    } finally {
      this.ocupado.set(false);
    }
  }

  private tratarError(err: unknown): void {
    if (esErrorApi(err) && err.codigo === 'anio_declarado') {
      this.error.set(null);
      this.pideConfirmarDeclarado.set(true);
      return;
    }
    this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
  }
}
