import { ChangeDetectionStrategy, Component, inject, input, OnInit, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { CampoInvalido, ErrorApi, esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { DatosEntidad, EntidadesService, TIPOS_ENTIDAD, TipoEntidad } from './entidades.service';
import {
  aplicarErroresServidor,
  colorAccesible,
  textoONulo,
} from '../../../shared/formulario/formulario';

const MESES = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12] as const;

/** Comprobaciones del backend que afectan a varios campos: se muestran en uno de ellos. */
const ALIAS_CAMPOS: Record<string, string> = {
  inicioEjercicioExiste: 'inicioEjercicioDia',
  acreedorCoincideConCif: 'acreedorSepa',
};

/**
 * Alta y edición de una entidad (S08). Sin `id` es un alta (se elige el tipo, que luego no cambia);
 * con `id`, edición de los datos.
 */
@Component({
  selector: 'mn-entidad-formulario',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './entidad-formulario.html',
  styleUrl: './entidades.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EntidadFormularioPagina implements OnInit {
  private readonly servicio = inject(EntidadesService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder).nonNullable;

  /** Identificador de la ruta `:id/editar`; vacío en el alta. */
  readonly id = input<string>();

  protected readonly tipos = TIPOS_ENTIDAD;
  protected readonly meses = MESES;
  protected readonly estado = signal<Estado>('listo');
  protected readonly enviando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresSueltos = signal<CampoInvalido[]>([]);

  protected readonly formulario = this.fb.group({
    tipo: this.fb.control<TipoEntidad>('CORPORACION', Validators.required),
    finPrueba: [''],
    nombre: ['', [Validators.required, Validators.maxLength(200)]],
    cif: ['', Validators.maxLength(20)],
    direccion: ['', Validators.maxLength(200)],
    localidad: ['', Validators.maxLength(100)],
    provincia: ['', Validators.maxLength(100)],
    codigoPostal: ['', Validators.pattern(/^[0-9]{5}$/)],
    telefono: ['', Validators.pattern(/^\+?[0-9 ]{9,20}$/)],
    emailContacto: ['', [Validators.email, Validators.maxLength(254)]],
    colorPrimario: ['', colorAccesible],
    colorSecundario: ['', colorAccesible],
    iban: ['', Validators.maxLength(50)],
    acreedorSepa: ['', Validators.maxLength(40)],
    inicioEjercicioMes: [1, [Validators.required, Validators.min(1), Validators.max(12)]],
    inicioEjercicioDia: [1, [Validators.required, Validators.min(1), Validators.max(31)]],
  });

  protected get esAlta(): boolean {
    return !this.id();
  }

  ngOnInit(): void {
    const id = this.id();
    if (id) void this.cargar(id);
  }

  protected async cargar(id: string): Promise<void> {
    this.estado.set('cargando');
    try {
      const ficha = await this.servicio.ver(id);
      const d = ficha.entidad.datos;
      this.formulario.patchValue({
        tipo: ficha.entidad.tipo,
        nombre: d.nombre,
        cif: d.cif ?? '',
        direccion: d.direccion ?? '',
        localidad: d.localidad ?? '',
        provincia: d.provincia ?? '',
        codigoPostal: d.codigoPostal ?? '',
        telefono: d.telefono ?? '',
        emailContacto: d.emailContacto ?? '',
        colorPrimario: d.colorPrimario ?? '',
        colorSecundario: d.colorSecundario ?? '',
        iban: d.iban ?? '',
        acreedorSepa: d.acreedorSepa ?? '',
        inicioEjercicioMes: d.inicioEjercicioMes,
        inicioEjercicioDia: d.inicioEjercicioDia,
      });
      this.formulario.controls.tipo.disable();
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected reintentar(): void {
    const id = this.id();
    if (id) void this.cargar(id);
  }

  protected async guardar(): Promise<void> {
    if (this.enviando()) return;
    this.error.set(null);
    this.erroresSueltos.set([]);
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      this.error.set('plataforma.entidades.revisar');
      return;
    }
    this.enviando.set(true);
    try {
      const id = this.id();
      const ficha = id
        ? await this.servicio.modificar(id, this.datos())
        : await this.servicio.crear({
            tipo: this.formulario.controls.tipo.value,
            finPrueba: textoONulo(this.formulario.controls.finPrueba.value),
            datos: this.datos(),
          });
      await this.router.navigate(['/plataforma/entidades', ficha.entidad.id]);
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.enviando.set(false);
    }
  }

  /** Mensaje de error de un campo, en orden de prioridad. */
  protected errorDe(nombre: keyof typeof this.formulario.controls): string | null {
    const control = this.formulario.controls[nombre];
    if (!control.touched || !control.errors) return null;
    const e = control.errors;
    if (e['servidor']) return null;
    if (e['required']) return 'plataforma.entidades.error.obligatorio';
    if (e['contraste']) return 'plataforma.entidades.error.contraste';
    if (e['formatoColor']) return 'plataforma.entidades.error.color';
    if (e['email']) return 'plataforma.entidades.error.email';
    return 'plataforma.entidades.error.formato';
  }

  /** Mensaje del backend para el campo, si lo hay. */
  protected errorServidor(nombre: keyof typeof this.formulario.controls): string | null {
    const valor = this.formulario.controls[nombre].errors?.['servidor'];
    return typeof valor === 'string' ? valor : null;
  }

  private datos(): DatosEntidad {
    const v = this.formulario.getRawValue();
    return {
      nombre: v.nombre.trim(),
      cif: textoONulo(v.cif),
      direccion: textoONulo(v.direccion),
      localidad: textoONulo(v.localidad),
      provincia: textoONulo(v.provincia),
      codigoPostal: textoONulo(v.codigoPostal),
      telefono: textoONulo(v.telefono),
      emailContacto: textoONulo(v.emailContacto),
      colorPrimario: textoONulo(v.colorPrimario),
      colorSecundario: textoONulo(v.colorSecundario),
      iban: textoONulo(v.iban),
      acreedorSepa: textoONulo(v.acreedorSepa),
      inicioEjercicioMes: Number(v.inicioEjercicioMes),
      inicioEjercicioDia: Number(v.inicioEjercicioDia),
    };
  }

  private mostrarError(e: unknown): void {
    if (!esErrorApi(e)) {
      this.error.set('errores.desconocido');
      return;
    }
    const error = e as ErrorApi;
    if (error.codigo === 'validacion') {
      const controles = this.formulario.controls as Record<string, AbstractControl>;
      this.erroresSueltos.set(
        aplicarErroresServidor(error.campos, (n) => controles[ALIAS_CAMPOS[n] ?? n] ?? null),
      );
      this.error.set('plataforma.entidades.revisar');
    } else if (error.codigo === 'conflicto') {
      this.error.set('plataforma.entidades.cif_repetido');
    } else {
      this.error.set(error.clave);
    }
  }
}
