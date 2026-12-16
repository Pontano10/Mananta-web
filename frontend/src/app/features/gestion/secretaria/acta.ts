import {
  ChangeDetectionStrategy,
  Component,
  HostListener,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { CampoInvalido, esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { EditorTexto } from '../../../shared/editor-texto/editor-texto';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { TextoFormato } from '../../../shared/texto-formato/texto-formato';
import { fechaHora } from '../../portal/portal.service';
import { ActaDetalle, ActasService, hoyEnMadrid, numeroActa } from './actas.service';
import { fechaLarga, hora } from './convocatorias.service';

type Confirmacion = 'aprobar' | 'borrar' | null;

/**
 * Redactar, aprobar y consultar un acta (S25). En borrador se edita con el editor de texto; al aprobarla
 * se numera y queda fija (solo admite diligencias). Los datos de la reunión vienen de la convocatoria.
 */
@Component({
  selector: 'mn-acta',
  imports: [
    EditorTexto,
    EstadoContenido,
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TextoFormato,
    TranslatePipe,
  ],
  templateUrl: './acta.html',
  styleUrls: ['../tablon/tablon.scss', './secretaria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ActaPagina implements OnInit {
  private readonly servicio = inject(ActasService);
  private readonly sesion = inject(SesionService);
  private readonly traductor = inject(TranslateService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder).nonNullable;

  /** Parámetro de la ruta. */
  readonly id = input.required<string>();

  protected readonly fechaLarga = fechaLarga;
  protected readonly fechaHora = fechaHora;
  protected readonly hora = hora;
  protected readonly numeroActa = numeroActa;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly acta = signal<ActaDetalle | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresCampos = signal<CampoInvalido[]>([]);
  protected readonly aviso = signal<string | null>(null);
  protected readonly confirmar = signal<Confirmacion>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('SECRETARIA:EDITAR');
  });
  protected readonly editable = computed(
    () => this.puedeEditar() && this.acta()?.estado === 'BORRADOR',
  );

  protected readonly formulario = this.fb.group({
    titulo: ['', [Validators.required, Validators.maxLength(200)]],
    cuerpo: [''],
    incluirAsistentes: [true],
  });
  protected readonly aprobacion = this.fb.group({
    fecha: [hoyEnMadrid(), [Validators.required]],
    aprobadaEn: ['', [Validators.maxLength(200)]],
  });
  protected readonly diligencia = this.fb.group({
    texto: ['', [Validators.required, Validators.maxLength(1000)]],
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  /** Avisa al cerrar o recargar la pestaña con cambios sin guardar. */
  @HostListener('window:beforeunload', ['$event'])
  protected alSalir(evento: BeforeUnloadEvent): void {
    if (this.hayCambios()) evento.preventDefault();
  }

  /** Para la guarda de la ruta: pregunta antes de salir con cambios sin guardar. */
  puedeSalir(): boolean {
    return (
      !this.hayCambios() ||
      window.confirm(this.traductor.instant('secretaria.acta.salir_sin_guardar'))
    );
  }

  protected hayCambios(): boolean {
    return this.editable() && this.formulario.dirty;
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.rellenar(await this.servicio.detalle(this.id()));
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected errorServidor(campo: string): string | null {
    return this.erroresCampos().find((c) => c.campo === campo)?.mensaje ?? null;
  }

  protected async guardar(): Promise<boolean> {
    const a = this.acta();
    if (!a || this.ocupado()) return false;
    this.formulario.markAllAsTouched();
    if (this.formulario.invalid) return false;
    this.ocupado.set(true);
    this.limpiar();
    try {
      const v = this.formulario.getRawValue();
      this.rellenar(
        await this.servicio.guardar(a.id, {
          titulo: v.titulo.trim(),
          cuerpo: v.cuerpo,
          incluirAsistentes: v.incluirAsistentes,
          version: a.version,
        }),
      );
      this.aviso.set('secretaria.acta.guardada');
      return true;
    } catch (e) {
      this.mostrarError(e);
      return false;
    } finally {
      this.ocupado.set(false);
    }
  }

  /** Abre la confirmación de aprobar; antes guarda lo que haya pendiente. */
  protected async pedirAprobar(): Promise<void> {
    if (this.formulario.dirty && !(await this.guardar())) return;
    this.aprobacion.reset({ fecha: hoyEnMadrid(), aprobadaEn: '' });
    this.confirmar.set('aprobar');
  }

  protected async aprobar(): Promise<void> {
    const a = this.acta();
    if (!a || this.ocupado()) return;
    this.aprobacion.markAllAsTouched();
    if (this.aprobacion.invalid) return;
    this.ocupado.set(true);
    this.limpiar();
    try {
      const v = this.aprobacion.getRawValue();
      this.rellenar(await this.servicio.aprobar(a.id, v.fecha, v.aprobadaEn.trim() || null));
      this.confirmar.set(null);
      this.aviso.set('secretaria.acta.aprobada');
    } catch (e) {
      this.mostrarError(e);
      if (esErrorApi(e) && e.codigo === 'acta_aprobada') {
        this.confirmar.set(null);
        await this.cargar();
      }
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async borrar(): Promise<void> {
    const a = this.acta();
    if (!a || this.ocupado()) return;
    this.ocupado.set(true);
    try {
      await this.servicio.borrar(a.id);
      this.formulario.markAsPristine();
      await this.router.navigate(['/gestion/secretaria/actas']);
    } catch (e) {
      this.confirmar.set(null);
      this.mostrarError(e);
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async anadirDiligencia(): Promise<void> {
    const a = this.acta();
    if (!a || this.ocupado()) return;
    this.diligencia.markAllAsTouched();
    if (this.diligencia.invalid || !this.diligencia.controls.texto.value.trim()) return;
    this.ocupado.set(true);
    this.limpiar();
    try {
      this.rellenar(
        await this.servicio.anadirDiligencia(a.id, this.diligencia.getRawValue().texto.trim()),
      );
      this.diligencia.reset({ texto: '' });
      this.aviso.set('secretaria.acta.diligencia_anadida');
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async descargar(): Promise<void> {
    const a = this.acta();
    if (!a || this.ocupado()) return;
    this.ocupado.set(true);
    this.limpiar();
    try {
      await this.servicio.descargarPdf(a.id);
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.ocupado.set(false);
    }
  }

  private rellenar(a: ActaDetalle): void {
    this.acta.set(a);
    this.formulario.reset({
      titulo: a.titulo,
      cuerpo: a.cuerpo,
      incluirAsistentes: a.incluirAsistentes,
    });
    if (a.estado === 'APROBADA' || !this.puedeEditar()) {
      this.formulario.disable();
    } else {
      this.formulario.enable();
    }
  }

  private limpiar(): void {
    this.error.set(null);
    this.erroresCampos.set([]);
    this.aviso.set(null);
  }

  private mostrarError(e: unknown): void {
    this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    this.erroresCampos.set(esErrorApi(e) ? e.campos : []);
  }
}
