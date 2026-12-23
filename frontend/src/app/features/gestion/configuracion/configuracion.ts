import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { TranslatePipe } from '@ngx-translate/core';
import { startWith } from 'rxjs';
import { CampoInvalido, ErrorApi, esErrorApi } from '../../../core/api/error-api';
import { RouterLink } from '@angular/router';
import { SesionService } from '../../../core/sesion/sesion.service';
import { TerminoPipe } from '../../../core/terminologia/terminologia';
import { ModuloOpcional } from '../../../core/sesion/yo';
import { COLORES_POR_DEFECTO } from '../../../core/tema/tema.service';
import { textoSobre } from '../../../core/tema/contraste';
import { ReglaAntiguedad } from '../censo/censo.service';
import { SuscripcionPropiaBloque } from './suscripcion-propia';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  aplicarErroresServidor,
  colorAccesible,
  textoONulo,
} from '../../../shared/formulario/formulario';
import {
  CambiosConfiguracion,
  ConfiguracionEntidad,
  ConfiguracionService,
} from './configuracion.service';

const MESES = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12] as const;

/** Comprobaciones del backend que afectan a varios campos: se muestran en uno de ellos. */
const ALIAS_CAMPOS: Record<string, string> = { inicioEjercicioExiste: 'inicioEjercicioDia' };

/**
 * Configuración de la entidad activa (S10): datos de contacto, correo de respuesta, logotipo y
 * colores con vista previa, banco y ejercicio, nombre de la sede (S11) y módulos opcionales. Tras cada cambio se recarga la
 * sesión para que el tema, el logotipo y el menú se vean al momento.
 */
@Component({
  selector: 'mn-configuracion',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatSlideToggleModule,
    ReactiveFormsModule,
    RouterLink,
    SuscripcionPropiaBloque,
    TerminoPipe,
    TranslatePipe,
  ],
  templateUrl: './configuracion.html',
  styleUrl: './configuracion.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConfiguracionPagina implements OnInit {
  private readonly servicio = inject(ConfiguracionService);
  private readonly sesion = inject(SesionService);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly meses = MESES;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly config = signal<ConfiguracionEntidad | null>(null);
  protected readonly enviando = signal(false);
  protected readonly guardado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresSueltos = signal<CampoInvalido[]>([]);
  protected readonly subiendo = signal(false);
  protected readonly errorLogotipo = signal<string | null>(null);
  protected readonly errorModulo = signal<string | null>(null);
  /** Módulo pendiente de confirmar su desactivación. */
  protected readonly desactivando = signal<ModuloOpcional | null>(null);

  // --- Regla de antigüedad (S16)
  protected readonly reglas: readonly ReglaAntiguedad[] = [
    'PERIODO_ACTUAL',
    'SUMA_PERIODOS',
    'PRIMERA_ALTA',
  ];
  protected readonly reglaElegida = this.fb.control('PERIODO_ACTUAL' as ReglaAntiguedad);
  protected readonly cambiandoRegla = signal(false);
  protected readonly errorRegla = signal<string | null>(null);
  protected readonly reglaGuardada = signal(false);
  protected readonly cambiandoModulo = signal(false);
  protected readonly descargandoRegistro = signal(false);
  protected readonly errorRegistro = signal<string | null>(null);

  /** Solo con `CONFIGURACION:EDITAR` se puede cambiar algo; con `VER`, la pantalla es de consulta. */
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('CONFIGURACION:EDITAR');
  });

  protected readonly formulario = this.fb.group({
    direccion: ['', Validators.maxLength(200)],
    localidad: ['', Validators.maxLength(100)],
    provincia: ['', Validators.maxLength(100)],
    codigoPostal: ['', Validators.pattern(/^[0-9]{5}$/)],
    telefono: ['', Validators.pattern(/^\+?[0-9 ]{9,20}$/)],
    emailContacto: ['', [Validators.email, Validators.maxLength(254)]],
    emailRespuesta: ['', [Validators.email, Validators.maxLength(254)]],
    colorPrimario: ['', colorAccesible],
    colorSecundario: ['', colorAccesible],
    iban: ['', Validators.maxLength(50)],
    quitarIban: [false],
    acreedorSepa: ['', Validators.maxLength(40)],
    inicioEjercicioMes: [1, [Validators.required, Validators.min(1), Validators.max(12)]],
    inicioEjercicioDia: [1, [Validators.required, Validators.min(1), Validators.max(31)]],
    nombreSede: ['', Validators.maxLength(60)],
  });

  private readonly colores = toSignal(
    this.formulario.valueChanges.pipe(startWith(this.formulario.getRawValue())),
  );

  /** Colores de la vista previa: los del formulario si son válidos; si no, los de Mananta. */
  protected readonly vistaPrevia = computed(() => {
    this.colores();
    const c = this.formulario.controls;
    const primario =
      c.colorPrimario.valid && c.colorPrimario.value.trim()
        ? c.colorPrimario.value.trim()
        : COLORES_POR_DEFECTO.primario;
    const secundario =
      c.colorSecundario.valid && c.colorSecundario.value.trim()
        ? c.colorSecundario.value.trim()
        : COLORES_POR_DEFECTO.secundario;
    return {
      primario,
      sobrePrimario: textoSobre(primario),
      secundario,
      sobreSecundario: textoSobre(secundario),
    };
  });

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.mostrar(await this.servicio.ver());
      if (!this.puedeEditar()) this.formulario.disable();
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected async guardar(): Promise<void> {
    if (this.enviando() || !this.puedeEditar()) return;
    this.error.set(null);
    this.guardado.set(false);
    this.erroresSueltos.set([]);
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      this.error.set('configuracion.revisar');
      return;
    }
    this.enviando.set(true);
    try {
      this.mostrar(await this.servicio.guardar(this.cambios()));
      this.guardado.set(true);
      await this.sesion.recargar();
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.enviando.set(false);
    }
  }

  protected async subirLogotipo(evento: Event): Promise<void> {
    const entrada = evento.target as HTMLInputElement;
    const fichero = entrada.files?.[0];
    if (!fichero || this.subiendo()) return;
    await this.cambiarLogotipo(() => this.servicio.subirLogotipo(fichero));
    entrada.value = '';
  }

  protected quitarLogotipo(): Promise<void> {
    return this.cambiarLogotipo(() => this.servicio.quitarLogotipo());
  }

  /** Activar es inmediato; desactivar pide confirmación porque deja de verse para todos. */
  protected alternarModulo(modulo: ModuloOpcional, activo: boolean): void {
    this.errorModulo.set(null);
    if (activo) {
      this.desactivando.set(null);
      void this.cambiarModulo(modulo, true);
    } else {
      this.desactivando.set(modulo);
    }
  }

  protected confirmarDesactivar(): void {
    const modulo = this.desactivando();
    if (modulo) void this.cambiarModulo(modulo, false);
  }

  protected cancelarDesactivar(): void {
    this.desactivando.set(null);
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

  private async cambiarLogotipo(accion: () => Promise<ConfiguracionEntidad>): Promise<void> {
    this.errorLogotipo.set(null);
    this.subiendo.set(true);
    try {
      this.config.set(await accion());
      await this.sesion.recargar();
    } catch (e) {
      this.errorLogotipo.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.subiendo.set(false);
    }
  }

  protected async guardarRegla(): Promise<void> {
    if (this.cambiandoRegla() || !this.puedeEditar()) return;
    this.errorRegla.set(null);
    this.reglaGuardada.set(false);
    this.cambiandoRegla.set(true);
    try {
      const config = await this.servicio.cambiarReglaAntiguedad(this.reglaElegida.value);
      this.config.set(config);
      this.reglaElegida.setValue(config.reglaAntiguedad);
      this.reglaGuardada.set(true);
    } catch (e) {
      this.errorRegla.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.cambiandoRegla.set(false);
    }
  }

  private async cambiarModulo(modulo: ModuloOpcional, activo: boolean): Promise<void> {
    this.cambiandoModulo.set(true);
    try {
      this.config.set(await this.servicio.cambiarModulo(modulo, activo));
      this.desactivando.set(null);
      await this.sesion.recargar();
    } catch (e) {
      this.errorModulo.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.cambiandoModulo.set(false);
    }
  }

  private mostrar(config: ConfiguracionEntidad): void {
    this.config.set(config);
    this.reglaElegida.setValue(config.reglaAntiguedad);
    if (!this.puedeEditar()) this.reglaElegida.disable();
    this.formulario.reset({
      direccion: config.direccion ?? '',
      localidad: config.localidad ?? '',
      provincia: config.provincia ?? '',
      codigoPostal: config.codigoPostal ?? '',
      telefono: config.telefono ?? '',
      emailContacto: config.emailContacto ?? '',
      emailRespuesta: config.emailRespuesta ?? '',
      colorPrimario: config.colorPrimario ?? '',
      colorSecundario: config.colorSecundario ?? '',
      iban: '',
      quitarIban: false,
      acreedorSepa: config.acreedorSepa ?? '',
      inicioEjercicioMes: config.inicioEjercicioMes,
      inicioEjercicioDia: config.inicioEjercicioDia,
      nombreSede: config.nombreSede ?? '',
    });
  }

  private cambios(): CambiosConfiguracion {
    const v = this.formulario.getRawValue();
    return {
      direccion: textoONulo(v.direccion),
      localidad: textoONulo(v.localidad),
      provincia: textoONulo(v.provincia),
      codigoPostal: textoONulo(v.codigoPostal),
      telefono: textoONulo(v.telefono),
      emailContacto: textoONulo(v.emailContacto),
      emailRespuesta: textoONulo(v.emailRespuesta),
      colorPrimario: textoONulo(v.colorPrimario),
      colorSecundario: textoONulo(v.colorSecundario),
      iban: v.quitarIban ? null : textoONulo(v.iban),
      quitarIban: v.quitarIban,
      acreedorSepa: textoONulo(v.acreedorSepa),
      inicioEjercicioMes: Number(v.inicioEjercicioMes),
      inicioEjercicioDia: Number(v.inicioEjercicioDia),
      nombreSede: textoONulo(v.nombreSede),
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
      this.error.set('configuracion.revisar');
    } else {
      this.error.set(error.clave);
    }
  }

  /** Registro de actividades de tratamiento (S44), generado con los datos y módulos de la entidad. */
  protected async descargarRegistro(): Promise<void> {
    if (this.descargandoRegistro()) return;
    this.errorRegistro.set(null);
    this.descargandoRegistro.set(true);
    try {
      await this.servicio.descargarRegistroActividades();
    } catch (e) {
      this.errorRegistro.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.descargandoRegistro.set(false);
    }
  }
}
