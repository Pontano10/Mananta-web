import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormArray, FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Enfocar, enfocarPorId } from '../../../shared/enfocar/enfocar';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { aplicarErroresServidor, errorDe } from '../../../shared/formulario/formulario';
import { aniosRecientes } from '../donativos/donativos';
import { hoyMadrid } from '../tesoreria/cobro-form';
import { euros, fechaCorta } from '../tesoreria/tesoreria.service';
import {
  DatosFactura,
  EstadoFacturacion,
  FacturacionService,
  PaginaFacturas,
} from './facturacion.service';
import { LineaForm, LineasFactura, datosDe, nuevaLinea, rutaControl, totalDe } from './lineas';

/** Con IVA; por encima, la factura necesita destinatario (art. 4 del RD 1619/2012). */
const MAXIMO_SIMPLIFICADA = 400;

/** Facturas emitidas (S43): lista por año, estado del envío a Hacienda y factura nueva con revisión previa. */
@Component({
  selector: 'mn-facturas',
  imports: [
    Enfocar,
    EstadoContenido,
    LineasFactura,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './facturas.html',
  styleUrls: ['../tablon/tablon.scss', '../tesoreria/tesoreria.scss', './facturacion.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FacturasEmitidasPagina implements OnInit {
  private readonly servicio = inject(FacturacionService);
  private readonly sesion = inject(SesionService);
  private readonly router = inject(Router);

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly errorDe = errorDe;
  protected readonly hoy = hoyMadrid();
  protected readonly anios = aniosRecientes(this.hoy);
  protected readonly estado = signal<Estado>('cargando');
  protected readonly pagina = signal<PaginaFacturas | null>(null);
  protected readonly envio = signal<EstadoFacturacion | null>(null);
  protected readonly anio = signal<number>(this.anios[0]);
  protected readonly numeroPagina = signal(0);
  protected readonly nueva = signal(false);
  /** Factura revisada, a falta de confirmar: una vez emitida no se puede cambiar. */
  protected readonly revision = signal<DatosFactura | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  private clave = '';

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('FACTURACION:EDITAR');
  });
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.pagina();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });

  protected readonly formulario = new FormGroup({
    conDestinatario: new FormControl(true, { nonNullable: true }),
    destinatario: new FormGroup({
      nombre: new FormControl('', {
        nonNullable: true,
        validators: [Validators.required, Validators.maxLength(120)],
      }),
      nif: new FormControl('', {
        nonNullable: true,
        validators: [Validators.required, Validators.maxLength(20)],
      }),
      domicilio: new FormControl('', {
        nonNullable: true,
        validators: [Validators.required, Validators.maxLength(300)],
      }),
    }),
    fechaOperacion: new FormControl('', { nonNullable: true }),
    lineas: new FormArray<LineaForm>([nuevaLinea()]),
  });
  private readonly valores = toSignal(this.formulario.valueChanges);
  protected readonly total = computed(() => {
    this.valores();
    return totalDe(this.formulario.controls.lineas);
  });
  protected readonly conDestinatario = computed(() => {
    this.valores();
    return this.formulario.controls.conDestinatario.value;
  });

  async ngOnInit(): Promise<void> {
    await Promise.all([this.cargar(), this.cargarEnvio()]);
  }

  private cargaActual = 0;

  protected async cargar(): Promise<void> {
    const carga = ++this.cargaActual;
    this.estado.set('cargando');
    try {
      const p = await this.servicio.facturas(this.anio(), this.numeroPagina());
      if (carga !== this.cargaActual) return;
      this.pagina.set(p);
      this.estado.set(p.total ? 'listo' : 'vacio');
    } catch {
      if (carga === this.cargaActual) this.estado.set('error');
    }
  }

  /** Los avisos del envío son un añadido: si fallan, la lista sigue sirviendo. */
  private async cargarEnvio(): Promise<void> {
    try {
      this.envio.set(await this.servicio.estado());
    } catch {
      this.envio.set(null);
    }
  }

  protected elegirAnio(valor: string): void {
    this.anio.set(Number(valor));
    this.numeroPagina.set(0);
    void this.cargar();
  }

  protected irA(delta: number): void {
    this.numeroPagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected abrirNueva(): void {
    this.clave = crypto.randomUUID();
    this.formulario.controls.lineas.clear();
    this.formulario.controls.lineas.push(nuevaLinea());
    this.formulario.reset();
    this.error.set(null);
    this.revision.set(null);
    this.nueva.set(true);
  }

  protected cancelarNueva(): void {
    this.nueva.set(false);
    enfocarPorId('fac-nueva');
  }

  /** Primer paso: comprueba y enseña el resumen. */
  protected revisar(): void {
    const c = this.formulario.controls;
    const conDestinatario = c.conDestinatario.value;
    if (c.lineas.invalid || (conDestinatario && c.destinatario.invalid)) {
      this.formulario.markAllAsTouched();
      this.error.set('tesoreria.comun.revisa');
      return;
    }
    if (!conDestinatario && this.total() > MAXIMO_SIMPLIFICADA) {
      this.error.set('facturacion.falta_destinatario');
      return;
    }
    const d = c.destinatario.getRawValue();
    this.error.set(null);
    this.revision.set({
      clave: this.clave,
      destinatario: conDestinatario
        ? { nombre: d.nombre.trim(), nif: d.nif.trim(), domicilio: d.domicilio.trim() }
        : null,
      fechaOperacion: c.fechaOperacion.value || null,
      lineas: datosDe(c.lineas),
    });
  }

  protected corregir(): void {
    this.revision.set(null);
    enfocarPorId('titulo-factura');
  }

  protected async emitir(): Promise<void> {
    const datos = this.revision();
    if (!datos || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const f = await this.servicio.emitir(datos);
      await this.router.navigate(['/gestion/facturacion', f.id]);
    } catch (err) {
      this.revision.set(null);
      if (esErrorApi(err)) {
        aplicarErroresServidor(err.campos, (n) => this.formulario.get(rutaControl(n)));
        this.error.set(err.clave);
      } else {
        this.error.set('errores.desconocido');
      }
    } finally {
      this.ocupado.set(false);
    }
  }
}
