import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { CampoInvalido, ErrorApi, esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { aplicarErroresServidor, textoONulo } from '../../../shared/formulario/formulario';
import { correoValido } from '../../plataforma/entidades/invitaciones-entidad';
import { fechaHora } from '../../plataforma/entidades/invitaciones.service';
import { UsuarioEntidad, UsuariosService } from '../usuarios/usuarios.service';
import {
  CategoriaCuota,
  CensoService,
  DatosHermano,
  FichaHermano,
  HermanoReferencia,
  Sexo,
  nombreCompleto,
} from './censo.service';
import { HistorialHermano } from './historial-hermano';
import { CobroIngreso } from '../tesoreria/cobro-ingreso';
import { CuotaHermanoSeccion } from '../tesoreria/cuota-hermano';
import { CuotasVista, TesoreriaService, hoyIso, sumarMeses } from '../tesoreria/tesoreria.service';
import { MandatoHermano } from './mandato-hermano';
import { ProteccionDatosHermano } from './proteccion-datos-hermano';
import { dniValido, ibanValido } from './validadores';

const SEXOS: readonly Sexo[] = ['MUJER', 'HOMBRE', 'OTRO'];

/**
 * Ficha de hermano (S15): alta, consulta y edición, con el IBAN siempre enmascarado. Desde la ficha se
 * da acceso a la aplicación (invitación al correo de la ficha) o se vincula a una persona que ya
 * entra, si además se tiene `ACCESOS:EDITAR`. Sin `CENSO:EDITAR` el formulario es de solo lectura.
 * Las altas, bajas y la antigüedad (S16) están en {@link HistorialHermano}. La categoría de cuota y el
 * pagador (S17) van en el formulario; el mandato SEPA, en {@link MandatoHermano}.
 */
@Component({
  selector: 'mn-ficha-hermano',
  imports: [
    EstadoContenido,
    HistorialHermano,
    MandatoHermano,
    ProteccionDatosHermano,
    CobroIngreso,
    CuotaHermanoSeccion,
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './ficha-hermano.html',
  styleUrl: './ficha-hermano.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FichaHermanoPagina implements OnInit {
  private readonly servicio = inject(CensoService);
  private readonly usuarios = inject(UsuariosService);
  private readonly sesion = inject(SesionService);
  private readonly tesoreria = inject(TesoreriaService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder).nonNullable;

  /** Identificador de la ficha (de la ruta); sin él, es un alta. */
  readonly id = input<string>();

  protected readonly sexos = SEXOS;
  protected readonly fechaHora = fechaHora;
  protected readonly nombreCompleto = nombreCompleto;

  protected readonly esAlta = computed(() => !this.id());
  /** Una ficha con los datos suprimidos (S44) ya no se edita. */
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('CENSO:EDITAR') && !this.ficha()?.supresion;
  });
  /** Suprimir datos (S44) no se deshace: exige además `CONFIGURACION:EDITAR`. */
  protected readonly puedeSuprimir = computed(() => {
    this.sesion.yo();
    return (
      this.sesion.tienePermiso('CENSO:EDITAR') && this.sesion.tienePermiso('CONFIGURACION:EDITAR')
    );
  });
  /** Dar o quitar acceso exige editar el censo y los accesos. */

  protected readonly puedeGestionarAcceso = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('CENSO:EDITAR') && this.sesion.tienePermiso('ACCESOS:EDITAR');
  });

  protected readonly estado = signal<Estado>('cargando');
  protected readonly ficha = signal<FichaHermano | null>(null);
  protected readonly enviando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresSueltos = signal<CampoInvalido[]>([]);
  protected readonly aviso = signal<string | null>(null);

  protected readonly formulario = this.fb.group({
    numero: [null as number | null, [Validators.min(1), Validators.max(9_999_999)]],
    nombre: ['', [Validators.required, Validators.maxLength(100)]],
    apellido1: ['', [Validators.required, Validators.maxLength(100)]],
    apellido2: ['', [Validators.maxLength(100)]],
    dni: ['', [dniValido, Validators.maxLength(20)]],
    fechaNacimiento: [''],
    sexo: ['' as Sexo | ''],
    fechaAlta: [''],
    email: ['', [correoValido, Validators.maxLength(254)]],
    telefono: ['', [Validators.pattern(/^[0-9 +().-]*$/), Validators.maxLength(30)]],
    direccion: ['', [Validators.maxLength(200)]],
    codigoPostal: ['', [Validators.pattern(/^[0-9A-Za-z -]*$/), Validators.maxLength(10)]],
    localidad: ['', [Validators.maxLength(100)]],
    provincia: ['', [Validators.maxLength(100)]],
    iban: ['', [ibanValido, Validators.maxLength(42)]],
    quitarIban: [false],
    observaciones: ['', [Validators.maxLength(2000)]],
    categoriaId: [''],
    pagadorId: [''],
  });

  // --- Cuota y pago (S17)
  protected readonly categorias = signal<CategoriaCuota[]>([]);
  /** Categorías que se pueden elegir: las activas y la que ya tiene la ficha. */
  protected readonly categoriasElegibles = computed(() => {
    const actual = this.ficha()?.categoria?.id;
    return this.categorias().filter((c) => c.activa || c.id === actual);
  });
  protected readonly pagadorElegido = signal<HermanoReferencia | null>(null);
  protected readonly buscandoPagador = signal(false);
  protected readonly candidatosPagador = signal<HermanoReferencia[] | null>(null);
  protected readonly textoPagador = this.fb.control('', [Validators.maxLength(100)]);

  // --- Cuota de ingreso en el alta (S50)
  /** Cuotas de la entidad, solo en un alta con `TESORERIA:EDITAR` y la cuota de ingreso activada. */
  protected readonly cuotas = signal<CuotasVista | null>(null);
  private readonly camposIngreso = viewChild(CobroIngreso);
  private readonly valores = toSignal(this.formulario.valueChanges);
  private readonly fechaAlta = computed(() => this.valores()?.fechaAlta || hoyIso());
  private readonly decidido = signal<boolean | null>(null);
  /** Se ofrece marcada en un alta de los últimos tres meses; al pasar al censo a alguien antiguo, no. */
  protected readonly cobrarIngreso = computed(
    () => this.decidido() ?? sumarMeses(this.fechaAlta(), 3) >= hoyIso(),
  );
  /** La del alta, salvo que quede fuera de los ejercicios en los que se puede cobrar. */
  protected readonly fechaIngreso = computed(() => {
    const c = this.cuotas();
    return c && this.fechaAlta() < sumarMeses(c.inicio, -12) ? hoyIso() : this.fechaAlta();
  });
  protected readonly ingresoPorBanco = computed(
    () => !!this.valores()?.iban?.trim() || !!this.valores()?.pagadorId,
  );

  // --- Acceso
  protected readonly ocupadoAcceso = signal(false);
  protected readonly errorAcceso = signal<string | null>(null);
  protected readonly avisoAcceso = signal<string | null>(null);
  protected readonly vinculando = signal(false);
  protected readonly candidatos = signal<UsuarioEntidad[]>([]);
  protected readonly membresiaElegida = this.fb.control('', [Validators.required]);
  protected readonly confirmandoDesvincular = signal(false);

  ngOnInit(): void {
    // Viene de dar de alta: cómo fue el cobro de la cuota de ingreso.
    const ingreso: unknown = (history.state as { ingreso?: unknown } | null)?.ingreso;
    if (this.id() && ingreso === 'cobrada') this.aviso.set('censo.ingreso.cobrada');
    if (this.id() && ingreso === 'fallo') this.error.set('censo.ingreso.fallo');
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const id = this.id();
      this.categorias.set(await this.servicio.categorias());
      if (id) {
        this.mostrar(await this.servicio.ver(id));
        if (!this.puedeEditar()) this.formulario.disable();
      } else {
        const numero = await this.servicio.siguienteNumero();
        this.formulario.reset();
        this.formulario.controls.numero.setValue(numero);
        this.formulario.controls.categoriaId.setValue(
          this.categorias().find((c) => c.porDefecto)?.id ?? '',
        );
        this.pagadorElegido.set(null);
        await this.cargarIngreso();
      }
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  private async cargarIngreso(): Promise<void> {
    if (!this.sesion.tienePermiso('TESORERIA:EDITAR')) return;
    try {
      const cuotas = await this.tesoreria.cuotas();
      this.cuotas.set(cuotas.ingreso.activa ? cuotas : null);
    } catch {
      // Sin ella se puede dar de alta igual y cobrarla después desde la ficha.
      this.cuotas.set(null);
    }
  }

  protected decidirIngreso(cobrar: boolean): void {
    this.decidido.set(cobrar);
  }

  protected async guardar(): Promise<void> {
    if (this.enviando() || !this.puedeEditar()) return;
    this.error.set(null);
    this.aviso.set(null);
    this.erroresSueltos.set([]);
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      this.error.set('censo.ficha.revisar');
      return;
    }
    const conIngreso = this.esAlta() && this.cuotas() !== null && this.cobrarIngreso();
    const ingreso = conIngreso ? (this.camposIngreso()?.leer() ?? null) : null;
    if (conIngreso && !ingreso) {
      this.error.set('censo.ficha.revisar');
      return;
    }
    this.enviando.set(true);
    try {
      const id = this.id();
      if (id) {
        this.mostrar(await this.servicio.guardar(id, this.datos()));
        this.aviso.set('censo.ficha.guardada');
      } else {
        const creada = await this.servicio.crear(this.datos());
        if (ingreso) {
          // La ficha ya está creada: si el cobro falla, se abre igual y se avisa para cobrarla desde allí.
          const resultado = await this.tesoreria
            .cobrarIngreso(creada.id, { ...ingreso, previas: 0 })
            .then(() => 'cobrada')
            .catch(() => 'fallo');
          await this.router.navigate(['/gestion/censo', creada.id], {
            state: { ingreso: resultado },
          });
        } else {
          await this.router.navigate(['/gestion/censo', creada.id]);
        }
      }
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
    if (e['dni']) return 'censo.error.dni';
    if (e['iban']) return 'censo.error.iban';
    if (e['email']) return 'plataforma.entidades.error.email';
    return 'plataforma.entidades.error.formato';
  }

  /** Mensaje del backend para el campo, si lo hay. */
  protected errorServidor(nombre: keyof typeof this.formulario.controls): string | null {
    const valor = this.formulario.controls[nombre].errors?.['servidor'];
    return typeof valor === 'string' ? valor : null;
  }

  // --- Acceso a la aplicación --------------------------------------------------------------------

  protected async darAcceso(): Promise<void> {
    const ficha = this.ficha();
    if (!ficha) return;
    await this.accionAcceso(async () => {
      const invitacion = await this.servicio.darAcceso(ficha.id, []);
      this.avisoAcceso.set(
        invitacion.envio === 'FALLIDA'
          ? 'plataforma.invitaciones.fallida'
          : 'censo.acceso_ficha.invitacion_enviada',
      );
    });
  }

  protected async empezarVincular(): Promise<void> {
    this.errorAcceso.set(null);
    this.avisoAcceso.set(null);
    this.membresiaElegida.reset();
    try {
      const pagina = await this.usuarios.listar('', 0, true);
      this.candidatos.set(pagina.elementos);
      this.vinculando.set(true);
    } catch (e) {
      this.errorAcceso.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    }
  }

  protected cancelarVincular(): void {
    this.vinculando.set(false);
  }

  protected async vincular(): Promise<void> {
    const ficha = this.ficha();
    if (!ficha || this.membresiaElegida.invalid) {
      this.membresiaElegida.markAsTouched();
      return;
    }
    await this.accionAcceso(async () => {
      await this.servicio.vincular(ficha.id, this.membresiaElegida.value);
      this.vinculando.set(false);
      this.avisoAcceso.set('censo.acceso_ficha.vinculada');
    });
  }

  protected pedirDesvincular(): void {
    this.errorAcceso.set(null);
    this.avisoAcceso.set(null);
    this.confirmandoDesvincular.set(true);
  }

  protected cancelarDesvincular(): void {
    this.confirmandoDesvincular.set(false);
  }

  protected async desvincular(): Promise<void> {
    const ficha = this.ficha();
    if (!ficha) return;
    await this.accionAcceso(async () => {
      await this.servicio.desvincular(ficha.id);
      this.confirmandoDesvincular.set(false);
      this.avisoAcceso.set('censo.acceso_ficha.desvinculada');
    });
  }

  // --- Pagador (S17) -----------------------------------------------------------------------------

  /** Busca hermanos de alta por nombre o número para elegir pagador (sin la propia ficha). */
  protected async buscarPagador(): Promise<void> {
    const texto = this.textoPagador.value.trim();
    if (!texto || this.buscandoPagador()) return;
    this.buscandoPagador.set(true);
    try {
      const pagina = await this.servicio.listar(texto, 0, 'ACTIVO');
      this.candidatosPagador.set(
        pagina.elementos
          .filter((h) => h.id !== this.id())
          .slice(0, 8)
          .map((h) => ({
            id: h.id,
            numero: h.numero,
            nombre: h.nombre,
            apellido1: h.apellido1,
            apellido2: h.apellido2,
            estado: h.estado,
          })),
      );
    } catch {
      this.candidatosPagador.set([]);
    } finally {
      this.buscandoPagador.set(false);
    }
  }

  protected elegirPagador(h: HermanoReferencia): void {
    this.pagadorElegido.set(h);
    this.formulario.controls.pagadorId.setValue(h.id);
    this.formulario.controls.pagadorId.markAsDirty();
    this.candidatosPagador.set(null);
    this.textoPagador.reset('');
  }

  protected quitarPagador(): void {
    this.pagadorElegido.set(null);
    this.formulario.controls.pagadorId.setValue('');
    this.formulario.controls.pagadorId.markAsDirty();
  }

  /** Tras registrar, corregir o cancelar un mandato: cambian los avisos de cobro. */
  protected async alCambiarMandato(): Promise<void> {
    const id = this.id();
    if (!id) return;
    try {
      const ficha = await this.servicio.ver(id);
      this.ficha.set(ficha);
    } catch {
      // La ficha sigue mostrando lo anterior; el mandato ya se ve actualizado en su sección.
    }
  }

  // --- Altas y bajas (S16) -----------------------------------------------------------------------

  /** Tras una baja, un reingreso o una corrección: cambian el estado, la fecha de alta y el acceso. */
  protected alCambiarHistorial(ficha: FichaHermano): void {
    this.ficha.set(ficha);
    // Una baja deja sin pagador a quienes dependían de esta ficha y cancela su mandato.
    this.pagadorElegido.set(ficha.pagador);
    this.formulario.controls.fechaAlta.reset(ficha.fechaAlta);
    if (!this.puedeEditar()) this.formulario.controls.fechaAlta.disable();
  }

  /** Tras suprimir sus datos (S44): la ficha queda reducida y de solo lectura. */
  protected alSuprimir(ficha: FichaHermano): void {
    this.mostrar(ficha);
    this.formulario.disable();
  }

  protected nombreUsuario(u: UsuarioEntidad): string {
    return u.nombre && u.email ? `${u.nombre} (${u.email})` : (u.nombre ?? u.email ?? '');
  }

  // --- Utilidades --------------------------------------------------------------------------------

  private async accionAcceso(hacer: () => Promise<void>): Promise<void> {
    const ficha = this.ficha();
    if (this.ocupadoAcceso() || !ficha) return;
    this.errorAcceso.set(null);
    this.avisoAcceso.set(null);
    this.ocupadoAcceso.set(true);
    try {
      await hacer();
      this.ficha.set(await this.servicio.ver(ficha.id));
    } catch (e) {
      this.errorAcceso.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupadoAcceso.set(false);
    }
  }

  private mostrar(ficha: FichaHermano): void {
    this.ficha.set(ficha);
    this.formulario.reset({
      numero: ficha.numero,
      nombre: ficha.nombre,
      apellido1: ficha.apellido1,
      apellido2: ficha.apellido2 ?? '',
      dni: ficha.dni ?? '',
      fechaNacimiento: ficha.fechaNacimiento ?? '',
      sexo: ficha.sexo ?? '',
      fechaAlta: ficha.fechaAlta,
      email: ficha.email ?? '',
      telefono: ficha.telefono ?? '',
      direccion: ficha.direccion ?? '',
      codigoPostal: ficha.codigoPostal ?? '',
      localidad: ficha.localidad ?? '',
      provincia: ficha.provincia ?? '',
      iban: '',
      quitarIban: false,
      observaciones: ficha.observaciones ?? '',
      categoriaId: ficha.categoria?.id ?? '',
      pagadorId: ficha.pagador?.id ?? '',
    });
    this.pagadorElegido.set(ficha.pagador);
    this.candidatosPagador.set(null);
  }

  private datos(): DatosHermano {
    const v = this.formulario.getRawValue();
    return {
      numero: v.numero === null || String(v.numero) === '' ? null : Number(v.numero),
      nombre: v.nombre.trim(),
      apellido1: v.apellido1.trim(),
      apellido2: textoONulo(v.apellido2),
      dni: textoONulo(v.dni),
      fechaNacimiento: textoONulo(v.fechaNacimiento),
      sexo: v.sexo === '' ? null : v.sexo,
      fechaAlta: textoONulo(v.fechaAlta),
      email: textoONulo(v.email),
      telefono: textoONulo(v.telefono),
      direccion: textoONulo(v.direccion),
      codigoPostal: textoONulo(v.codigoPostal),
      localidad: textoONulo(v.localidad),
      provincia: textoONulo(v.provincia),
      iban: v.quitarIban ? null : textoONulo(v.iban),
      quitarIban: v.quitarIban,
      observaciones: textoONulo(v.observaciones),
      categoriaId: textoONulo(v.categoriaId),
      pagadorId: textoONulo(v.pagadorId),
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
      this.erroresSueltos.set(aplicarErroresServidor(error.campos, (n) => controles[n] ?? null));
      this.error.set('censo.ficha.revisar');
    } else {
      this.error.set(error.clave);
    }
  }
}
