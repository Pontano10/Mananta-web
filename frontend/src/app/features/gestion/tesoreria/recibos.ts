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
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { AvisoFacturas } from './aviso-facturas';
import { ResumenTesoreria } from './resumen-tesoreria';
import { CobroForm } from './cobro-form';
import {
  CuotasVista,
  ESTADOS_COBRABLES,
  ESTADOS_RECIBO,
  MOTIVOS_CUENTA_INVALIDA,
  TIPOS_RECIBO,
  PaginaRecibos,
  Recibo,
  ResumenGeneracion,
  TesoreriaService,
  euros,
} from './tesoreria.service';

/** Un mes del ejercicio: el número (1–12 desde el inicio) y su nombre. */
export interface MesEjercicio {
  numero: number;
  nombre: string;
}

/** Meses del ejercicio que empieza en `inicio` (AAAA-MM-DD), con su nombre en español. */
export function mesesDelEjercicio(inicio: string): MesEjercicio[] {
  const [anio, mes] = inicio.split('-').map(Number);
  const formato = new Intl.DateTimeFormat('es-ES', { month: 'long', timeZone: 'UTC' });
  return Array.from({ length: 12 }, (_, i) => ({
    numero: i + 1,
    nombre: formato.format(new Date(Date.UTC(anio, mes - 1 + i, 1))),
  }));
}

/** Listado de recibos de la entidad y generación por meses (S27). */
@Component({
  selector: 'mn-recibos',
  imports: [
    AvisoFacturas,
    ResumenTesoreria,
    CobroForm,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './recibos.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RecibosPagina implements OnInit {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);
  private readonly traductor = inject(TranslateService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);

  protected readonly euros = euros;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly cuotas = signal<CuotasVista | null>(null);
  protected readonly pagina = signal<PaginaRecibos | null>(null);
  protected readonly mes = signal<number | undefined>(undefined);
  protected readonly texto = signal('');
  protected readonly tipo = signal('');
  protected readonly extraordinaria = signal<string | undefined>(undefined);
  protected readonly filtroEstado = signal('');
  protected readonly estados = ESTADOS_RECIBO;
  protected readonly seleccion = signal<ReadonlySet<string>>(new Set());
  protected readonly cobrandoSeleccion = signal(false);
  protected readonly numeroPagina = signal(0);

  protected readonly generando = signal(false);
  protected readonly mesGeneracion = signal(1);
  protected readonly previa = signal<ResumenGeneracion | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<{ clave: string; recibos: number; importe?: string } | null>(
    null,
  );

  protected readonly meses = computed(() => {
    const c = this.cuotas();
    return c ? mesesDelEjercicio(c.inicio) : [];
  });
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly seleccionados = computed(
    () => this.pagina()?.elementos.filter((r) => this.seleccion().has(r.id)) ?? [],
  );
  protected readonly cobrables = computed(() =>
    this.seleccionados().filter((r) => ESTADOS_COBRABLES.includes(r.estado)),
  );
  /** Se puede cobrar a la vez si todos los marcados son cobrables y de un mismo pagador. */
  protected readonly puedeCobrarSeleccion = computed(() => {
    const c = this.cobrables();
    return (
      c.length > 0 &&
      c.length === this.seleccionados().length &&
      c.every((r) => r.pagadorId === c[0].pagadorId)
    );
  });
  /** Todos los marcados están devueltos: se pueden volver a remesar (S31). */
  protected readonly puedeVolverARemesar = computed(() => {
    const s = this.seleccionados();
    return s.length > 0 && s.every((r) => r.estado === 'DEVUELTO');
  });
  protected readonly tipos = TIPOS_RECIBO;
  protected readonly hayAnterior = computed(() => this.numeroPagina() > 0);
  protected readonly haySiguiente = computed(() => {
    const p = this.pagina();
    return !!p && (this.numeroPagina() + 1) * p.tamano < p.total;
  });
  protected readonly sinImportes = computed(
    () => (this.previa()?.categoriasSinImporte.length ?? 0) > 0,
  );

  async ngOnInit(): Promise<void> {
    const params = this.ruta.snapshot.queryParamMap;
    const mes = Number(params.get('mes'));
    this.mes.set(mes >= 1 && mes <= 12 ? mes : undefined);
    this.texto.set(params.get('texto') ?? '');
    const tipo = params.get('tipo');
    this.tipo.set(TIPOS_RECIBO.includes(tipo as never) ? (tipo as string) : '');
    this.extraordinaria.set(params.get('extraordinaria') ?? undefined);
    const e = params.get('estado');
    this.filtroEstado.set(ESTADOS_RECIBO.includes(e as never) ? (e as string) : '');
    try {
      const cuotas = await this.servicio.cuotas();
      this.cuotas.set(cuotas);
      await this.cargar();
    } catch {
      this.estado.set('error');
    }
  }

  protected nombreMes(numero: number): string {
    return this.meses().find((m) => m.numero === numero)?.nombre ?? String(numero);
  }

  protected async cargar(): Promise<void> {
    const cuotas = this.cuotas();
    if (!cuotas) return;
    this.estado.set('cargando');
    void this.router.navigate([], {
      relativeTo: this.ruta,
      replaceUrl: true,
      queryParams: {
        mes: this.mes() ?? null,
        texto: this.texto().trim() || null,
        tipo: this.tipo() || null,
        extraordinaria: this.extraordinaria() ?? null,
        estado: this.filtroEstado() || null,
      },
    });
    try {
      const pagina = await this.servicio.recibos(
        this.extraordinaria() ? undefined : cuotas.ejercicio,
        this.mes(),
        this.texto(),
        this.numeroPagina(),
        this.tipo() || undefined,
        this.extraordinaria(),
        this.filtroEstado() || undefined,
      );
      this.pagina.set(pagina);
      this.seleccion.set(new Set());
      this.cobrandoSeleccion.set(false);
      this.estado.set(pagina.total ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected filtrar(mes: string, texto: string, tipo = '', estado = ''): void {
    this.filtroEstado.set(estado);
    this.mes.set(mes ? Number(mes) : undefined);
    this.texto.set(texto);
    this.tipo.set(tipo);
    this.numeroPagina.set(0);
    void this.cargar();
  }

  protected quitarCuota(): void {
    this.extraordinaria.set(undefined);
    this.numeroPagina.set(0);
    void this.cargar();
  }

  protected irA(delta: number): void {
    this.numeroPagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected async abrirGeneracion(): Promise<void> {
    this.generando.set(true);
    this.aviso.set(null);
    this.error.set(null);
    this.mesGeneracion.set(this.mesGeneracion());
    await this.calcularPrevia();
  }

  protected cerrarGeneracion(): void {
    this.generando.set(false);
    this.previa.set(null);
  }

  protected async elegirMes(mes: string): Promise<void> {
    this.mesGeneracion.set(Number(mes));
    await this.calcularPrevia();
  }

  protected async confirmarGeneracion(): Promise<void> {
    const cuotas = this.cuotas();
    if (!cuotas || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const r = await this.servicio.generar(cuotas.ejercicio, this.mesGeneracion());
      this.aviso.set({ clave: 'tesoreria.recibos.generados', recibos: r.recibos });
      this.cerrarGeneracion();
      this.numeroPagina.set(0);
      await this.cargar();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async deshacer(): Promise<void> {
    if (this.ocupado()) return;
    if (!window.confirm(this.traductor.instant('tesoreria.recibos.confirmar_deshacer'))) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const r = await this.servicio.deshacerUltima();
      this.aviso.set({ clave: 'tesoreria.recibos.deshechos', recibos: r.recibos });
      this.numeroPagina.set(0);
      await this.cargar();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected marcar(id: string, marcado: boolean): void {
    this.seleccion.update((actual) => {
      const nuevo = new Set(actual);
      if (marcado) nuevo.add(id);
      else nuevo.delete(id);
      return nuevo;
    });
  }

  protected async cobradoSeleccion(importe: number): Promise<void> {
    this.cobrandoSeleccion.set(false);
    this.aviso.set({ clave: 'tesoreria.cobro.registrado', recibos: 0, importe: euros(importe) });
    await this.cargar();
  }

  protected async descargarPdf(): Promise<void> {
    const ids = this.seleccionados().map((r) => r.id);
    if (!ids.length || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.pdfRecibos(ids);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected formaPago(r: Recibo): string {
    return `tesoreria.forma_pago.${r.formaPago}`;
  }

  private async calcularPrevia(): Promise<void> {
    const cuotas = this.cuotas();
    if (!cuotas) return;
    try {
      this.previa.set(await this.servicio.vistaPrevia(cuotas.ejercicio, this.mesGeneracion()));
    } catch (e) {
      this.previa.set(null);
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    }
  }

  /** Devueltos → pendientes: la próxima remesa los propone otra vez (S31). */
  protected async volverARemesar(): Promise<void> {
    const marcados = this.seleccionados();
    if (!this.puedeVolverARemesar() || this.ocupado()) return;
    const invalida = marcados.some((r) =>
      MOTIVOS_CUENTA_INVALIDA.includes(r.motivoDevolucion ?? ''),
    );
    const clave = invalida
      ? 'tesoreria.devoluciones.confirmar_volver_cuenta'
      : 'tesoreria.devoluciones.confirmar_volver';
    if (!window.confirm(this.traductor.instant(clave))) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      const r = await this.servicio.volverARemesar(
        marcados.map((m) => m.id),
        invalida,
      );
      this.aviso.set({
        clave: 'tesoreria.devoluciones.vuelven_n',
        recibos: r.recibos,
        importe: euros(r.importe),
      });
      await this.cargar();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
