import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../core/api/error-api';
import { Enfocar, enfocarPorId } from '../../shared/enfocar/enfocar';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import {
  Espacio,
  Franja,
  diaSemana,
  hora,
  seSolapan,
  tramo,
} from '../gestion/reservas/reservas.service';
import { hoyMadrid } from '../gestion/reservas/solicitudes';
import { euros } from '../gestion/tesoreria/tesoreria.service';
import {
  ReservasPortalService,
  TramoOcupado,
  horasDeInicio,
  importeEstimado,
} from './reservas-portal.service';

/** «aaaa-mm-dd» + n días. */
function sumarDias(iso: string, dias: number): string {
  const [a, m, d] = iso.split('-').map(Number);
  const fecha = new Date(Date.UTC(a, m - 1, d + dias));
  return fecha.toISOString().slice(0, 10);
}

/** «aaaa-mm-dd» → «dd/mm/aaaa». */
function fechaCorta(iso: string): string {
  const [a, m, d] = iso.split('-');
  return `${d}/${m}/${a}`;
}

/** Campos en el orden de la pantalla y el id del control al que se lleva el foco si tienen error (E8). */
const CONTROLES: [string, string][] = [
  ['espacioId', 'reserva-espacio'],
  ['fecha', 'reserva-fecha'],
  ['franjaId', 'reserva-franja-0'],
  ['horas', 'reserva-horas'],
  ['horaInicio', 'reserva-hora'],
  ['uso', 'reserva-uso'],
  ['personas', 'reserva-personas'],
  ['aceptaNormas', 'reserva-normas'],
];

/**
 * Pedir una reserva (S37): espacio → normas → fecha → franja (y horas) → uso. Enseña lo que ya está
 * ocupado ese día (sin decir de quién) y el importe antes de enviar; el servidor vuelve a comprobarlo todo.
 */
@Component({
  selector: 'mn-reserva-nueva',
  imports: [Enfocar, EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './reserva-nueva.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReservaNuevaPagina implements OnInit {
  private readonly servicio = inject(ReservasPortalService);
  private readonly router = inject(Router);
  private readonly traductor = inject(TranslateService);

  protected readonly euros = euros;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly sinFicha = signal(false);
  protected readonly espacios = signal<Espacio[]>([]);
  protected readonly espacioId = signal<string | null>(null);
  protected readonly fecha = signal('');
  protected readonly franjaId = signal<string | null>(null);
  protected readonly horas = signal<number | null>(null);
  protected readonly horaInicio = signal<string | null>(null);
  protected readonly uso = signal('');
  protected readonly personas = signal('');
  protected readonly aceptaNormas = signal(false);
  protected readonly ocupacion = signal<TramoOcupado[]>([]);
  /** Comprobación de lo ocupado ese día: mientras carga o si falla no se dice «libre» (E8). */
  protected readonly ocupacionEstado = signal<'cargando' | 'listo' | 'error'>('cargando');
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly errores = signal<Record<string, string>>({});

  protected readonly mensaje = computed(() =>
    this.sinFicha() ? 'portal.sin_ficha' : 'portal.reservas.sin_espacios',
  );
  protected readonly espacio = computed(
    () => this.espacios().find((e) => e.id === this.espacioId()) ?? null,
  );
  protected readonly fechaMin = computed(() => {
    const e = this.espacio();
    return e ? sumarDias(hoyMadrid(), e.antelacionMinDias) : '';
  });
  protected readonly fechaMax = computed(() => {
    const e = this.espacio();
    return e ? sumarDias(hoyMadrid(), e.antelacionMaxDias) : '';
  });
  /** Fechas concretas que se pueden elegir, en lugar de «entre N y M días antes» (E8). */
  protected readonly fechasPosibles = computed(() => {
    const min = this.fechaMin();
    const max = this.fechaMax();
    return min && max ? { desde: fechaCorta(min), hasta: fechaCorta(max) } : null;
  });
  /** Franjas que se ofrecen el día elegido. */
  protected readonly franjas = computed(() => {
    const e = this.espacio();
    const f = this.fecha();
    if (!e || !f) return [];
    const dia = diaSemana(f);
    return e.franjas.filter((x) => x.dias.includes(dia));
  });
  protected readonly franja = computed(
    () => this.franjas().find((f) => f.id === this.franjaId()) ?? null,
  );
  protected readonly opcionesHoras = computed(() => {
    const f = this.franja();
    if (!f || f.tipo !== 'HORAS') return [];
    const lista: number[] = [];
    for (let h = f.duracionMinHoras ?? 1; h <= (f.duracionMaxHoras ?? 1); h++) lista.push(h);
    return lista;
  });
  protected readonly opcionesInicio = computed(() => {
    const f = this.franja();
    const h = this.horas();
    if (!f || f.tipo !== 'HORAS' || !h || !f.horaInicio || !f.horaFin) return [];
    return horasDeInicio(hora(f.horaInicio), hora(f.horaFin), h);
  });
  /** Tramo pedido en minutos del día, si ya está completo. */
  private readonly pedido = computed<[number, number] | null>(() => {
    const f = this.franja();
    if (!f) return null;
    if (f.tipo !== 'HORAS') return tramo(f.horaInicio, f.horaFin);
    const inicio = this.horaInicio();
    const h = this.horas();
    if (!inicio || !h) return null;
    const [hh, mm] = inicio.split(':').map(Number);
    return [hh * 60 + mm, hh * 60 + mm + h * 60];
  });
  /** Lo pedido choca con algo ya aprobado ese día. */
  protected readonly chocaConOcupado = computed(() => {
    const p = this.pedido();
    return p !== null && this.ocupacion().some((o) => seSolapan(p, tramo(o.horaInicio, o.horaFin)));
  });
  protected readonly importe = computed(() => {
    const f = this.franja();
    if (!f) return null;
    return importeEstimado(f.coste, f.tipo === 'HORAS' ? this.horas() : null);
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.sinFicha.set(false);
    try {
      const lista = (await this.servicio.espacios()).filter((e) => e.franjas.length);
      this.espacios.set(lista);
      if (lista.length === 1) this.elegirEspacio(lista[0].id);
      this.estado.set(lista.length ? 'listo' : 'vacio');
    } catch (e) {
      if (esErrorApi(e) && e.codigo === 'sin_ficha') {
        this.sinFicha.set(true);
        this.estado.set('vacio');
      } else {
        this.estado.set('error');
      }
    }
  }

  protected elegirEspacio(id: string): void {
    this.espacioId.set(id || null);
    this.aceptaNormas.set(false);
    this.cambiarFecha(this.fecha());
  }

  protected cambiarFecha(valor: string): void {
    this.fecha.set(valor);
    this.franjaId.set(null);
    this.horas.set(null);
    this.horaInicio.set(null);
    this.comprobarOcupacion();
  }

  protected comprobarOcupacion(): void {
    this.ocupacion.set([]);
    const e = this.espacio();
    const valor = this.fecha();
    if (!e || !valor) return;
    this.ocupacionEstado.set('cargando');
    const vigente = () => this.fecha() === valor && this.espacioId() === e.id;
    this.servicio.ocupacion(e.id, valor, valor).then(
      (tramos) => {
        if (!vigente()) return;
        this.ocupacion.set(tramos);
        this.ocupacionEstado.set('listo');
      },
      () => {
        if (vigente()) this.ocupacionEstado.set('error');
      },
    );
  }

  protected elegirFranja(f: Franja): void {
    this.franjaId.set(f.id);
    if (f.tipo === 'HORAS') {
      this.horas.set(f.duracionMinHoras);
      this.horaInicio.set(null);
    } else {
      this.horas.set(null);
      this.horaInicio.set(null);
    }
  }

  protected cambiarHoras(valor: string): void {
    this.horas.set(Number(valor) || null);
    if (!this.opcionesInicio().includes(this.horaInicio() ?? '')) this.horaInicio.set(null);
  }

  protected async enviar(evento: Event): Promise<void> {
    evento.preventDefault();
    const e = this.espacio();
    const f = this.franja();
    const errores: Record<string, string> = {};
    if (!e) errores['espacioId'] = 'portal.reservas.falta_espacio';
    if (!this.fecha()) errores['fecha'] = 'portal.reservas.falta_fecha';
    if (!f) errores['franjaId'] = 'portal.reservas.falta_franja';
    if (f?.tipo === 'HORAS' && !this.horaInicio())
      errores['horaInicio'] = 'portal.reservas.falta_hora';
    if (!this.uso().trim()) errores['uso'] = 'portal.reservas.falta_uso';
    const personas = this.personas().trim() ? Number(this.personas()) : null;
    if (personas !== null && (!Number.isInteger(personas) || personas < 1)) {
      errores['personas'] = 'portal.reservas.personas_invalidas';
    }
    if (e?.normas && !this.aceptaNormas()) errores['aceptaNormas'] = 'portal.reservas.falta_normas';
    this.errores.set(errores);
    this.error.set(null);
    if (Object.keys(errores).length || !e || !f) {
      this.error.set('portal.reservas.revisa');
      this.enfocarPrimerError();
      return;
    }
    this.ocupado.set(true);
    try {
      await this.servicio.solicitar({
        espacioId: e.id,
        franjaId: f.id,
        fecha: this.fecha(),
        horaInicio: f.tipo === 'HORAS' ? this.horaInicio() : null,
        horas: f.tipo === 'HORAS' ? this.horas() : null,
        uso: this.uso().trim(),
        personas,
        aceptaNormas: this.aceptaNormas(),
      });
      await this.router.navigate(['/portal/reservas'], {
        state: { aviso: 'portal.reservas.enviada' },
      });
    } catch (err) {
      if (esErrorApi(err)) {
        this.errores.set(Object.fromEntries(err.campos.map((c) => [c.campo, c.mensaje])));
        this.error.set(err.campos.length ? 'portal.reservas.revisa' : err.clave);
        if (err.campos.length) this.enfocarPrimerError();
      } else {
        this.error.set('errores.desconocido');
      }
    } finally {
      this.ocupado.set(false);
    }
  }

  // --- Presentación ------------------------------------------------------------------------------

  protected horario(f: Franja): string {
    const t = (clave: string, p?: Record<string, unknown>) =>
      this.traductor.instant(clave, p) as string;
    if (f.tipo === 'DIA_COMPLETO') return t('reservas.franjas.horario_dia');
    const p = { inicio: hora(f.horaInicio), fin: hora(f.horaFin) };
    if (f.tipo === 'MEDIO_DIA') return t('reservas.franjas.horario_medio', p);
    return t('reservas.franjas.horario_horas', {
      ...p,
      min: f.duracionMinHoras,
      max: f.duracionMaxHoras,
    });
  }

  protected coste(f: Franja): string {
    if (f.coste === null) return this.traductor.instant('reservas.franjas.gratis') as string;
    return f.tipo === 'HORAS'
      ? (this.traductor.instant('reservas.franjas.por_hora', { importe: euros(f.coste) }) as string)
      : euros(f.coste);
  }

  protected textoOcupado(o: TramoOcupado): string {
    return o.horaInicio
      ? (this.traductor.instant('portal.reservas.ocupado_de', {
          inicio: hora(o.horaInicio),
          fin: hora(o.horaFin),
        }) as string)
      : (this.traductor.instant('portal.reservas.ocupado_dia') as string);
  }

  /** Lleva el foco al primer campo con error, en el orden de la pantalla (E8). */
  private enfocarPrimerError(): void {
    const primero = CONTROLES.find(([campo]) => this.errorDe(campo));
    if (primero) enfocarPorId(primero[1]);
  }

  /** Id del mensaje de error de un campo, para enlazarlo con `aria-describedby` (E8). */
  protected idError(campo: string): string | null {
    return this.errorDe(campo) ? `reserva-error-${campo}` : null;
  }

  /** `aria-describedby` con la ayuda (si la hay) y el error del campo. */
  protected describe(campo: string, ayuda?: string): string | null {
    return [ayuda, this.idError(campo)].filter(Boolean).join(' ') || null;
  }

  protected textoHoras(n: number): string {
    return n === 1
      ? (this.traductor.instant('portal.reservas.una_hora') as string)
      : (this.traductor.instant('portal.reservas.n_horas', { n }) as string);
  }

  /** Mensaje de error de un campo: una clave propia o el texto que manda el servidor. */
  protected errorDe(campo: string): string | null {
    return this.errores()[campo] ?? null;
  }
}
