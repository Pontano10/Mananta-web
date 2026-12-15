import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { ActivatedRoute, Params, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { CategoriaCuota, CensoService } from './censo.service';
import {
  FILTROS_POR_DEFECTO,
  FiltrosCenso,
  avanzadosActivos,
  filtrosAUrl,
  filtrosDeUrl,
  textoRango,
} from './filtros-censo';
import {
  APAISADO_DESDE,
  COLUMNAS_LISTADO,
  COLUMNAS_POR_DEFECTO,
  ColumnaListado,
  ETIQUETAS_POR_HOJA,
  ListadosService,
  MAXIMO_COLUMNAS,
  MAXIMO_TITULO,
  RecuentoCenso,
} from './listados.service';

/**
 * Listado PDF y etiquetas del censo (S19) con los filtros que traía la lista (en la URL). Antes de
 * descargar dice cuántos hermanos saldrán y cuántos no tienen dirección.
 */
@Component({
  selector: 'mn-listados-censo',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './listados-censo.html',
  styleUrl: './listados-censo.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ListadosCensoPagina implements OnInit {
  private readonly ruta = inject(ActivatedRoute);
  private readonly listados = inject(ListadosService);
  private readonly censo = inject(CensoService);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly columnas = COLUMNAS_LISTADO;
  protected readonly maximoColumnas = MAXIMO_COLUMNAS;
  protected readonly maximoTitulo = MAXIMO_TITULO;
  protected readonly porHoja = ETIQUETAS_POR_HOJA;
  protected readonly textoRango = textoRango;

  protected readonly filtros = signal<FiltrosCenso>(FILTROS_POR_DEFECTO);
  protected readonly parametros = computed<Params>(() => filtrosAUrl(this.filtros()));
  protected readonly avanzados = computed(() => avanzadosActivos(this.filtros()));
  protected readonly categoria = signal<CategoriaCuota | null>(null);
  protected readonly estado = signal<Estado>('cargando');
  protected readonly recuento = signal<RecuentoCenso | null>(null);
  protected readonly etiquetasFamilia = signal<number | null>(null);

  protected readonly elegidas = signal<ColumnaListado[]>([...COLUMNAS_POR_DEFECTO]);
  protected readonly apaisado = computed(() => this.elegidas().length >= APAISADO_DESDE);
  protected readonly listado = this.fb.group({
    titulo: ['', [Validators.maxLength(MAXIMO_TITULO)]],
  });
  protected readonly etiquetas = this.fb.group({
    inicio: [1, [Validators.required, Validators.min(1), Validators.max(ETIQUETAS_POR_HOJA)]],
    porFamilia: [false],
  });

  protected readonly descargando = signal<'listado' | 'etiquetas' | null>(null);
  protected readonly errorListado = signal<string | null>(null);
  protected readonly errorEtiquetas = signal<string | null>(null);

  /** Etiquetas que saldrían con las opciones actuales. */
  protected readonly etiquetasQueSalen = computed(() => {
    const r = this.recuento();
    if (!r || r.etiquetas === null) return null;
    return this.porFamilia() ? this.etiquetasFamilia() : r.etiquetas;
  });
  private readonly porFamilia = signal(false);

  ngOnInit(): void {
    const filtros = filtrosDeUrl(this.ruta.snapshot.queryParamMap);
    this.filtros.set(filtros);
    this.etiquetas.controls.porFamilia.valueChanges.subscribe((v) => this.porFamilia.set(v));
    if (filtros.categoria) {
      this.censo.categorias().then(
        (c) => this.categoria.set(c.find((x) => x.id === filtros.categoria) ?? null),
        () => this.categoria.set(null),
      );
    }
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const [normal, familia] = await Promise.all([
        this.listados.recuento(this.filtros()),
        this.listados.recuento(this.filtros(), true),
      ]);
      this.recuento.set(normal);
      this.etiquetasFamilia.set(familia.etiquetas);
      this.estado.set(normal.total ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected elegida(columna: ColumnaListado): boolean {
    return this.elegidas().includes(columna);
  }

  /** Una columna no elegida se desactiva si ya hay 8. */
  protected bloqueada(columna: ColumnaListado): boolean {
    return !this.elegida(columna) && this.elegidas().length >= MAXIMO_COLUMNAS;
  }

  protected alternar(columna: ColumnaListado, marcada: boolean): void {
    // Se mantiene el orden de la lista de columnas, no el de los clics.
    const nuevas = new Set(this.elegidas());
    if (marcada) nuevas.add(columna);
    else nuevas.delete(columna);
    this.elegidas.set(COLUMNAS_LISTADO.filter((c) => nuevas.has(c)));
  }

  protected async descargarListado(): Promise<void> {
    this.errorListado.set(null);
    if (this.listado.invalid || !this.elegidas().length) {
      this.listado.markAllAsTouched();
      this.errorListado.set(
        this.elegidas().length ? 'censo.listados.error_titulo' : 'censo.listados.error_columnas',
      );
      return;
    }
    if (this.descargando()) return;
    this.descargando.set('listado');
    try {
      await this.listados.listado(
        this.filtros(),
        this.elegidas(),
        this.listado.controls.titulo.value,
      );
    } catch (e) {
      this.errorListado.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.descargando.set(null);
    }
  }

  protected async descargarEtiquetas(): Promise<void> {
    this.errorEtiquetas.set(null);
    if (this.etiquetas.invalid) {
      this.etiquetas.markAllAsTouched();
      this.errorEtiquetas.set('censo.listados.error_inicio');
      return;
    }
    if (this.descargando()) return;
    this.descargando.set('etiquetas');
    const { inicio, porFamilia } = this.etiquetas.getRawValue();
    try {
      await this.listados.etiquetas(this.filtros(), Number(inicio), porFamilia);
    } catch (e) {
      this.errorEtiquetas.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.descargando.set(null);
    }
  }
}
