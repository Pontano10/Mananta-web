import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { describe, expect, it } from 'vitest';
import { Evento } from './calendario';
import { Posicion, VistaCalendario } from './vista-calendario';

// Datos inventados.
function evento(parcial: Partial<Evento> = {}): Evento {
  return {
    id: 'e-1',
    titulo: 'Culto',
    tipoActo: { id: 't-1', nombre: 'Culto' },
    inicio: '2030-03-12T18:00:00Z',
    fin: '2030-03-12T20:00:00Z',
    todoElDia: false,
    fechaInicio: '2030-03-12',
    horaInicio: '19:00:00',
    fechaFin: '2030-03-12',
    horaFin: '21:00:00',
    lugar: 'Cuartel',
    descripcion: null,
    visibilidad: 'TODOS',
    cancelado: false,
    ...parcial,
  };
}

function crear(vista: 'mes' | 'semana' | 'lista', dia = '2030-03-12', eventos = [evento()]) {
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideTranslateService({ lang: 'es' })],
  });
  const f = TestBed.createComponent(VistaCalendario);
  f.componentRef.setInput('eventos', eventos);
  f.componentRef.setInput('vista', vista);
  f.componentRef.setInput('dia', dia);
  f.componentRef.setInput('rutaDetalle', '/portal/calendario');
  const emitidos: Posicion[] = [];
  f.componentInstance.navegar.subscribe((p) => emitidos.push(p));
  f.detectChanges();
  return { f, emitidos };
}

function texto(f: ComponentFixture<unknown>): string {
  return (f.nativeElement as HTMLElement).textContent ?? '';
}

describe('Vista de calendario', () => {
  it('el mes pinta 42 casillas y solo la elegida entra en el orden de tabulación', () => {
    const { f } = crear('mes');
    const casillas = f.nativeElement.querySelectorAll('button.casilla') as NodeListOf<HTMLElement>;
    expect(casillas).toHaveLength(42);
    const tabulables = Array.from(casillas).filter((c) => c.tabIndex === 0);
    expect(tabulables.map((c) => c.dataset['dia'])).toEqual(['2030-03-12']);
    expect(tabulables[0].getAttribute('aria-pressed')).toBe('true');
    // Debajo, los eventos del día elegido con enlace a su detalle.
    const enlace = f.nativeElement.querySelector('.dia a') as HTMLAnchorElement;
    expect(enlace.getAttribute('href')).toBe('/portal/calendario/e-1');
    expect(texto(f)).toContain('19:00–21:00');
  });

  it('las flechas cambian de día y Av Pág de mes', () => {
    const { f, emitidos } = crear('mes');
    const elegido = f.nativeElement.querySelector('button[data-dia="2030-03-12"]') as HTMLElement;
    elegido.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown' }));
    elegido.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft' }));
    elegido.dispatchEvent(new KeyboardEvent('keydown', { key: 'Home' }));
    elegido.dispatchEvent(new KeyboardEvent('keydown', { key: 'PageDown' }));
    elegido.dispatchEvent(new KeyboardEvent('keydown', { key: 'a' }));
    expect(emitidos.map((p) => p.dia)).toEqual([
      '2030-03-19',
      '2030-03-11',
      '2030-03-11',
      '2030-04-01',
    ]);
  });

  it('los botones cambian de vista y de periodo', () => {
    const { f, emitidos } = crear('semana');
    const botones = Array.from(
      f.nativeElement.querySelectorAll('.barra button') as NodeListOf<HTMLButtonElement>,
    );
    botones.find((b) => b.textContent?.includes('calendario.siguiente'))!.click();
    botones.find((b) => b.textContent?.includes('calendario.vista_lista'))!.click();
    expect(emitidos).toEqual([
      { vista: 'semana', dia: '2030-03-19' },
      { vista: 'lista', dia: '2030-03-12' },
    ]);
    expect(f.nativeElement.querySelectorAll('.semana > li')).toHaveLength(7);
  });

  it('marca los cancelados y los «solo cargos», y la lista vacía lo dice', () => {
    const { f } = crear('lista', '2030-03-12', [
      evento({ cancelado: true, visibilidad: 'SOLO_CARGOS', tipoActo: null }),
    ]);
    expect(texto(f)).toContain('calendario.cancelado');
    expect(texto(f)).toContain('calendario.solo_cargos');
    expect(texto(f)).toContain('calendario.otro');
    expect(f.nativeElement.querySelector('li.cancelado')).not.toBeNull();

    TestBed.resetTestingModule();
    const vacio = crear('lista', '2030-03-12', []);
    expect(texto(vacio.f)).toContain('calendario.sin_eventos_mes');
  });
});
