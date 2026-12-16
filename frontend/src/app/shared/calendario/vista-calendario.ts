import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import {
  Evento,
  VISTAS,
  TipoVista,
  diaCorto,
  diaLargo,
  diaSemana,
  diasConEventos,
  diasSemana,
  eventosDelDia,
  hoyEnMadrid,
  horario,
  mesLargo,
  mover,
  nombresDias,
  rangoDe,
  rejillaMes,
  sumarDias,
} from './calendario';

export interface Posicion {
  vista: TipoVista;
  dia: string;
}

/** Títulos que caben en una casilla del mes; el resto se cuenta. */
const MAX_EN_CASILLA = 3;

/**
 * Calendario de eventos en vista de mes, semana o lista (S22), compartido por Gestión y el portal. No
 * pide datos: recibe los eventos del rango que se ve y avisa con `navegar` cuando la persona cambia de
 * vista o de día, para que la página lo refleje en la URL y vuelva a pedirlos.
 *
 * En la vista de mes la rejilla se recorre con las flechas (una sola casilla en el orden de tabulación)
 * y debajo se listan los eventos del día elegido; en el móvil las casillas solo muestran marcas.
 */
@Component({
  selector: 'mn-vista-calendario',
  imports: [MatButtonModule, NgTemplateOutlet, RouterLink, TranslatePipe],
  templateUrl: './vista-calendario.html',
  styleUrl: './vista-calendario.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class VistaCalendario {
  private readonly elemento = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly eventos = input.required<Evento[]>();
  readonly vista = input.required<TipoVista>();
  /** Día de referencia (`aaaa-mm-dd`): el elegido en el mes, uno de la semana o del mes de la lista. */
  readonly dia = input.required<string>();
  /** Ruta base del detalle de un evento (`/portal/calendario` o `/gestion/calendario`). */
  readonly rutaDetalle = input.required<string>();
  /** Si se indica, se ofrece crear un evento en el día elegido (Gestión con permiso de edición). */
  readonly rutaNuevo = input<string | null>(null);
  readonly navegar = output<Posicion>();

  protected readonly vistas = VISTAS;
  protected readonly hoy = hoyEnMadrid();
  protected readonly nombresDias = nombresDias();
  protected readonly diaLargo = diaLargo;
  protected readonly diaCorto = diaCorto;
  protected readonly horario = horario;

  protected readonly rejilla = computed(() => rejillaMes(this.dia()));
  protected readonly semana = computed(() => diasSemana(this.dia()));
  protected readonly mesActual = computed(() => this.dia().slice(0, 7));
  protected readonly diasLista = computed(() =>
    diasConEventos(this.eventos(), rangoDe('lista', this.dia())),
  );
  protected readonly titulo = computed(() => {
    if (this.vista() === 'semana') {
      const dias = this.semana();
      return `${diaCorto(dias[0])} – ${diaCorto(dias[6])} ${dias[6].slice(0, 4)}`;
    }
    const texto = mesLargo(this.dia());
    return texto.charAt(0).toLocaleUpperCase('es') + texto.slice(1);
  });

  protected eventosDe(dia: string): Evento[] {
    return eventosDelDia(this.eventos(), dia);
  }

  protected enCasilla(dia: string): Evento[] {
    return this.eventosDe(dia).slice(0, MAX_EN_CASILLA);
  }

  protected restantes(dia: string): number {
    return Math.max(0, this.eventosDe(dia).length - MAX_EN_CASILLA);
  }

  protected numero(dia: string): number {
    return Number(dia.slice(8, 10));
  }

  protected claveNumero(dia: string): string {
    const n = this.eventosDe(dia).length;
    return n === 0
      ? 'calendario.sin_eventos'
      : n === 1
        ? 'calendario.un_evento'
        : 'calendario.n_eventos';
  }

  protected cambiarVista(vista: TipoVista): void {
    if (vista !== this.vista()) this.navegar.emit({ vista, dia: this.dia() });
  }

  protected ir(delta: -1 | 1): void {
    this.navegar.emit({ vista: this.vista(), dia: mover(this.vista(), this.dia(), delta) });
  }

  protected irAHoy(): void {
    this.navegar.emit({ vista: this.vista(), dia: this.hoy });
  }

  protected elegir(dia: string): void {
    this.navegar.emit({ vista: 'mes', dia });
  }

  /** Flechas, Inicio/Fin (semana) y RePág/AvPág (mes) dentro de la rejilla del mes. */
  protected tecla(evento: KeyboardEvent, dia: string): void {
    const saltos: Record<string, number> = {
      ArrowLeft: -1,
      ArrowRight: 1,
      ArrowUp: -7,
      ArrowDown: 7,
    };
    let destino: string | null = null;
    if (evento.key in saltos) destino = sumarDias(dia, saltos[evento.key]);
    else if (evento.key === 'Home') destino = sumarDias(dia, -diaSemana(dia));
    else if (evento.key === 'End') destino = sumarDias(dia, 6 - diaSemana(dia));
    else if (evento.key === 'PageUp') destino = mover('mes', dia, -1);
    else if (evento.key === 'PageDown') destino = mover('mes', dia, 1);
    if (!destino) return;
    evento.preventDefault();
    this.elegir(destino);
    // Si el día ya está en la rejilla, el foco pasa ya; si es de otro mes, cuando se pinte.
    const enfocar = () =>
      this.elemento.nativeElement
        .querySelector<HTMLButtonElement>(`button[data-dia="${destino}"]`)
        ?.focus();
    enfocar();
    afterNextRender(enfocar, { injector: this.injector });
  }
}
