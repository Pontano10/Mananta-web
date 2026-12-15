import {
  ChangeDetectionStrategy,
  Component,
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
import { MatRadioModule } from '@angular/material/radio';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { TextoFormato } from '../../../shared/texto-formato/texto-formato';
import { CampoInvalido, esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { EditorTexto } from '../../../shared/editor-texto/editor-texto';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { fechaHora } from '../../portal/portal.service';
import {
  Adjunto,
  Alcance,
  AnuncioDetalle,
  DatosAnuncio,
  DestinoAnuncio,
  HermanoDestinatario,
  PerfilDestinatario,
  TablonService,
  claveEstado,
  nombreHermano,
  tamanoLegible,
} from './tablon.service';

type Confirmacion = 'publicar' | 'retirar' | 'borrar' | null;

/** Hoy en Europe/Madrid como `aaaa-mm-dd` (mínimo de la fecha de caducidad). */
function hoyEnMadrid(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid' }).format(new Date());
}

/**
 * Redactar, publicar, retirar y borrar un anuncio (S21). Sin `id` es un anuncio nuevo: al guardarlo
 * queda como borrador y ya admite adjuntos. Publicar pide confirmación con a cuántas personas llega y
 * cuántos correos saldrán si se avisa.
 */
@Component({
  selector: 'mn-anuncio-editor',
  imports: [
    EditorTexto,
    EstadoContenido,
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    MatRadioModule,
    ReactiveFormsModule,
    RouterLink,
    TextoFormato,
    TranslatePipe,
  ],
  templateUrl: './anuncio-editor.html',
  styleUrl: './tablon.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AnuncioEditorPagina implements OnInit {
  private readonly servicio = inject(TablonService);
  private readonly sesion = inject(SesionService);
  private readonly router = inject(Router);

  /** Parámetro de la ruta; sin él, anuncio nuevo. */
  readonly id = input<string>();

  protected readonly fechaHora = fechaHora;
  protected readonly nombreHermano = nombreHermano;
  protected readonly tamanoLegible = tamanoLegible;
  protected readonly claveEstado = claveEstado;
  protected readonly hoy = hoyEnMadrid();
  protected readonly estado = signal<Estado>('cargando');
  protected readonly anuncio = signal<AnuncioDetalle | null>(null);
  protected readonly perfiles = signal<PerfilDestinatario[]>([]);
  protected readonly hermanos = signal<HermanoDestinatario[]>([]);
  protected readonly resultados = signal<HermanoDestinatario[] | null>(null);
  protected readonly buscando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresCampos = signal<CampoInvalido[]>([]);
  protected readonly aviso = signal<string | null>(null);
  protected readonly confirmar = signal<Confirmacion>(null);
  protected readonly alcance = signal<Alcance | null>(null);
  protected readonly avisar = signal(false);
  protected readonly vistaPrevia = signal(false);

  protected readonly esNuevo = computed(() => !this.id());
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TABLON:EDITAR');
  });

  protected readonly formulario = inject(FormBuilder).nonNullable.group({
    titulo: ['', [Validators.required, Validators.maxLength(150)]],
    cuerpoHtml: ['', [Validators.required]],
    destino: ['TODOS' as DestinoAnuncio],
    caducaEl: [''],
    perfiles: [[] as string[]],
  });
  protected readonly buscar = inject(FormBuilder).nonNullable.control('');

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const id = this.id();
      const [anuncio, perfiles] = await Promise.all([
        id ? this.servicio.detalle(id) : Promise.resolve(null),
        this.puedeEditar() ? this.servicio.perfiles() : Promise.resolve([]),
      ]);
      this.perfiles.set(perfiles);
      if (anuncio) this.rellenar(anuncio);
      if (!this.puedeEditar()) this.formulario.disable();
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected errorServidor(campo: string): string | null {
    return this.erroresCampos().find((c) => c.campo === campo)?.mensaje ?? null;
  }

  protected perfilElegido(id: string): boolean {
    return this.formulario.controls.perfiles.value.includes(id);
  }

  protected cambiarPerfil(id: string, elegido: boolean): void {
    const actuales = this.formulario.controls.perfiles.value.filter((p) => p !== id);
    this.formulario.controls.perfiles.setValue(elegido ? [...actuales, id] : actuales);
    this.formulario.markAsDirty();
  }

  protected async buscarHermanos(): Promise<void> {
    const texto = this.buscar.value.trim();
    if (!texto) {
      this.resultados.set(null);
      return;
    }
    this.buscando.set(true);
    try {
      const elegidos = new Set(this.hermanos().map((h) => h.id));
      const encontrados = await this.servicio.buscarHermanos(texto);
      this.resultados.set(encontrados.filter((h) => !elegidos.has(h.id)));
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.buscando.set(false);
    }
  }

  protected anadirHermano(hermano: HermanoDestinatario): void {
    this.hermanos.update((lista) => [...lista, hermano]);
    this.resultados.update((lista) => (lista ?? []).filter((h) => h.id !== hermano.id));
    this.formulario.markAsDirty();
  }

  protected quitarHermano(hermano: HermanoDestinatario): void {
    this.hermanos.update((lista) => lista.filter((h) => h.id !== hermano.id));
    this.formulario.markAsDirty();
  }

  protected async guardar(): Promise<boolean> {
    if (this.ocupado()) return false;
    this.limpiarMensajes();
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      return false;
    }
    this.ocupado.set(true);
    try {
      const datos = this.datos();
      const id = this.id();
      const guardado = id
        ? await this.servicio.guardar(id, datos)
        : await this.servicio.crear(datos);
      this.rellenar(guardado);
      this.aviso.set('tablon.guardado');
      if (!id) {
        await this.router.navigate(['/gestion/tablon', guardado.id], { replaceUrl: true });
      }
      return true;
    } catch (e) {
      this.mostrarError(e);
      return false;
    } finally {
      this.ocupado.set(false);
    }
  }

  /** Abre la confirmación de publicar (guardando antes los cambios pendientes). */
  protected async pedirPublicar(): Promise<void> {
    if (this.formulario.dirty && !(await this.guardar())) return;
    const id = this.id();
    if (!id) return;
    this.limpiarMensajes();
    try {
      this.alcance.set(await this.servicio.alcance(id));
      this.avisar.set(false);
      this.confirmar.set('publicar');
    } catch (e) {
      this.mostrarError(e);
    }
  }

  protected async publicar(): Promise<void> {
    await this.accion((id) => this.servicio.publicar(id, this.avisar()), 'tablon.publicado');
  }

  protected async retirar(): Promise<void> {
    await this.accion((id) => this.servicio.retirar(id), 'tablon.retirado');
  }

  protected async borrar(): Promise<void> {
    const id = this.id();
    if (!id || this.ocupado()) return;
    this.ocupado.set(true);
    try {
      await this.servicio.borrar(id);
      await this.router.navigate(['/gestion/tablon']);
    } catch (e) {
      this.confirmar.set(null);
      this.mostrarError(e);
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async subir(evento: Event): Promise<void> {
    const campo = evento.target as HTMLInputElement;
    const fichero = campo.files?.[0];
    const id = this.id();
    if (!fichero || !id) return;
    this.limpiarMensajes();
    this.ocupado.set(true);
    try {
      const anuncio = await this.servicio.adjuntar(id, fichero);
      this.anuncio.set(anuncio);
      this.aviso.set('tablon.adjunto_subido');
    } catch (e) {
      this.mostrarError(e);
    } finally {
      campo.value = '';
      this.ocupado.set(false);
    }
  }

  protected async quitarAdjunto(adjunto: Adjunto): Promise<void> {
    const id = this.id();
    if (!id) return;
    this.limpiarMensajes();
    try {
      this.anuncio.set(await this.servicio.quitarAdjunto(id, adjunto.id));
      this.aviso.set('tablon.adjunto_quitado');
    } catch (e) {
      this.mostrarError(e);
    }
  }

  protected async descargar(adjunto: Adjunto): Promise<void> {
    const id = this.id();
    if (!id) return;
    try {
      await this.servicio.descargar(id, adjunto);
    } catch (e) {
      this.mostrarError(e);
    }
  }

  private async accion(
    llamada: (id: string) => Promise<AnuncioDetalle>,
    mensaje: string,
  ): Promise<void> {
    const id = this.id();
    if (!id || this.ocupado()) return;
    this.ocupado.set(true);
    this.limpiarMensajes();
    try {
      this.rellenar(await llamada(id));
      this.aviso.set(mensaje);
    } catch (e) {
      this.mostrarError(e);
      if (esErrorApi(e) && e.codigo === 'estado_no_valido') await this.cargar();
    } finally {
      this.confirmar.set(null);
      this.ocupado.set(false);
    }
  }

  private datos(): DatosAnuncio {
    const v = this.formulario.getRawValue();
    const seleccion = v.destino === 'SELECCION';
    return {
      titulo: v.titulo.trim(),
      cuerpoHtml: v.cuerpoHtml,
      destino: v.destino,
      caducaEl: v.caducaEl || null,
      perfiles: seleccion ? v.perfiles : [],
      hermanos: seleccion ? this.hermanos().map((h) => h.id) : [],
    };
  }

  private rellenar(anuncio: AnuncioDetalle): void {
    this.anuncio.set(anuncio);
    this.hermanos.set(anuncio.hermanos);
    this.formulario.reset({
      titulo: anuncio.titulo,
      cuerpoHtml: anuncio.cuerpoHtml,
      destino: anuncio.destino,
      caducaEl: anuncio.caducaEl ?? '',
      perfiles: anuncio.perfiles.map((p) => p.id),
    });
  }

  private limpiarMensajes(): void {
    this.error.set(null);
    this.erroresCampos.set([]);
    this.aviso.set(null);
  }

  private mostrarError(e: unknown): void {
    this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    this.erroresCampos.set(esErrorApi(e) ? e.campos : []);
  }
}
