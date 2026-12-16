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
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../core/api/error-api';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { claveTipo, hijasDe, rutaDe } from '../gestion/documentos/documentos.service';
import { tamanoLegible } from '../gestion/tablon/tablon.service';
import {
  CarpetaPortal,
  DocumentoPortal,
  DocumentosPortalService,
} from './documentos-portal.service';
import { fechaHora } from './portal.service';

/**
 * Documentos de mi portal (S23): por carpetas (solo las que tienen algo para mí) o buscando por
 * título, con descarga de la versión vigente. La carpeta y la búsqueda van en la URL.
 */
@Component({
  selector: 'mn-documentos-portal',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './documentos.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DocumentosPortalPagina implements OnInit {
  private readonly servicio = inject(DocumentosPortalService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destruir = inject(DestroyRef);

  protected readonly fechaHora = fechaHora;
  protected readonly tamanoLegible = tamanoLegible;
  protected readonly claveTipo = claveTipo;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly carpetas = signal<CarpetaPortal[]>([]);
  protected readonly documentos = signal<DocumentoPortal[]>([]);
  protected readonly actual = signal<string | null>(null);
  protected readonly buscando = signal('');
  protected readonly pagina = signal(0);
  protected readonly total = signal(0);
  protected readonly tamano = signal(50);
  protected readonly error = signal<string | null>(null);
  protected readonly migas = computed(() => rutaDe(this.carpetas(), this.actual()));
  protected readonly subcarpetas = computed(() =>
    this.buscando() ? [] : hijasDe(this.carpetas(), this.actual()),
  );
  protected readonly hayAnterior = computed(() => this.pagina() > 0);
  protected readonly haySiguiente = computed(
    () => (this.pagina() + 1) * this.tamano() < this.total(),
  );
  protected readonly busqueda = inject(FormBuilder).nonNullable.group({ texto: [''] });

  ngOnInit(): void {
    this.ruta.queryParamMap.pipe(takeUntilDestroyed(this.destruir)).subscribe((params) => {
      this.actual.set(params.get('carpeta'));
      this.buscando.set((params.get('buscar') ?? '').trim());
      this.busqueda.setValue({ texto: this.buscando() });
      this.pagina.set(Number(params.get('pagina')) > 0 ? Number(params.get('pagina')) : 0);
      void this.cargar();
    });
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.error.set(null);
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
      queryParams: { buscar: texto || null, carpeta: texto ? null : this.actual() },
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

  protected async descargar(documento: DocumentoPortal): Promise<void> {
    this.error.set(null);
    try {
      await this.servicio.descargar(documento);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    }
  }
}
