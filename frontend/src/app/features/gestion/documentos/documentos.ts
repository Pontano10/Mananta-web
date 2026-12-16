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
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { CampoInvalido, esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { fechaHora } from '../../portal/portal.service';
import { tamanoLegible } from '../tablon/tablon.service';
import {
  Carpeta,
  DocumentoResumen,
  DocumentosService,
  claveTipo,
  hijasDe,
  nombreConRuta,
  rutaDe,
} from './documentos.service';

type Panel = 'nueva' | 'cambiar' | 'borrar' | null;

/** Niveles de carpetas que se pueden anidar (S23). */
const MAX_NIVEL = 3;

/**
 * Biblioteca de documentos en Gestión (S23): navegación por carpetas con migas de pan, búsqueda por
 * título y gestión de carpetas. La carpeta y la búsqueda van en la URL para volver atrás y compartir.
 */
@Component({
  selector: 'mn-documentos',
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
  templateUrl: './documentos.html',
  styleUrl: './documentos.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DocumentosPagina implements OnInit {
  private readonly servicio = inject(DocumentosService);
  private readonly sesion = inject(SesionService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destruir = inject(DestroyRef);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly fechaHora = fechaHora;
  protected readonly tamanoLegible = tamanoLegible;
  protected readonly claveTipo = claveTipo;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly carpetas = signal<Carpeta[]>([]);
  protected readonly documentos = signal<DocumentoResumen[]>([]);
  protected readonly actual = signal<string | null>(null);
  protected readonly buscando = signal('');
  protected readonly pagina = signal(0);
  protected readonly total = signal(0);
  protected readonly tamano = signal(50);
  protected readonly panel = signal<Panel>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresCampos = signal<CampoInvalido[]>([]);
  protected readonly aviso = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('DOCUMENTOS:EDITAR');
  });
  protected readonly migas = computed(() => rutaDe(this.carpetas(), this.actual()));
  protected readonly carpetaActual = computed(
    () => this.carpetas().find((c) => c.id === this.actual()) ?? null,
  );
  protected readonly subcarpetas = computed(() =>
    this.buscando() ? [] : hijasDe(this.carpetas(), this.actual()),
  );
  protected readonly admiteSubcarpetas = computed(
    () => (this.carpetaActual()?.nivel ?? 0) < MAX_NIVEL,
  );
  /** Carpetas a las que se puede mover la actual: ni ella ni las que cuelgan de ella. */
  protected readonly destinos = computed(() => {
    const actual = this.actual();
    return this.carpetas()
      .filter((c) => c.id !== actual && !rutaDe(this.carpetas(), c.id).some((r) => r.id === actual))
      .map((c) => ({ id: c.id, nombre: nombreConRuta(this.carpetas(), c.id) }))
      .sort((a, b) => a.nombre.localeCompare(b.nombre, 'es'));
  });
  protected readonly hayAnterior = computed(() => this.pagina() > 0);
  protected readonly haySiguiente = computed(
    () => (this.pagina() + 1) * this.tamano() < this.total(),
  );

  protected readonly busqueda = this.fb.group({ texto: [''] });
  protected readonly nueva = this.fb.group({
    nombre: ['', [Validators.required, Validators.maxLength(100)]],
  });
  protected readonly cambio = this.fb.group({
    nombre: ['', [Validators.required, Validators.maxLength(100)]],
    padreId: [''],
  });

  ngOnInit(): void {
    this.ruta.queryParamMap.pipe(takeUntilDestroyed(this.destruir)).subscribe((params) => {
      this.actual.set(params.get('carpeta'));
      this.buscando.set((params.get('buscar') ?? '').trim());
      this.busqueda.setValue({ texto: this.buscando() });
      this.pagina.set(Number(params.get('pagina')) > 0 ? Number(params.get('pagina')) : 0);
      this.panel.set(null);
      void this.cargar();
    });
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const [carpetas, pagina] = await Promise.all([
        this.servicio.carpetas(),
        this.servicio.listar(this.actual(), this.buscando(), this.pagina()),
      ]);
      this.carpetas.set(carpetas);
      this.documentos.set(pagina.elementos);
      this.total.set(pagina.total);
      this.tamano.set(pagina.tamano);
      const vacia = !pagina.elementos.length && !this.subcarpetas().length;
      this.estado.set(vacia ? 'vacio' : 'listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected buscar(): void {
    const texto = this.busqueda.getRawValue().texto.trim();
    void this.router.navigate([], {
      relativeTo: this.ruta,
      queryParams: { buscar: texto || null, carpeta: texto ? null : this.actual(), pagina: null },
    });
  }

  protected limpiarBusqueda(): void {
    void this.router.navigate([], { relativeTo: this.ruta, queryParams: {} });
  }

  protected irA(delta: number): void {
    void this.router.navigate([], {
      relativeTo: this.ruta,
      queryParams: { pagina: Math.max(0, this.pagina() + delta) || null },
      queryParamsHandling: 'merge',
    });
  }

  protected nombreCarpeta(id: string | null): string {
    return id ? nombreConRuta(this.carpetas(), id) : '';
  }

  protected abrir(panel: Panel): void {
    this.limpiarMensajes();
    if (panel === 'nueva') this.nueva.reset({ nombre: '' });
    if (panel === 'cambiar') {
      const c = this.carpetaActual();
      this.cambio.reset({ nombre: c?.nombre ?? '', padreId: c?.padreId ?? '' });
    }
    this.panel.set(panel);
  }

  protected errorServidor(campo: string): string | null {
    return this.erroresCampos().find((c) => c.campo === campo)?.mensaje ?? null;
  }

  protected async crearCarpeta(): Promise<void> {
    if (this.nueva.invalid || this.ocupado()) {
      this.nueva.markAllAsTouched();
      return;
    }
    await this.hacer(async () => {
      await this.servicio.crearCarpeta(this.nueva.getRawValue().nombre.trim(), this.actual());
      this.panel.set(null);
      this.aviso.set('documentos.carpeta_creada');
      await this.cargar();
    });
  }

  protected async cambiarCarpeta(): Promise<void> {
    const id = this.actual();
    if (!id || this.cambio.invalid || this.ocupado()) {
      this.cambio.markAllAsTouched();
      return;
    }
    const v = this.cambio.getRawValue();
    await this.hacer(async () => {
      await this.servicio.cambiarCarpeta(id, v.nombre.trim(), v.padreId || null);
      this.panel.set(null);
      this.aviso.set('documentos.carpeta_cambiada');
      await this.cargar();
    });
  }

  protected async borrarCarpeta(): Promise<void> {
    const c = this.carpetaActual();
    if (!c || this.ocupado()) return;
    await this.hacer(async () => {
      await this.servicio.borrarCarpeta(c.id);
      await this.router.navigate([], {
        relativeTo: this.ruta,
        queryParams: { carpeta: c.padreId },
      });
      this.aviso.set('documentos.carpeta_borrada');
    });
  }

  private async hacer(accion: () => Promise<void>): Promise<void> {
    this.ocupado.set(true);
    this.limpiarMensajes();
    try {
      await accion();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      this.erroresCampos.set(esErrorApi(e) ? e.campos : []);
      if (esErrorApi(e) && e.codigo === 'carpeta_no_vacia') this.panel.set(null);
    } finally {
      this.ocupado.set(false);
    }
  }

  private limpiarMensajes(): void {
    this.error.set(null);
    this.erroresCampos.set([]);
    this.aviso.set(null);
  }
}
