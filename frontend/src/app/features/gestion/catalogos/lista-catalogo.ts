import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OnInit,
  inject,
  input,
  output,
  signal,
  viewChildren,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { Catalogo, CatalogosService, ElementoCatalogo } from './catalogos.service';

const LARGO_MAXIMO = 100;

/**
 * Lista editable de cargos, actos (S11), perfiles personalizados (S12) o categorías de cuota (S17):
 * añadir, cambiar el nombre, subir o bajar y borrar con confirmación. Las categorías muestran además
 * cuántos hermanos las tienen y se pueden activar, desactivar y marcar por defecto. Sin permiso de edición, solo se consulta. Los botones llevan texto (no solo iconos)
 * para que se entiendan sin ayuda.
 */
@Component({
  selector: 'mn-lista-catalogo',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './lista-catalogo.html',
  styleUrl: './catalogos.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ListaCatalogo implements OnInit {
  private readonly servicio = inject(CatalogosService);
  private readonly fb = inject(FormBuilder).nonNullable;

  readonly catalogo = input.required<Catalogo>();
  readonly puedeEditar = input(false);
  /** Avisa tras cada cambio guardado (alta, nombre, orden o borrado). */
  readonly cambiado = output<void>();

  protected readonly estado = signal<Estado>('cargando');
  protected readonly elementos = signal<ElementoCatalogo[]>([]);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  /** Elemento cuyo nombre se está cambiando. */
  protected readonly editando = signal<string | null>(null);
  /** Elemento pendiente de confirmar su borrado. */
  protected readonly borrando = signal<string | null>(null);

  protected readonly nuevo = this.fb.control('', [
    Validators.required,
    Validators.maxLength(LARGO_MAXIMO),
  ]);
  protected readonly nombreEditado = this.fb.control('', [
    Validators.required,
    Validators.maxLength(LARGO_MAXIMO),
  ]);

  /** Envolturas para que los formularios se envíen con Angular y no recarguen la página. */
  protected readonly formNuevo = this.fb.group({ nombre: this.nuevo });
  protected readonly formEdicion = this.fb.group({ nombre: this.nombreEditado });

  private readonly camposEdicion = viewChildren<ElementRef<HTMLInputElement>>('campoEdicion');

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.mostrar(await this.servicio.listar(this.catalogo()));
    } catch {
      this.estado.set('error');
    }
  }

  protected async anadir(): Promise<void> {
    const nombre = this.nuevo.value.trim();
    if (!nombre || this.nuevo.invalid) {
      this.nuevo.markAsTouched();
      return;
    }
    await this.hacer(async () => {
      const creado = await this.servicio.crear(this.catalogo(), nombre);
      this.mostrar([...this.elementos(), creado]);
      this.nuevo.reset('');
      this.aviso.set('catalogos.anadido');
    });
  }

  protected empezarEdicion(elemento: ElementoCatalogo): void {
    this.borrando.set(null);
    this.error.set(null);
    this.nombreEditado.reset(elemento.nombre);
    this.editando.set(elemento.id);
    setTimeout(() => this.camposEdicion()[0]?.nativeElement.focus());
  }

  protected cancelarEdicion(): void {
    this.editando.set(null);
  }

  protected async guardarNombre(elemento: ElementoCatalogo): Promise<void> {
    const nombre = this.nombreEditado.value.trim();
    if (!nombre || this.nombreEditado.invalid) {
      this.nombreEditado.markAsTouched();
      return;
    }
    await this.hacer(async () => {
      const cambiado = await this.servicio.renombrar(this.catalogo(), elemento.id, nombre);
      this.mostrar(this.elementos().map((e) => (e.id === cambiado.id ? cambiado : e)));
      this.editando.set(null);
      this.aviso.set('catalogos.guardado');
    });
  }

  protected pedirBorrado(elemento: ElementoCatalogo): void {
    this.editando.set(null);
    this.error.set(null);
    this.borrando.set(elemento.id);
  }

  protected cancelarBorrado(): void {
    this.borrando.set(null);
  }

  protected async confirmarBorrado(elemento: ElementoCatalogo): Promise<void> {
    await this.hacer(async () => {
      await this.servicio.borrar(this.catalogo(), elemento.id);
      this.mostrar(this.elementos().filter((e) => e.id !== elemento.id));
      this.borrando.set(null);
      this.aviso.set('catalogos.borrado');
    });
  }

  /** Categorías de cuota (S17): una desactivada no se asigna a fichas nuevas. */
  protected async activar(elemento: ElementoCatalogo, activa: boolean): Promise<void> {
    await this.hacer(async () => {
      const cambiado = await this.servicio.activar(this.catalogo(), elemento.id, activa);
      this.mostrar(this.elementos().map((e) => (e.id === cambiado.id ? cambiado : e)));
      this.aviso.set(activa ? 'catalogos.activada' : 'catalogos.desactivada');
    });
  }

  /** Categorías de cuota (S17): la que se propone en las altas. */
  protected async marcarPorDefecto(elemento: ElementoCatalogo): Promise<void> {
    await this.hacer(async () => {
      this.mostrar(await this.servicio.marcarPorDefecto(this.catalogo(), elemento.id));
      this.aviso.set('catalogos.por_defecto_marcada');
    });
  }

  /** Sube (−1) o baja (+1) un elemento y guarda el orden completo. */
  protected async mover(indice: number, desplazamiento: -1 | 1): Promise<void> {
    const destino = indice + desplazamiento;
    const lista = [...this.elementos()];
    if (destino < 0 || destino >= lista.length) return;
    [lista[indice], lista[destino]] = [lista[destino], lista[indice]];
    await this.hacer(async () => {
      this.mostrar(
        await this.servicio.ordenar(
          this.catalogo(),
          lista.map((e) => e.id),
        ),
      );
      this.aviso.set('catalogos.ordenado');
    });
  }

  protected errorCampo(control: typeof this.nuevo): string | null {
    if (!control.touched || !control.errors) return null;
    if (control.errors['maxlength']) return 'catalogos.error.largo';
    return 'catalogos.error.vacio';
  }

  private async hacer(accion: () => Promise<void>): Promise<void> {
    if (this.ocupado() || !this.puedeEditar()) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      await accion();
      this.cambiado.emit();
    } catch (e) {
      if (esErrorApi(e) && e.codigo === 'en_uso' && this.catalogo() === 'categorias') {
        this.error.set('catalogos.categorias.en_uso');
      } else {
        this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      }
    } finally {
      this.ocupado.set(false);
    }
  }

  private mostrar(elementos: ElementoCatalogo[]): void {
    this.elementos.set(elementos);
    this.estado.set(elementos.length ? 'listo' : 'vacio');
  }
}
