import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { PlazosPago } from './plazos-pago';
import {
  ALCANCES,
  AlcanceCuotaExtra,
  ConvocatoriaCobrable,
  MedioCobro,
  DatosCuotaExtra,
  Fraccionamiento,
  HermanoCuotaExtra,
  ImporteCategoria,
  ResumenEmision,
  TesoreriaService,
  VistaCuotaExtra,
  euros,
  fechaCorta,
  hoyIso,
  leerImporte,
  repartoEnPlazos,
} from './tesoreria.service';

/** Importe de 0,01 a 9.999,99 escrito a la española. */
function importeExtraValido(control: AbstractControl): ValidationErrors | null {
  const valor = leerImporte(String(control.value ?? ''));
  return valor !== null && valor >= 0.01 ? null : { importe: true };
}

/**
 * Una cuota extraordinaria: preparar el borrador, emitirla y gestionar sus hermanos (S28). Con «Asistentes a
 * una convocatoria» (S49), los hermanos salen de los presentes; `?convocatoria=<id>` la deja elegida.
 */
@Component({
  selector: 'mn-extraordinaria',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    PlazosPago,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './extraordinaria.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExtraordinariaPagina implements OnInit {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);
  private readonly traductor = inject(TranslateService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder);

  protected readonly euros = euros;
  protected readonly fecha = fechaCorta;
  protected readonly alcances = ALCANCES;

  protected readonly formulario = this.fb.nonNullable.group({
    concepto: ['', [Validators.required, Validators.maxLength(150)]],
    descripcion: ['', [Validators.maxLength(1000)]],
    importe: ['', [Validators.required, importeExtraValido]],
    fechaCargo: ['', [Validators.required]],
    alcance: ['TODOS' as AlcanceCuotaExtra],
  });

  protected readonly estado = signal<Estado>('cargando');
  protected readonly vista = signal<VistaCuotaExtra | null>(null);
  protected readonly categorias = signal<ImporteCategoria[]>([]);
  protected readonly categoriasElegidas = signal<string[]>([]);
  protected readonly hermanosElegidos = signal<HermanoCuotaExtra[]>([]);
  protected readonly resultados = signal<HermanoCuotaExtra[]>([]);
  protected readonly previa = signal<ResumenEmision | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly intentado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<{ clave: string; recibos?: number } | null>(null);
  protected readonly alcance = signal<AlcanceCuotaExtra>('TODOS');
  protected readonly importeEscrito = signal('');
  protected readonly plazosElegidos = signal(1);
  protected readonly frecuencia = signal<Fraccionamiento>('MENSUAL');
  protected readonly duracionMaxima = signal(12);
  protected readonly convocatorias = signal<ConvocatoriaCobrable[]>([]);
  protected readonly convocatoriaElegida = signal<string | null>(null);
  /** Quién pagó en mano (S49): hermanos marcados, fecha y medio del cobro. */
  protected readonly pagaronEnMano = signal<string[]>([]);
  protected readonly fechaCobro = signal(hoyIso());
  protected readonly medioCobro = signal<MedioCobro>('EFECTIVO');
  protected readonly mediosEnMano: readonly MedioCobro[] = ['EFECTIVO', 'TRANSFERENCIA'];
  /** La convocatoria elegida en la lista, para avisar si ya la cobra otra cuota. */
  protected readonly convocatoriaInfo = computed(
    () => this.convocatorias().find((c) => c.id === this.convocatoriaElegida()) ?? null,
  );

  protected readonly id = signal<string | null>(null);
  protected readonly esNueva = computed(() => this.id() === null);
  protected readonly emitida = computed(() => this.vista()?.cuota.estado === 'EMITIDA');
  /** Cuota de ingreso de un hermano (S50): no cambia de hermano ni se le añaden otros. */
  protected readonly esIngreso = computed(() => this.vista()?.cuota.ingreso ?? false);
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly importeValido = computed(() => {
    const v = leerImporte(this.importeEscrito());
    return v !== null && v >= 0.01 ? v : null;
  });
  protected readonly reparto = computed(() => {
    const v = this.importeValido();
    const n = this.plazosElegidos();
    return v !== null && n > 1 ? repartoEnPlazos(v, n) : null;
  });

  async ngOnInit(): Promise<void> {
    const parametro = this.ruta.snapshot.paramMap.get('id');
    this.id.set(parametro && parametro !== 'nueva' ? parametro : null);
    try {
      const cuotas = await this.servicio.cuotas();
      this.categorias.set(cuotas.importes.filter((c) => c.activa));
      this.duracionMaxima.set(cuotas.ingreso.duracionMaxima);
      const pedida = this.ruta.snapshot.queryParamMap.get('convocatoria');
      if (this.id() === null && pedida) {
        await this.cargarConvocatorias();
        this.cambiarAlcance('ASISTENTES');
        this.elegirConvocatoria(pedida);
      }
      await this.cargar();
    } catch {
      this.estado.set('error');
    }
  }

  protected async cargar(): Promise<void> {
    const id = this.id();
    if (id === null) {
      this.formulario.patchValue({ fechaCargo: hoyIso() });
      this.estado.set('listo');
      return;
    }
    this.estado.set('cargando');
    try {
      this.aplicar(await this.servicio.extraordinaria(id));
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  private aplicar(v: VistaCuotaExtra): void {
    this.vista.set(v);
    this.formulario.setValue({
      concepto: v.cuota.concepto,
      descripcion: v.descripcion ?? '',
      importe: String(v.cuota.importe).replace('.', ','),
      fechaCargo: v.cuota.fechaCargo,
      alcance: v.cuota.alcance,
    });
    this.alcance.set(v.cuota.alcance);
    this.importeEscrito.set(this.formulario.controls.importe.value);
    this.plazosElegidos.set(v.cuota.plazos);
    this.frecuencia.set(v.cuota.frecuencia);
    this.categoriasElegidas.set(v.categorias);
    this.hermanosElegidos.set(v.hermanos);
    this.convocatoriaElegida.set(v.asistencia?.convocatoriaId ?? null);
    if (v.cuota.alcance === 'ASISTENTES' && v.cuota.estado === 'BORRADOR') {
      void this.cargarConvocatorias();
    }
    if (v.cuota.estado === 'EMITIDA') {
      for (const c of ['concepto', 'importe', 'fechaCargo', 'alcance'] as const) {
        this.formulario.controls[c].disable();
      }
    }
  }

  protected cambiarAlcance(valor: string): void {
    this.formulario.controls.alcance.setValue(valor as AlcanceCuotaExtra);
    this.alcance.set(valor as AlcanceCuotaExtra);
    if (valor === 'ASISTENTES') {
      void this.cargarConvocatorias();
    }
  }

  /** Convocatorias celebradas (las 50 más recientes); sin permiso o con error, la lista queda vacía. */
  private async cargarConvocatorias(): Promise<void> {
    if (this.convocatorias().length || !this.puedeEditar()) return;
    try {
      this.convocatorias.set((await this.servicio.convocatoriasCobrables()).elementos);
    } catch {
      this.convocatorias.set([]);
    }
  }

  /** Elige la convocatoria y, si el concepto está vacío, propone «Asistencia: <título>». */
  protected elegirConvocatoria(id: string): void {
    this.convocatoriaElegida.set(id || null);
    const c = this.convocatoriaInfo();
    if (c && !this.formulario.controls.concepto.value.trim()) {
      const concepto = this.traductor.instant('tesoreria.extra.asistencia.concepto', {
        titulo: c.titulo,
      });
      this.formulario.controls.concepto.setValue(concepto.slice(0, 150));
    }
  }

  /** Estado de un hermano de la cuota para el cobro en mano. */
  protected estadoPago(id: string): 'cobrado' | 'remesa' | 'pendiente' {
    const a = this.vista()?.asistencia;
    if (a?.cobrados.includes(id)) return 'cobrado';
    if (a?.enRemesa.includes(id)) return 'remesa';
    return 'pendiente';
  }

  protected alternarPago(id: string, marcado: boolean): void {
    this.pagaronEnMano.update((l) =>
      marcado ? [...new Set([...l, id])] : l.filter((x) => x !== id),
    );
  }

  protected async apuntarPagos(): Promise<void> {
    const id = this.id();
    const hermanos = this.pagaronEnMano();
    if (
      !id ||
      !hermanos.length ||
      !window.confirm(
        this.traductor.instant('tesoreria.extra.en_mano.confirmar', { total: hermanos.length }),
      )
    )
      return;
    await this.ejecutar(async () => {
      const r = await this.servicio.cobrarAsistentes(
        id,
        hermanos,
        this.fechaCobro(),
        this.medioCobro(),
        null,
      );
      this.pagaronEnMano.set([]);
      this.aplicar(await this.servicio.extraordinaria(id));
      this.aviso.set({ clave: 'tesoreria.extra.en_mano.hecho', recibos: r.recibos });
    });
  }

  protected nombresFaltantes(lista: HermanoCuotaExtra[]): string {
    return lista.map((h) => `${h.numero} ${h.nombre}`).join(', ');
  }

  /** Añade los presentes que faltan tras corregir la lista de asistencia. */

  protected async anadirFaltantes(): Promise<void> {
    const id = this.id();
    const faltan = this.vista()?.asistencia?.faltantes.length ?? 0;
    if (
      !id ||
      !window.confirm(
        this.traductor.instant('tesoreria.extra.asistencia.confirmar_faltantes', { total: faltan }),
      )
    )
      return;
    await this.ejecutar(async () => {
      const r = await this.servicio.anadirFaltantes(id);
      this.aplicar(await this.servicio.extraordinaria(id));
      this.aviso.set({ clave: 'tesoreria.extra.hermano_anadido', recibos: r.recibos });
    });
  }

  protected escribirImporte(valor: string): void {
    this.importeEscrito.set(valor);
  }

  protected alternarCategoria(id: string, marcada: boolean): void {
    this.categoriasElegidas.update((l) =>
      marcada ? [...new Set([...l, id])] : l.filter((c) => c !== id),
    );
  }

  protected estaCategoria(id: string): boolean {
    return this.categoriasElegidas().includes(id);
  }

  protected async buscar(texto: string): Promise<void> {
    if (texto.trim().length < 2) {
      this.resultados.set([]);
      return;
    }
    try {
      this.resultados.set(await this.servicio.buscarHermanos(texto.trim()));
    } catch {
      this.resultados.set([]);
    }
  }

  /** En borrador se acumula en la selección; emitida, se añade de verdad (y se crean sus recibos). */
  protected async elegir(h: HermanoCuotaExtra): Promise<void> {
    this.resultados.set([]);
    if (this.hermanosElegidos().some((x) => x.id === h.id)) return;
    const id = this.id();
    if (this.emitida() && id) {
      await this.ejecutar(async () => {
        const r = await this.servicio.anadirHermanos(id, [h.id]);
        this.aplicar(await this.servicio.extraordinaria(id));
        this.aviso.set({ clave: 'tesoreria.extra.hermano_anadido', recibos: r.recibos });
      });
      return;
    }
    this.hermanosElegidos.update((l) => [...l, h]);
  }

  protected async quitar(h: HermanoCuotaExtra): Promise<void> {
    const id = this.id();
    if (!this.emitida() || !id) {
      this.hermanosElegidos.update((l) => l.filter((x) => x.id !== h.id));
      return;
    }
    if (
      !window.confirm(
        this.traductor.instant('tesoreria.extra.confirmar_quitar', { nombre: h.nombre }),
      )
    )
      return;
    await this.ejecutar(async () => {
      await this.servicio.quitarHermano(id, h.id);
      this.aplicar(await this.servicio.extraordinaria(id));
      this.aviso.set({ clave: 'tesoreria.extra.hermano_quitado' });
    });
  }

  private datos(): DatosCuotaExtra | null {
    const f = this.formulario.getRawValue();
    const importe = this.importeValido();
    if (this.formulario.invalid || importe === null) return null;
    return {
      concepto: f.concepto.trim(),
      descripcion: f.descripcion.trim() || null,
      importe,
      fechaCargo: f.fechaCargo,
      plazos: this.plazosElegidos(),
      frecuencia: this.frecuencia(),
      alcance: f.alcance,
      categorias:
        f.alcance === 'CATEGORIAS' || f.alcance === 'ASISTENTES' ? this.categoriasElegidas() : [],
      hermanos: f.alcance === 'HERMANOS' ? this.hermanosElegidos().map((h) => h.id) : [],
      version: this.vista()?.version ?? null,
      convocatoriaId: f.alcance === 'ASISTENTES' ? this.convocatoriaElegida() : null,
    };
  }

  protected async guardar(): Promise<void> {
    this.intentado.set(true);
    this.formulario.markAllAsTouched();
    const datos = this.datos();
    if (!datos) return;
    if (datos.alcance === 'CATEGORIAS' && datos.categorias.length === 0) {
      this.error.set('tesoreria.extra.error.sin_categorias');
      return;
    }
    if (datos.alcance === 'HERMANOS' && datos.hermanos.length === 0) {
      this.error.set('tesoreria.extra.error.sin_hermanos');
      return;
    }
    if (datos.alcance === 'ASISTENTES' && !datos.convocatoriaId) {
      this.error.set('tesoreria.extra.error.sin_convocatoria');
      return;
    }

    await this.ejecutar(async () => {
      const id = this.id();
      const v = id
        ? await this.servicio.editarExtraordinaria(id, datos)
        : await this.servicio.crearExtraordinaria(datos);
      this.previa.set(null);
      if (!id) {
        await this.router.navigate(['/gestion/tesoreria/extraordinarias', v.cuota.id], {
          replaceUrl: true,
        });
        this.id.set(v.cuota.id);
      }
      this.aplicar(v);
      this.aviso.set({ clave: 'tesoreria.extra.guardada' });
    });
  }

  protected async verPrevia(): Promise<void> {
    const id = this.id();
    if (!id) return;
    await this.ejecutar(async () => {
      this.previa.set(await this.servicio.vistaPreviaEmision(id));
    });
  }

  protected async emitir(): Promise<void> {
    const id = this.id();
    if (!id) return;
    await this.ejecutar(async () => {
      const r = await this.servicio.emitirExtraordinaria(id);
      this.previa.set(null);
      this.aplicar(await this.servicio.extraordinaria(id));
      this.aviso.set({ clave: 'tesoreria.extra.emitida_ok', recibos: r.recibos });
    });
  }

  protected async retirar(): Promise<void> {
    const id = this.id();
    if (!id || !window.confirm(this.traductor.instant('tesoreria.extra.confirmar_retirar'))) return;
    await this.ejecutar(async () => {
      await this.servicio.retirarExtraordinaria(id);
      for (const c of ['concepto', 'importe', 'fechaCargo', 'alcance'] as const) {
        this.formulario.controls[c].enable();
      }
      this.aplicar(await this.servicio.extraordinaria(id));
      this.aviso.set({ clave: 'tesoreria.extra.retirada_ok' });
    });
  }

  protected async borrar(): Promise<void> {
    const id = this.id();
    if (!id || !window.confirm(this.traductor.instant('tesoreria.extra.confirmar_borrar'))) return;
    await this.ejecutar(async () => {
      await this.servicio.borrarExtraordinaria(id);
      await this.router.navigate(['/gestion/tesoreria/extraordinarias']);
    });
  }

  private async ejecutar(accion: () => Promise<void>): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      await accion();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
