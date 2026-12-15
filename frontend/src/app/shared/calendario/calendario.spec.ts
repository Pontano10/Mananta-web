import { describe, expect, it } from 'vitest';
import {
  Evento,
  diasConEventos,
  esDia,
  eventosDelDia,
  horario,
  hoyEnMadrid,
  mover,
  nombresDias,
  posicionInicial,
  rangoDe,
  rejillaMes,
} from './calendario';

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

describe('Cálculos del calendario', () => {
  it('la rejilla del mes tiene 6 semanas que empiezan en lunes', () => {
    const rejilla = rejillaMes('2030-03-17');
    expect(rejilla).toHaveLength(6);
    expect(rejilla[0][0]).toBe('2030-02-25');
    expect(rejilla[0][4]).toBe('2030-03-01');
    expect(rejilla[5][6]).toBe('2030-04-07');
    expect(nombresDias()[0].toLowerCase()).toMatch(/^lun/);
  });

  it('cada vista pide su rango y se mueve por meses o semanas', () => {
    expect(rangoDe('mes', '2030-03-17')).toEqual({ desde: '2030-02-25', hasta: '2030-04-07' });
    expect(rangoDe('semana', '2030-03-17')).toEqual({ desde: '2030-03-11', hasta: '2030-03-17' });
    expect(rangoDe('lista', '2030-02-10')).toEqual({ desde: '2030-02-01', hasta: '2030-02-28' });
    expect(mover('semana', '2030-03-17', 1)).toBe('2030-03-24');
    expect(mover('mes', '2030-12-17', 1)).toBe('2031-01-01');
    expect(mover('lista', '2030-01-31', -1)).toBe('2029-12-01');
  });

  it('un evento de varios días sale en cada uno de sus días', () => {
    const triduo = evento({
      id: 't',
      todoElDia: true,
      fechaInicio: '2030-02-27',
      fechaFin: '2030-03-01',
    });
    const otro = evento();
    expect(eventosDelDia([triduo, otro], '2030-02-28')).toEqual([triduo]);
    expect(eventosDelDia([triduo, otro], '2030-03-02')).toEqual([]);
    expect(diasConEventos([triduo, otro], { desde: '2030-03-01', hasta: '2030-03-31' })).toEqual([
      '2030-03-01',
      '2030-03-12',
    ]);
  });

  it('el horario se escribe según tenga fin, sea de varios días o de todo el día', () => {
    expect(horario(evento())).toBe('19:00–21:00');
    expect(horario(evento({ horaFin: null }))).toBe('19:00');
    expect(horario(evento({ todoElDia: true, horaInicio: null, horaFin: null }))).toBe('');
    expect(horario(evento({ fechaFin: '2030-03-13', horaFin: '01:00:00' }))).toBe(
      '12/03 19:00 – 13/03 01:00',
    );
  });

  it('la posición inicial sale de la URL si vale y si no, hoy y la vista por defecto', () => {
    expect(posicionInicial('semana', '2030-03-17', false)).toEqual({
      vista: 'semana',
      dia: '2030-03-17',
    });
    const hoy = hoyEnMadrid();
    expect(posicionInicial('otra', '2030-02-30', false)).toEqual({ vista: 'mes', dia: hoy });
    expect(posicionInicial(undefined, undefined, true)).toEqual({ vista: 'lista', dia: hoy });
    expect(esDia('2030-02-29')).toBe(false);
    expect(esDia('2032-02-29')).toBe(true);
  });

  it('hoy es el día de Madrid, no el de UTC', () => {
    // 23:30 UTC del 31 de diciembre ya es 1 de enero en Madrid.
    expect(hoyEnMadrid(new Date('2030-12-31T23:30:00Z'))).toBe('2031-01-01');
  });
});
