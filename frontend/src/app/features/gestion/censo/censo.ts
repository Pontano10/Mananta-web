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
import { ActivatedRoute, Params, Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  CategoriaCuota,
  CensoService,
  FiltroEstado,
  HermanoListado,
  OrdenCenso,
  fechaCorta,
  nombreCompleto,
} from './censo.service';
import {
  ACCESOS,
  ESTADOS,
  FILTROS_POR_DEFECTO,
  FiltroAcceso,
  FiltroAvanzado,
  FiltrosCenso,
  MAXIMO_ANIOS,
  ORDENES,
  avanzadosActivos,
  filtrosAUrl,
  filtrosDeUrl,
  rangoIncoherente,
  sinFiltro,
  textoRango,
} from './filtros-censo';
import { ImportacionService } from './importacion.service';
import { SolicitudesService } from './solicitudes.service';

/**
 * Censo de hermanos (S15): listado con búsqueda por nombre, número o DNI, y acceso a cada ficha. Se
 * filtra por estado (activos por defecto) y se ordena por número, apellidos o antigüedad (S16). Con
 * `CENSO:EDITAR` se puede dar de alta una ficha nueva y renumerar por antigüedad. También se filtra
 * por categoría de cuota y se llega a la lista de categorías (S17). Se exporta a Excel con los filtros
 * de la lista y, con `CENSO:EDITAR`, se importa desde un fichero (S18). «Más filtros» añade antigüedad,
 * edad y acceso; todos los filtros viven en la URL y se llevan a los listados PDF y etiquetas (S19).
 */
@Component({
  selector: 'mn-censo',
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
  templateUrl: './censo.html',
  styleUrl: './censo.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CensoPagina implements OnInit {
  private readonly servicio = inject(CensoService);
  private readonly sesion = inject(SesionService);
  private readonly importacion = inject(ImportacionService);
  private readonly solicitudes = inject(SolicitudesService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destruir = inject(DestroyRef);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly nombreCompleto = nombreCompleto;
  protected readonly fechaCorta = fechaCorta;
  protected readonly textoRango = textoRango;
  protected readonly estados = ESTADOS;
  protected readonly ordenes = ORDENES;
  protected readonly accesos = ACCESOS;
  protected readonly maximoAnios = MAXIMO_ANIOS;

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('CENSO:EDITAR');
  });

  /** Solicitudes de cambio de datos pendientes (S20); 0 si no se pueden contar. */
  protected readonly solicitudesPendientes = signal(0);
  protected readonly estado = signal<Estado>('cargando');
  protected readonly hermanos = signal<HermanoListado[]>([]);
  protected readonly total = signal(0);
  protected readonly pagina = signal(0);
  protected readonly tamano = signal(50);
  private readonly rangoAnios = [Validators.min(0), Validators.max(MAXIMO_ANIOS)];
  protected readonly busqueda = this.fb.group({
    texto: ['', [Validators.maxLength(100)]],
    estado: ['ACTIVO' as FiltroEstado],
    orden: ['NUMERO' as OrdenCenso],
    categoria: [''],
    antiguedadDesde: this.fb.control<number | null>(null, this.rangoAnios),
    antiguedadHasta: this.fb.control<number | null>(null, this.rangoAnios),
    edadDesde: this.fb.control<number | null>(null, this.rangoAnios),
    edadHasta: this.fb.control<number | null>(null, this.rangoAnios),
    acceso: ['TODOS' as FiltroAcceso],
  });
  /** Filtros con los que se ha cargado la lista (los de la URL). */
  protected readonly filtros = signal<FiltrosCenso>(FILTROS_POR_DEFECTO);
  protected readonly avanzados = computed(() => avanzadosActivos(this.filtros()));
  protected readonly masFiltros = signal(false);
  protected readonly errorFiltros = signal<string | null>(null);
  protected readonly categorias = signal<CategoriaCuota[]>([]);
  protected readonly exportando = signal(false);
  protected readonly errorExportacion = signal<string | null>(null);
  protected readonly hayAnterior = computed(() => this.pagina() > 0);
  protected readonly haySiguiente = computed(
    () => (this.pagina() + 1) * this.tamano() < this.total(),
  );

  private async contarSolicitudes(): Promise<void> {
    try {
      this.solicitudesPendientes.set(await this.solicitudes.pendientes());
    } catch {
      this.solicitudesPendientes.set(0);
    }
  }

  ngOnInit(): void {
    void this.contarSolicitudes();
    // Los filtros viven en la URL (S19): al volver atrás o abrir un marcador se recuperan.
    this.ruta.queryParamMap.pipe(takeUntilDestroyed(this.destruir)).subscribe((params) => {
      const filtros = filtrosDeUrl(params);
      this.filtros.set(filtros);
      this.busqueda.setValue({
        texto: filtros.buscar,
        estado: filtros.estado,
        orden: filtros.orden,
        categoria: filtros.categoria ?? '',
        antiguedadDesde: filtros.antiguedadDesde,
        antiguedadHasta: filtros.antiguedadHasta,
        edadDesde: filtros.edadDesde,
        edadHasta: filtros.edadHasta,
        acceso: filtros.acceso,
      });
      if (this.avanzados().length) this.masFiltros.set(true);
      this.pagina.set(Number(params.get('pagina')) > 0 ? Number(params.get('pagina')) : 0);
      void this.cargar();
    });
    // El filtro por categoría es opcional: si la lista no llega, el censo se ve igual.
    this.servicio.categorias().then(
      (c) => this.categorias.set(c),
      () => this.categorias.set([]),
    );
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const pagina = await this.servicio.listarConFiltros(this.filtros(), this.pagina());
      this.hermanos.set(pagina.elementos);
      this.total.set(pagina.total);
      this.tamano.set(pagina.tamano);
      this.estado.set(pagina.elementos.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  /** Filtros del formulario. */
  private filtrosDelFormulario(): FiltrosCenso {
    const v = this.busqueda.getRawValue();
    return {
      buscar: v.texto,
      estado: v.estado,
      orden: v.orden,
      categoria: v.categoria || null,
      antiguedadDesde: numero(v.antiguedadDesde),
      antiguedadHasta: numero(v.antiguedadHasta),
      edadDesde: numero(v.edadDesde),
      edadHasta: numero(v.edadHasta),
      acceso: v.acceso,
    };
  }

  protected buscar(): void {
    this.errorFiltros.set(null);
    if (this.busqueda.invalid) {
      this.busqueda.markAllAsTouched();
      this.errorFiltros.set('censo.avanzado.error_rango');
      return;
    }
    const filtros = this.filtrosDelFormulario();
    const incoherente = rangoIncoherente(filtros);
    if (incoherente) {
      this.errorFiltros.set(`censo.avanzado.error_${incoherente}`);
      return;
    }
    this.navegar(filtros, 0);
  }

  protected quitar(filtro: FiltroAvanzado): void {
    this.errorFiltros.set(null);
    this.navegar(sinFiltro(this.filtros(), filtro), 0);
  }

  protected limpiar(): void {
    this.errorFiltros.set(null);
    this.navegar(FILTROS_POR_DEFECTO, 0);
  }

  protected alternarMasFiltros(): void {
    this.masFiltros.update((v) => !v);
  }

  protected irA(desplazamiento: number): void {
    this.navegar(this.filtros(), Math.max(0, this.pagina() + desplazamiento));
  }

  /** Parámetros de la URL para abrir los listados con los mismos filtros. */
  protected parametrosListados(): Params {
    return filtrosAUrl(this.filtros());
  }

  private navegar(filtros: FiltrosCenso, pagina: number): void {
    const params = filtrosAUrl(filtros);
    if (pagina > 0) params['pagina'] = String(pagina);
    const actual = this.ruta.snapshot.queryParams;
    if (JSON.stringify(params) === JSON.stringify(actual)) {
      // Misma URL: la navegación no haría nada, así que se recarga a mano.
      this.pagina.set(pagina);
      void this.cargar();
      return;
    }
    void this.router.navigate([], { relativeTo: this.ruta, queryParams: params });
  }

  /** Descarga en Excel lo que muestra la lista (los mismos filtros, sin paginar). */
  protected async exportar(): Promise<void> {
    if (this.exportando()) return;
    this.exportando.set(true);
    this.errorExportacion.set(null);
    try {
      await this.importacion.exportar(this.filtros());
    } catch (e) {
      this.errorExportacion.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.exportando.set(false);
    }
  }
}

/** Un campo numérico vacío llega como `null` o como texto vacío. */
function numero(valor: number | string | null): number | null {
  if (valor === null || valor === '') return null;
  const n = Number(valor);
  return Number.isInteger(n) ? n : null;
}
