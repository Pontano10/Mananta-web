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
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { RouterLink } from '@angular/router';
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
import { ImportacionService } from './importacion.service';

/**
 * Censo de hermanos (S15): listado con búsqueda por nombre, número o DNI, y acceso a cada ficha. Se
 * filtra por estado (activos por defecto) y se ordena por número, apellidos o antigüedad (S16). Con
 * `CENSO:EDITAR` se puede dar de alta una ficha nueva y renumerar por antigüedad. También se filtra
 * por categoría de cuota y se llega a la lista de categorías (S17). Se exporta a Excel con los filtros
 * de la lista y, con `CENSO:EDITAR`, se importa desde un fichero (S18).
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
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly nombreCompleto = nombreCompleto;
  protected readonly fechaCorta = fechaCorta;
  protected readonly estados: readonly FiltroEstado[] = ['ACTIVO', 'BAJA', 'TODOS'];
  protected readonly ordenes: readonly OrdenCenso[] = ['NUMERO', 'NOMBRE', 'ANTIGUEDAD'];

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('CENSO:EDITAR');
  });

  protected readonly estado = signal<Estado>('cargando');
  protected readonly hermanos = signal<HermanoListado[]>([]);
  protected readonly total = signal(0);
  protected readonly pagina = signal(0);
  protected readonly tamano = signal(50);
  protected readonly busqueda = this.fb.group({
    texto: ['', [Validators.maxLength(100)]],
    estado: ['ACTIVO' as FiltroEstado],
    orden: ['NUMERO' as OrdenCenso],
    categoria: [''],
  });
  protected readonly categorias = signal<CategoriaCuota[]>([]);
  protected readonly exportando = signal(false);
  protected readonly errorExportacion = signal<string | null>(null);
  protected readonly hayAnterior = computed(() => this.pagina() > 0);
  protected readonly haySiguiente = computed(
    () => (this.pagina() + 1) * this.tamano() < this.total(),
  );

  ngOnInit(): void {
    void this.cargar();
    // El filtro por categoría es opcional: si la lista no llega, el censo se ve igual.
    this.servicio.categorias().then(
      (c) => this.categorias.set(c),
      () => this.categorias.set([]),
    );
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const { texto, estado, orden, categoria } = this.busqueda.getRawValue();
      const pagina = await this.servicio.listar(
        texto,
        this.pagina(),
        estado,
        orden,
        categoria || null,
      );
      this.hermanos.set(pagina.elementos);
      this.total.set(pagina.total);
      this.tamano.set(pagina.tamano);
      this.estado.set(pagina.elementos.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected buscar(): void {
    this.pagina.set(0);
    void this.cargar();
  }

  protected irA(desplazamiento: number): void {
    this.pagina.update((p) => Math.max(0, p + desplazamiento));
    void this.cargar();
  }

  /** Descarga en Excel lo que muestra la lista (los mismos filtros, sin paginar). */
  protected async exportar(): Promise<void> {
    if (this.exportando()) return;
    this.exportando.set(true);
    this.errorExportacion.set(null);
    try {
      const { texto, estado, orden, categoria } = this.busqueda.getRawValue();
      await this.importacion.exportar({
        buscar: texto,
        estado,
        orden,
        categoria: categoria || null,
      });
    } catch (e) {
      this.errorExportacion.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.exportando.set(false);
    }
  }
}
