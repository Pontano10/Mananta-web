import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { CategoriaMovimiento, LibroService } from './libro.service';
import { Enfocar } from '../../../shared/enfocar/enfocar';

type TipoCategoria = 'INGRESO' | 'GASTO';

/** Categorías de ingreso y de gasto del libro, con su código del plan contable (S33). */
@Component({
  selector: 'mn-categorias-movimiento',
  imports: [
    Enfocar,
    EstadoContenido,
    MatButtonModule,
    NgTemplateOutlet,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './categorias.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CategoriasMovimientoPagina implements OnInit {
  private readonly servicio = inject(LibroService);
  private readonly sesion = inject(SesionService);

  protected readonly tipos: readonly TipoCategoria[] = ['INGRESO', 'GASTO'];
  protected readonly estado = signal<Estado>('cargando');
  protected readonly categorias = signal<CategoriaMovimiento[]>([]);
  /** Alta de un tipo o categoría en edición. */
  protected readonly nueva = signal<TipoCategoria | null>(null);
  protected readonly editando = signal<CategoriaMovimiento | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });

  protected readonly formulario = new FormGroup({
    nombre: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(80)],
    }),
    codigoPgc: new FormControl('', {
      nonNullable: true,
      validators: [Validators.maxLength(10), Validators.pattern(/^\d*$/)],
    }),
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected deTipo(tipo: TipoCategoria): CategoriaMovimiento[] {
    return this.categorias().filter((c) => c.tipo === tipo);
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const lista = await this.servicio.categorias();
      this.categorias.set(lista);
      this.estado.set(lista.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected abrirNueva(tipo: TipoCategoria): void {
    this.editando.set(null);
    this.aviso.set(null);
    this.formulario.reset();
    this.nueva.set(tipo);
  }

  protected editar(c: CategoriaMovimiento): void {
    this.nueva.set(null);
    this.aviso.set(null);
    this.formulario.setValue({ nombre: c.nombre, codigoPgc: c.codigoPgc ?? '' });
    this.editando.set(c);
  }

  protected cerrar(): void {
    this.nueva.set(null);
    this.editando.set(null);
  }

  protected async guardar(): Promise<void> {
    if (this.ocupado()) return;
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      this.error.set('tesoreria.comun.revisa');
      return;
    }
    const v = this.formulario.getRawValue();
    const pgc = v.codigoPgc.trim() || null;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const c = this.editando();
      const tipo = this.nueva();
      if (c) {
        await this.servicio.modificarCategoria(c, v.nombre.trim(), pgc);
      } else if (tipo) {
        await this.servicio.crearCategoria(tipo, v.nombre.trim(), pgc);
      }
      this.cerrar();
      this.aviso.set('tesoreria.categorias.guardada');
      await this.cargar();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async archivar(c: CategoriaMovimiento, archivada: boolean): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.archivarCategoria(c.id, archivada);
      this.aviso.set(
        archivada ? 'tesoreria.categorias.archivada' : 'tesoreria.categorias.recuperada',
      );
      await this.cargar();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
