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
import { MatSelectModule } from '@angular/material/select';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { CampoInvalido, esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { fechaHora } from '../../portal/portal.service';
import {
  HermanoDestinatario,
  PerfilDestinatario,
  nombreHermano,
  tamanoLegible,
} from '../tablon/tablon.service';
import {
  Carpeta,
  DatosDocumento,
  DocumentoDetalle,
  DocumentosService,
  VISIBILIDADES,
  VersionDocumento,
  VisibilidadDocumento,
  claveTipo,
  nombreConRuta,
} from './documentos.service';

type Confirmacion = 'publicar' | 'borrar' | { version: VersionDocumento } | null;

/** Versiones que admite un documento (S23). */
const MAX_VERSIONES = 20;

/**
 * Subir un documento o ver y cambiar uno (S23): datos, carpeta, visibilidad (publicar en el portal
 * pide confirmación con cuántas personas lo verán), versiones y borrado. Sin `id` es un documento
 * nuevo, que se sube con su primer fichero.
 */
@Component({
  selector: 'mn-documento-editor',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    MatRadioModule,
    MatSelectModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './documento-editor.html',
  styleUrl: './documentos.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DocumentoEditorPagina implements OnInit {
  private readonly servicio = inject(DocumentosService);
  private readonly sesion = inject(SesionService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder).nonNullable;

  /** Parámetro de la ruta; sin él, documento nuevo. */
  readonly id = input<string>();
  /** Carpeta en la que se abre el alta (de la URL). */
  readonly carpeta = input<string>();

  protected readonly visibilidades = VISIBILIDADES;
  protected readonly fechaHora = fechaHora;
  protected readonly tamanoLegible = tamanoLegible;
  protected readonly nombreHermano = nombreHermano;
  protected readonly claveTipo = claveTipo;
  protected readonly maxVersiones = MAX_VERSIONES;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly documento = signal<DocumentoDetalle | null>(null);
  protected readonly carpetas = signal<{ id: string; nombre: string }[]>([]);
  protected readonly perfiles = signal<PerfilDestinatario[]>([]);
  protected readonly hermanos = signal<HermanoDestinatario[]>([]);
  protected readonly resultados = signal<HermanoDestinatario[] | null>(null);
  protected readonly buscando = signal(false);
  protected readonly fichero = signal<File | null>(null);
  protected readonly ficheroVersion = signal<File | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresCampos = signal<CampoInvalido[]>([]);
  protected readonly aviso = signal<string | null>(null);
  protected readonly confirmar = signal<Confirmacion>(null);
  protected readonly personas = signal<number | null>(null);

  protected readonly esNuevo = computed(() => !this.id());
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('DOCUMENTOS:EDITAR');
  });
  /** Enviar por enlace (S26) exige editar Secretaría y ver Documentos. */
  protected readonly puedeEnviar = computed(() => {
    this.sesion.yo();
    return (
      this.sesion.tienePermiso('SECRETARIA:EDITAR') && this.sesion.tienePermiso('DOCUMENTOS:VER')
    );
  });
  protected readonly confirmandoVersion = computed(() => {
    const c = this.confirmar();
    return c && typeof c === 'object' ? c.version : null;
  });

  protected readonly formulario = this.fb.group({
    titulo: ['', [Validators.required, Validators.maxLength(150)]],
    descripcion: ['', [Validators.maxLength(1000)]],
    carpetaId: [''],
    visibilidad: ['INTERNO' as VisibilidadDocumento],
    perfiles: [[] as string[]],
    nota: ['', [Validators.maxLength(200)]],
  });
  protected readonly notaVersion = this.fb.control('', [Validators.maxLength(200)]);
  protected readonly buscar = this.fb.control('');

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const id = this.id();
      const [documento, carpetas, perfiles] = await Promise.all([
        id ? this.servicio.detalle(id) : Promise.resolve(null),
        this.servicio.carpetas(),
        this.puedeEditar() ? this.servicio.perfiles() : Promise.resolve([]),
      ]);
      this.carpetas.set(opcionesCarpeta(carpetas));
      this.perfiles.set(perfiles);
      if (documento) {
        this.rellenar(documento);
      } else {
        const carpeta = this.carpeta();
        this.formulario.controls.carpetaId.setValue(
          carpeta && carpetas.some((c) => c.id === carpeta) ? carpeta : '',
        );
      }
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
      this.mostrarError(e);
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

  protected elegirFichero(evento: Event, version = false): void {
    const fichero = (evento.target as HTMLInputElement).files?.[0] ?? null;
    (version ? this.ficheroVersion : this.fichero).set(fichero);
  }

  /**
   * Guarda. Si con esto el documento pasa a verse en el portal, antes pide confirmación con cuántas
   * personas lo verán.
   */
  protected async guardar(): Promise<void> {
    if (this.ocupado()) return;
    this.limpiarMensajes();
    if (this.formulario.invalid || (this.esNuevo() && !this.fichero())) {
      this.formulario.markAllAsTouched();
      if (this.esNuevo() && !this.fichero()) this.error.set('documentos.error.fichero');
      return;
    }
    const datos = this.datos();
    const antes = this.documento()?.visibilidad ?? 'INTERNO';
    if (antes === 'INTERNO' && datos.visibilidad !== 'INTERNO') {
      try {
        const alcance = await this.servicio.alcance(
          datos.visibilidad,
          datos.perfiles,
          datos.hermanos,
        );
        this.personas.set(alcance.personas);
        this.confirmar.set('publicar');
      } catch (e) {
        this.mostrarError(e);
      }
      return;
    }
    await this.guardarYa();
  }

  protected async guardarYa(): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.limpiarMensajes();
    const publica = this.confirmar() === 'publicar';
    try {
      const datos = this.datos();
      const id = this.id();
      const fichero = this.fichero();
      if (id) {
        this.rellenar(await this.servicio.guardar(id, datos));
        this.aviso.set(publica ? 'documentos.publicado' : 'documentos.guardado');
      } else if (fichero) {
        const nuevo = await this.servicio.crear(
          datos,
          fichero,
          this.formulario.controls.nota.value.trim(),
        );
        await this.router.navigate(['/gestion/documentos', nuevo.id], {
          replaceUrl: true,
          state: { aviso: 'documentos.subido' },
        });
      }
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.confirmar.set(null);
      this.ocupado.set(false);
    }
  }

  protected async subirVersion(): Promise<void> {
    const id = this.id();
    const fichero = this.ficheroVersion();
    if (!id || this.ocupado()) return;
    this.limpiarMensajes();
    if (!fichero) {
      this.error.set('documentos.error.fichero');
      return;
    }
    if (this.notaVersion.invalid) return;
    await this.accion(async () => {
      this.documento.set(
        await this.servicio.subirVersion(id, fichero, this.notaVersion.value.trim()),
      );
      this.ficheroVersion.set(null);
      this.notaVersion.reset('');
      const campo = document.getElementById('fichero-version') as HTMLInputElement | null;
      if (campo) campo.value = '';
      this.aviso.set('documentos.version_subida');
    });
  }

  protected async borrarVersion(version: VersionDocumento): Promise<void> {
    const id = this.id();
    if (!id || this.ocupado()) return;
    await this.accion(async () => {
      this.documento.set(await this.servicio.borrarVersion(id, version.id));
      this.aviso.set('documentos.version_borrada');
    });
  }

  protected async borrar(): Promise<void> {
    const id = this.id();
    if (!id || this.ocupado()) return;
    await this.accion(async () => {
      const carpeta = this.documento()?.carpetaId;
      await this.servicio.borrar(id);
      await this.router.navigate(['/gestion/documentos'], {
        queryParams: carpeta ? { carpeta } : {},
      });
    });
  }

  protected async descargar(version: VersionDocumento): Promise<void> {
    const id = this.id();
    if (!id) return;
    this.limpiarMensajes();
    try {
      await this.servicio.descargar(id, version);
    } catch (e) {
      this.mostrarError(e);
    }
  }

  private async accion(llamada: () => Promise<void>): Promise<void> {
    this.ocupado.set(true);
    this.limpiarMensajes();
    try {
      await llamada();
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.confirmar.set(null);
      this.ocupado.set(false);
    }
  }

  private datos(): DatosDocumento {
    const v = this.formulario.getRawValue();
    const seleccion = v.visibilidad === 'SELECCION';
    return {
      titulo: v.titulo.trim(),
      descripcion: v.descripcion.trim() || null,
      carpetaId: v.carpetaId || null,
      visibilidad: v.visibilidad,
      perfiles: seleccion ? v.perfiles : [],
      hermanos: seleccion ? this.hermanos().map((h) => h.id) : [],
    };
  }

  private rellenar(documento: DocumentoDetalle): void {
    this.documento.set(documento);
    this.hermanos.set(documento.hermanos);
    this.formulario.reset({
      titulo: documento.titulo,
      descripcion: documento.descripcion ?? '',
      carpetaId: documento.carpetaId ?? '',
      visibilidad: documento.visibilidad,
      perfiles: documento.perfiles.map((p) => p.id),
      nota: '',
    });
    const aviso = (history.state as { aviso?: string } | null)?.aviso;
    if (aviso === 'documentos.subido') {
      this.aviso.set(aviso);
      history.replaceState({ ...history.state, aviso: undefined }, '');
    }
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

/** Carpetas con su ruta, ordenadas, para el selector. */
function opcionesCarpeta(carpetas: Carpeta[]): { id: string; nombre: string }[] {
  return carpetas
    .map((c) => ({ id: c.id, nombre: nombreConRuta(carpetas, c.id) }))
    .sort((a, b) => a.nombre.localeCompare(b.nombre, 'es'));
}
