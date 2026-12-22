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
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { NgTemplateOutlet } from '@angular/common';
import { ActivatedRoute } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Enfocar, enfocarPorId } from '../../../shared/enfocar/enfocar';
import { errorDe } from '../../../shared/formulario/formulario';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  DatosDonante,
  Donante,
  DonativosService,
  HermanoBuscado,
  NaturalezaDonante,
  PaginaDonantes,
} from './donativos.service';
import { NavegacionDonativos } from './navegacion';

/** Clave del mensaje de un error de la API, con los textos propios de Donativos donde hacen falta. */
export function claveError(err: unknown): string {
  if (!esErrorApi(err)) return 'errores.desconocido';
  if (err.codigo === 'nif_repetido') return 'donativos.donantes.nif_repetido';
  if (err.codigo === 'en_uso') return 'donativos.donantes.en_uso';
  return err.clave;
}

/** Donantes (S41): alta manual o desde un hermano, cambios, archivo y borrado. */
@Component({
  selector: 'mn-donantes',
  imports: [
    Enfocar,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    NavegacionDonativos,
    NgTemplateOutlet,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './donantes.html',
  styleUrls: ['../tablon/tablon.scss', '../tesoreria/tesoreria.scss', './donativos.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DonantesPagina implements OnInit {
  private readonly servicio = inject(DonativosService);
  private readonly sesion = inject(SesionService);

  protected readonly errorDe = errorDe;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly pagina = signal<PaginaDonantes | null>(null);
  protected readonly texto = signal('');
  protected readonly archivados = signal(false);
  protected readonly numeroPagina = signal(0);
  /** `'nuevo'` para el alta, `'hermano'` para el alta desde el censo o el donante en edición. */
  protected readonly editando = signal<Donante | 'nuevo' | 'hermano' | null>(null);
  protected readonly confirmando = signal<{
    donante: Donante;
    accion: 'archivar' | 'borrar';
  } | null>(null);
  protected readonly hermanos = signal<HermanoBuscado[] | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly naturaleza = signal<NaturalezaDonante>('FISICA');

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('DONATIVOS:EDITAR');
  });
  /** Dar de alta desde el censo exige además ver el censo (E10). */
  protected readonly puedeVerCenso = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('CENSO:VER');
  });
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.pagina();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });

  protected readonly formulario = new FormGroup({
    naturaleza: new FormControl<NaturalezaDonante>('FISICA', { nonNullable: true }),
    nombre: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(150)],
    }),
    apellido1: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(80)] }),
    apellido2: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(80)] }),
    nif: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(20)],
    }),
    domicilio: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(200)] }),
    codigoPostal: new FormControl('', {
      nonNullable: true,
      validators: [Validators.pattern(/^\d{5}$/)],
    }),
    localidad: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(100)] }),
    correo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.email, Validators.maxLength(254)],
    }),
    nota: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(500)] }),
  });
  protected readonly busqueda = new FormGroup({
    texto: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(100)] }),
  });

  constructor() {
    const apellido1 = this.formulario.controls.apellido1;
    const aplicar = (n: NaturalezaDonante): void => {
      this.naturaleza.set(n);
      apellido1.setValidators(
        n === 'FISICA'
          ? [Validators.required, Validators.maxLength(80)]
          : [Validators.maxLength(80)],
      );
      apellido1.updateValueAndValidity({ emitEvent: false });
    };
    aplicar('FISICA');
    this.formulario.controls.naturaleza.valueChanges
      .pipe(takeUntilDestroyed(inject(DestroyRef)))
      .subscribe(aplicar);
  }

  /** Cierra el formulario abierto y devuelve el foco al botón que lo abrió. */
  protected cerrar(): void {
    const e = this.editando();
    this.editando.set(null);
    if (e === 'nuevo') enfocarPorId('donantes-nuevo');
    else if (e === 'hermano') enfocarPorId('donantes-hermano');
    else if (e) enfocarPorId('donante-editar-' + e.id);
  }

  protected cancelarConfirmacion(): void {
    const c = this.confirmando();
    this.confirmando.set(null);
    if (c) enfocarPorId(`donante-${c.accion}-${c.donante.id}`);
  }

  private avisar(clave: string): void {
    this.aviso.set(clave);
    enfocarPorId('donantes-aviso');
  }

  private readonly ruta = inject(ActivatedRoute);

  async ngOnInit(): Promise<void> {
    // Desde una incidencia del modelo 182 se llega con ?buscar=nombre (E10).
    const buscar = this.ruta.snapshot.queryParamMap.get('buscar');
    if (buscar) this.texto.set(buscar.trim().slice(0, 100));
    await this.cargar();
  }

  private cargaActual = 0;

  protected async cargar(): Promise<void> {
    const carga = ++this.cargaActual;
    this.estado.set('cargando');
    try {
      const p = await this.servicio.donantes(this.texto(), this.archivados(), this.numeroPagina());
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

  private limpiarMensajes(): void {
    this.error.set(null);
    this.aviso.set(null);
    this.confirmando.set(null);
  }

  protected abrirNuevo(): void {
    this.limpiarMensajes();
    this.formulario.reset();
    this.editando.set('nuevo');
  }

  protected abrirHermano(): void {
    this.limpiarMensajes();
    this.busqueda.reset();
    this.hermanos.set(null);
    this.editando.set('hermano');
  }

  /** Abre la edición con el detalle (NIF y domicilio completos). */
  protected async abrir(d: Donante): Promise<void> {
    this.limpiarMensajes();
    try {
      const completo = await this.servicio.donante(d.id);
      this.formulario.reset({
        naturaleza: completo.naturaleza,
        nombre: completo.nombre,
        apellido1: completo.apellido1 ?? '',
        apellido2: completo.apellido2 ?? '',
        nif: completo.nif,
        domicilio: completo.domicilio ?? '',
        codigoPostal: completo.codigoPostal ?? '',
        localidad: completo.localidad ?? '',
        correo: completo.correo ?? '',
        nota: completo.nota ?? '',
      });
      this.editando.set(completo);
    } catch (err) {
      this.error.set(claveError(err));
    }
  }

  protected async guardar(): Promise<void> {
    const e = this.editando();
    if (!e || e === 'hermano' || this.ocupado()) return;
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      this.error.set('tesoreria.comun.revisa');
      return;
    }
    const v = this.formulario.getRawValue();
    const fisica = v.naturaleza === 'FISICA';
    const datos: DatosDonante = {
      naturaleza: v.naturaleza,
      nombre: v.nombre.trim(),
      apellido1: fisica ? v.apellido1.trim() || null : null,
      apellido2: fisica ? v.apellido2.trim() || null : null,
      nif: v.nif.trim(),
      domicilio: v.domicilio.trim() || null,
      codigoPostal: v.codigoPostal.trim() || null,
      localidad: v.localidad.trim() || null,
      correo: v.correo.trim() || null,
      nota: v.nota.trim() || null,
    };
    this.ocupado.set(true);
    this.error.set(null);
    try {
      if (e === 'nuevo') {
        await this.servicio.crearDonante(datos);
        this.avisar('donativos.donantes.creado');
      } else {
        await this.servicio.modificarDonante(e.id, { ...datos, version: e.version });
        this.avisar('donativos.donantes.guardado');
      }
      this.editando.set(null);
      await this.cargar();
    } catch (err) {
      this.error.set(claveError(err));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async buscarHermanos(): Promise<void> {
    this.error.set(null);
    try {
      this.hermanos.set(
        await this.servicio.buscarHermanos(this.busqueda.getRawValue().texto.trim()),
      );
    } catch (err) {
      this.error.set(claveError(err));
    }
  }

  protected nombreHermano(h: HermanoBuscado): string {
    return [h.nombre, h.apellido1, h.apellido2].filter((p) => !!p).join(' ');
  }

  protected async darDeAlta(h: HermanoBuscado): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.donanteDesdeHermano(h.id);
      this.editando.set(null);
      this.avisar('donativos.donantes.creado_hermano');
      await this.cargar();
    } catch (err) {
      this.error.set(claveError(err));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected pedirConfirmacion(donante: Donante, accion: 'archivar' | 'borrar'): void {
    this.error.set(null);
    this.aviso.set(null);
    this.editando.set(null);
    this.confirmando.set({ donante, accion });
  }

  protected async confirmar(): Promise<void> {
    const c = this.confirmando();
    if (!c || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      if (c.accion === 'borrar') {
        await this.servicio.borrarDonante(c.donante.id);
        this.avisar('donativos.donantes.borrado');
      } else {
        await this.servicio.archivarDonante(c.donante.id, !c.donante.archivado);
        this.avisar(
          c.donante.archivado ? 'donativos.donantes.recuperado' : 'donativos.donantes.archivado',
        );
      }
      this.confirmando.set(null);
      await this.cargar();
    } catch (err) {
      this.error.set(claveError(err));
    } finally {
      this.ocupado.set(false);
    }
  }
}
