import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { AvisoFacturas } from './aviso-facturas';
import { FacturaForm } from './factura-form';
import {
  ESTADOS_FACTURA,
  EstadoFactura,
  Factura,
  FacturaDetalle,
  FacturasService,
  FiltroFacturas,
  PaginaFacturas,
  PlazoFactura,
  Proveedor,
} from './facturas.service';
import { CategoriaMovimiento, LibroService } from './libro.service';
import { euros, fechaCorta } from './tesoreria.service';
import { Enfocar } from '../../../shared/enfocar/enfocar';

const PLAZOS: readonly PlazoFactura[] = ['vencidas', 'proximas', 'ambas'];

/** Filtro de la lista a partir de la URL (enlaces del correo de aviso y de la ficha del proveedor). */
export function filtroDeUrl(params: Record<string, string | undefined>): FiltroFacturas {
  const filtro: FiltroFacturas = {};
  const estado = params['estado'];
  if (estado && (ESTADOS_FACTURA as readonly string[]).includes(estado)) {
    filtro.estado = estado as EstadoFactura;
  }
  const plazo = params['plazo'];
  if (plazo && (PLAZOS as readonly string[]).includes(plazo)) filtro.plazo = plazo as PlazoFactura;
  if (params['proveedor']) filtro.proveedor = params['proveedor'];
  if (params['q']) filtro.q = params['q'];
  // Sin nada elegido, las pendientes: lo que hay que pagar («todas=1» si se quitaron los filtros a mano).
  const vacio = !filtro.estado && !filtro.plazo && !filtro.proveedor && !filtro.q;
  if (vacio && params['todas'] !== '1') filtro.estado = 'PENDIENTE';
  return filtro;
}

/** Facturas recibidas con filtros, totales y alta (S34). */
@Component({
  selector: 'mn-facturas',
  imports: [
    Enfocar,
    AvisoFacturas,
    EstadoContenido,
    FacturaForm,
    MatButtonModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './facturas.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FacturasPagina implements OnInit {
  private readonly servicio = inject(FacturasService);
  private readonly libro = inject(LibroService);
  private readonly sesion = inject(SesionService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly estados = ESTADOS_FACTURA;
  protected readonly plazos = PLAZOS;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly pagina = signal<PaginaFacturas | null>(null);
  protected readonly proveedores = signal<Proveedor[]>([]);
  protected readonly categorias = signal<CategoriaMovimiento[]>([]);
  protected readonly filtro = signal<FiltroFacturas>({});
  protected readonly numeroPagina = signal(0);
  protected readonly creando = signal(false);
  protected readonly aviso = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly dias = new FormControl(7, {
    nonNullable: true,
    validators: [Validators.required, Validators.min(0), Validators.max(60)],
  });

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.pagina();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });

  async ngOnInit(): Promise<void> {
    this.filtro.set(filtroDeUrl(this.ruta.snapshot.queryParams));
    try {
      const [proveedores, categorias, dias] = await Promise.all([
        this.servicio.proveedores('', true),
        this.libro.categorias(),
        this.servicio.diasAviso(),
      ]);
      this.proveedores.set(proveedores.elementos);
      this.categorias.set(categorias);
      this.dias.setValue(dias);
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
      const p = await this.servicio.facturas(this.filtro(), this.numeroPagina());
      if (carga !== this.cargaActual) return;
      this.pagina.set(p);
      this.estado.set(p.total ? 'listo' : 'vacio');
    } catch {
      if (carga === this.cargaActual) this.estado.set('error');
    }
  }

  protected filtrar(cambio: Partial<FiltroFacturas>): void {
    const siguiente: FiltroFacturas = { ...this.filtro(), ...cambio };
    for (const clave of Object.keys(siguiente) as (keyof FiltroFacturas)[]) {
      if (!siguiente[clave]) delete siguiente[clave];
    }
    this.filtro.set(siguiente);
    this.numeroPagina.set(0);
    void this.router.navigate([], {
      relativeTo: this.ruta,
      queryParams: { todas: Object.keys(siguiente).length ? null : '1', ...siguiente },
      replaceUrl: true,
    });
    void this.cargar();
  }

  protected irA(delta: number): void {
    this.numeroPagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected proveedorCreado(p: Proveedor): void {
    this.proveedores.update((l) => [...l, p]);
  }

  protected async creada(d: FacturaDetalle): Promise<void> {
    this.creando.set(false);
    this.aviso.set('tesoreria.facturas.creada');
    await this.router.navigate(['/gestion/tesoreria/facturas', d.factura.id]);
  }

  protected async guardarDias(): Promise<void> {
    this.error.set(null);
    if (this.dias.invalid) {
      this.dias.markAsTouched();
      this.error.set('tesoreria.facturas.dias_no_validos');
      return;
    }
    try {
      this.dias.setValue(await this.servicio.cambiarDiasAviso(this.dias.value));
      this.aviso.set('tesoreria.facturas.dias_guardados');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    }
  }

  protected chip(f: Factura): string | null {
    if (f.vencida) return 'tesoreria.facturas.chip.vencida';
    if (f.vencePronto) return 'tesoreria.facturas.chip.pronto';
    return null;
  }
}
