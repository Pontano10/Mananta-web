import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { ConfigIngreso } from './config-ingreso';
import {
  CuotaIngreso,
  CuotasVista,
  FRACCIONAMIENTOS,
  Fraccionamiento,
  PLAZOS,
  TesoreriaService,
  euros,
  leerImporte,
  repartoPlazos,
} from './tesoreria.service';

/** Cuota anual por categoría, fraccionamiento por defecto y prorrateo de altas (S27). */
@Component({
  selector: 'mn-cuotas',
  imports: [
    ConfigIngreso,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './cuotas.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CuotasPagina implements OnInit {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);
  private readonly traductor = inject(TranslateService);

  protected readonly euros = euros;
  protected readonly fraccionamientos = FRACCIONAMIENTOS;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly vista = signal<CuotasVista | null>(null);
  protected readonly escritos = signal<Record<string, string>>({});
  protected readonly fraccionamiento = signal<Fraccionamiento>('ANUAL');
  protected readonly prorrateo = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });

  /** Importe por plazo de cada categoría con lo escrito y el fraccionamiento elegido. */
  protected readonly plazos = computed(() => {
    const f = this.fraccionamiento();
    const resultado: Record<string, string> = {};
    for (const [id, texto] of Object.entries(this.escritos())) {
      const importe = leerImporte(texto);
      if (importe === null) continue;
      const { normal, ultimo } = repartoPlazos(importe, f);
      resultado[id] =
        normal === ultimo
          ? euros(normal)
          : this.traductor.instant('tesoreria.cuotas.reparto_ultimo', {
              normal: euros(normal),
              ultimo: euros(ultimo),
            });
    }
    return resultado;
  });
  protected readonly numeroPlazos = computed(() => PLAZOS[this.fraccionamiento()]);
  protected readonly hayErrores = computed(() =>
    Object.values(this.escritos()).some((t) => leerImporte(t) === null),
  );

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(ejercicio?: number): Promise<void> {
    this.estado.set('cargando');
    try {
      this.poner(await this.servicio.cuotas(ejercicio));
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected cambiarEjercicio(delta: number): void {
    const v = this.vista();
    if (v) void this.cargar(v.ejercicio + delta);
  }

  protected escribir(id: string, texto: string): void {
    this.escritos.update((e) => ({ ...e, [id]: texto }));
  }

  protected errorImporte(id: string): boolean {
    const texto = this.escritos()[id];
    return texto !== undefined && texto.trim() !== '' && leerImporte(texto) === null;
  }

  protected async guardarImportes(): Promise<void> {
    const v = this.vista();
    if (!v || this.hayErrores()) return;
    const importes = Object.entries(this.escritos())
      .filter(([, t]) => t.trim() !== '')
      .map(([categoriaId, t]) => ({ categoriaId, importe: leerImporte(t) as number }));
    await this.accion(
      () => this.servicio.guardarImportes(v.ejercicio, importes),
      'tesoreria.cuotas.importes_guardados',
    );
  }

  protected async guardarConfiguracion(): Promise<void> {
    await this.accion(
      () => this.servicio.configurar(this.fraccionamiento(), this.prorrateo()),
      'tesoreria.cuotas.configuracion_guardada',
    );
  }

  /** Solo cambia su apartado: lo escrito sin guardar en los demás se conserva. */
  protected ingresoGuardado(ingreso: CuotaIngreso): void {
    this.vista.update((v) => (v ? { ...v, ingreso } : v));
  }

  protected async copiar(): Promise<void> {
    const v = this.vista();
    if (!v) return;
    // Sobrescribe los importes del ejercicio y lo escrito sin guardar: se pide confirmación si hay algo.
    const hayImportes = Object.values(this.escritos()).some((t) => t.trim() !== '');
    if (
      hayImportes &&
      !window.confirm(this.traductor.instant('tesoreria.cuotas.confirmar_copiar'))
    ) {
      return;
    }
    await this.accion(
      () => this.servicio.copiarDelAnterior(v.ejercicio),
      'tesoreria.cuotas.copiado',
    );
  }

  private async accion(hacer: () => Promise<CuotasVista>, ok: string): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      this.poner(await hacer());
      this.aviso.set(ok);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  private poner(v: CuotasVista): void {
    this.vista.set(v);
    this.fraccionamiento.set(v.fraccionamiento);
    this.prorrateo.set(v.prorrateoAltas);
    const escritos: Record<string, string> = {};
    for (const i of v.importes) {
      escritos[i.categoriaId] =
        i.importeAnual === null ? '' : i.importeAnual.toFixed(2).replace('.', ',');
    }
    this.escritos.set(escritos);
  }
}
