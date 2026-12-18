import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { DatosProveedor, FacturasService, PaginaProveedores, Proveedor } from './facturas.service';
import { CategoriaMovimiento, LibroService } from './libro.service';
import { euros } from './tesoreria.service';
import { Enfocar } from '../../../shared/enfocar/enfocar';

/** Proveedores de la entidad: alta, cambios y archivo (S34). */
@Component({
  selector: 'mn-proveedores',
  imports: [
    Enfocar,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    NgTemplateOutlet,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './proveedores.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProveedoresPagina implements OnInit {
  private readonly servicio = inject(FacturasService);
  private readonly libro = inject(LibroService);
  private readonly sesion = inject(SesionService);

  protected readonly euros = euros;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly pagina = signal<PaginaProveedores | null>(null);
  protected readonly categorias = signal<CategoriaMovimiento[]>([]);
  protected readonly texto = signal('');
  protected readonly archivados = signal(false);
  protected readonly numeroPagina = signal(0);
  /** `'nuevo'` para el alta o el proveedor en edición. */
  protected readonly editando = signal<Proveedor | 'nuevo' | null>(null);
  protected readonly archivando = signal<Proveedor | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly categoriasGasto = computed(() =>
    this.categorias().filter((c) => c.tipo === 'GASTO' && !c.archivada),
  );
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.pagina();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });

  protected readonly formulario = new FormGroup({
    nombre: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(120)],
    }),
    nif: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(20)] }),
    correo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.email, Validators.maxLength(254)],
    }),
    telefono: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(30)] }),
    iban: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(42)] }),
    quitarIban: new FormControl(false, { nonNullable: true }),
    categoriaId: new FormControl('', { nonNullable: true }),
    nota: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(500)] }),
  });

  async ngOnInit(): Promise<void> {
    try {
      this.categorias.set(await this.libro.categorias());
    } catch {
      this.estado.set('error');
      return;
    }
    await this.cargar();
  }

  /** Número de la última carga pedida: una respuesta más antigua que llegue tarde se descarta. */
  private cargaActual = 0;

  protected async cargar(): Promise<void> {
    const carga = ++this.cargaActual;
    this.estado.set('cargando');
    try {
      const p = await this.servicio.proveedores(
        this.texto(),
        this.archivados(),
        this.numeroPagina(),
      );
      if (carga !== this.cargaActual) return;
      this.pagina.set(p);
      this.estado.set(p.total ? 'listo' : 'vacio');
    } catch {
      if (carga === this.cargaActual) this.estado.set('error');
    }
  }

  protected buscar(texto: string): void {
    this.texto.set(texto.trim());
    this.numeroPagina.set(0);
    void this.cargar();
  }

  protected verArchivados(si: boolean): void {
    this.archivados.set(si);
    this.numeroPagina.set(0);
    void this.cargar();
  }

  protected irA(delta: number): void {
    this.numeroPagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected abrir(p: Proveedor | 'nuevo'): void {
    this.error.set(null);
    this.aviso.set(null);
    this.archivando.set(null);
    if (p === 'nuevo') {
      this.formulario.reset();
    } else {
      this.formulario.reset({
        nombre: p.nombre,
        nif: p.nif ?? '',
        correo: p.correo ?? '',
        telefono: p.telefono ?? '',
        iban: '',
        quitarIban: false,
        categoriaId: p.categoriaId ?? '',
        nota: p.nota ?? '',
      });
    }
    this.editando.set(p);
  }

  protected async guardar(): Promise<void> {
    const e = this.editando();
    if (!e || this.ocupado()) return;
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      this.error.set('tesoreria.comun.revisa');
      return;
    }
    const v = this.formulario.getRawValue();
    const datos: DatosProveedor = {
      nombre: v.nombre.trim(),
      nif: v.nif.trim() || null,
      correo: v.correo.trim() || null,
      telefono: v.telefono.trim() || null,
      iban: v.iban.trim() || null,
      quitarIban: v.quitarIban,
      categoriaId: v.categoriaId || null,
      nota: v.nota.trim() || null,
    };
    this.ocupado.set(true);
    this.error.set(null);
    try {
      if (e === 'nuevo') {
        await this.servicio.crearProveedor(datos);
        this.aviso.set('tesoreria.proveedores.creado');
      } else {
        await this.servicio.modificarProveedor(e.id, { ...datos, version: e.version });
        this.aviso.set('tesoreria.proveedores.guardado');
      }
      this.editando.set(null);
      await this.cargar();
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async archivar(): Promise<void> {
    const p = this.archivando();
    if (!p || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.archivarProveedor(p.id, !p.archivado);
      this.archivando.set(null);
      this.aviso.set(
        p.archivado ? 'tesoreria.proveedores.recuperado' : 'tesoreria.proveedores.archivado',
      );
      await this.cargar();
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
