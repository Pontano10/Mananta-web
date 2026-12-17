import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { vi } from 'vitest';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { CobroForm, importeDeTexto } from './cobro-form';
import { MorosidadPagina } from './morosidad';
import { ReciboPagina } from './recibo';
import { Recibo } from './tesoreria.service';

const API = '/api/tesoreria';

function recibo(cambios: Partial<Recibo> = {}): Recibo {
  return {
    id: 'r-1',
    ejercicio: 2030,
    numero: '2030/000001',
    hermanoId: 'h-1',
    hermanoNumero: 1,
    hermanoNombre: 'Ana Pérez',
    pagadorId: 'h-1',
    pagadorNombre: 'Ana Pérez',
    concepto: 'Cuota 2030',
    importe: 100,
    prorrateado: false,
    formaPago: 'VENTANILLA',
    estado: 'PENDIENTE',
    fechaInicio: '2030-01-01',
    fechaFin: '2030-12-31',
    tipo: 'ORDINARIA',
    importeCobrado: 0,
    pendiente: 100,
    version: 4,
    ...cambios,
  };
}

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

function texto(f: ComponentFixture<unknown>): string {
  return (f.nativeElement as HTMLElement).textContent ?? '';
}

function boton(f: ComponentFixture<unknown>, clave: string): HTMLButtonElement | undefined {
  return Array.from(
    (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
  ).find((b) => b.textContent?.includes(clave));
}

describe('importeDeTexto (S29)', () => {
  it('acepta coma o punto y rechaza lo que no es un importe', () => {
    expect(importeDeTexto('25,50')).toBe(25.5);
    expect(importeDeTexto(' 10.5 ')).toBe(10.5);
    expect(importeDeTexto('0')).toBeNull();
    expect(importeDeTexto('1,234')).toBeNull();
    expect(importeDeTexto('abc')).toBeNull();
    expect(importeDeTexto('-3')).toBeNull();
    expect(importeDeTexto('1.234,50')).toBe(1234.5);
    expect(importeDeTexto('1.234')).toBe(1234);
  });
});

describe('Cobros y morosidad (S29)', () => {
  let backend: HttpTestingController;
  let permisos: string[];

  beforeEach(() => {
    permisos = ['TESORERIA:EDITAR'];
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([{ path: '**', children: [] }]),
        provideTranslateService({ lang: 'es' }),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'r-1' }) } },
        },
        {
          provide: SesionService,
          useValue: {
            yo: signal(null),
            tienePermiso: (p: string) =>
              permisos.includes(p) ||
              (p.endsWith(':VER') && permisos.includes(p.replace('VER', 'EDITAR'))),
          },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
    vi.restoreAllMocks();
  });

  function formulario(recibos: Recibo[]): { f: ComponentFixture<CobroForm>; hechos: number[] } {
    const f = TestBed.createComponent(CobroForm);
    f.componentRef.setInput('recibos', recibos);
    const hechos: number[] = [];
    f.componentInstance.hecho.subscribe((n) => hechos.push(n));
    f.detectChanges();
    return { f, hechos };
  }

  it('cobra un recibo con la versión que se vio y, sin importe, lo pendiente', async () => {
    const { f, hechos } = formulario([
      recibo({ pendiente: 60, importeCobrado: 40, estado: 'PARCIAL' }),
    ]);
    expect(texto(f)).toContain('tesoreria.cobro.importe');
    (f.nativeElement as HTMLElement).querySelector('form')!.dispatchEvent(new Event('submit'));
    await esperar(f);
    const p = backend.expectOne(`${API}/recibos/r-1/cobros`);
    expect(p.request.body.importe).toBeUndefined();
    expect(p.request.body.version).toBe(4);
    expect(p.request.body.medio).toBe('EFECTIVO');
    p.flush({ recibos: 1, importe: 60 });
    await esperar(f);
    expect(hechos).toEqual([60]);
  });

  it('no envía un importe mal escrito', async () => {
    const { f, hechos } = formulario([recibo()]);
    f.componentInstance['formulario'].controls.importe.setValue('1,234');
    (f.nativeElement as HTMLElement).querySelector('form')!.dispatchEvent(new Event('submit'));
    await esperar(f);
    backend.expectNone(`${API}/recibos/r-1/cobros`);
    expect(texto(f)).toContain('tesoreria.cobro.importe_no_valido');
    expect(hechos).toEqual([]);
  });

  it('cobra a la vez varios recibos del mismo pagador, todos con su versión', async () => {
    const { f, hechos } = formulario([
      recibo(),
      recibo({ id: 'r-2', hermanoId: 'h-2', version: 7, pendiente: 20, importe: 20 }),
    ]);
    expect(texto(f)).not.toContain('tesoreria.cobro.importe_ayuda');
    (f.nativeElement as HTMLElement).querySelector('form')!.dispatchEvent(new Event('submit'));
    await esperar(f);
    const p = backend.expectOne(`${API}/cobros/conjunto`);
    expect(p.request.body.recibos).toEqual([
      { id: 'r-1', version: 4 },
      { id: 'r-2', version: 7 },
    ]);
    p.flush({ recibos: 2, importe: 120 });
    await esperar(f);
    expect(hechos).toEqual([120]);
  });

  it('muestra el error de conflicto sin cerrar el formulario', async () => {
    const { f, hechos } = formulario([recibo()]);
    (f.nativeElement as HTMLElement).querySelector('form')!.dispatchEvent(new Event('submit'));
    await esperar(f);
    backend
      .expectOne(`${API}/recibos/r-1/cobros`)
      .flush({ error: 'conflicto', detail: 'x' }, { status: 409, statusText: 'Conflict' });
    await esperar(f);
    expect(texto(f)).toContain('errores.conflicto');
    expect(hechos).toEqual([]);
  });

  it('el detalle ofrece cobrar y anular solo con EDITAR y un recibo sin cobros', async () => {
    const f = TestBed.createComponent(ReciboPagina);
    f.detectChanges();
    await new Promise((r) => setTimeout(r));
    backend
      .expectOne(`${API}/recibos/r-1`)
      .flush({ recibo: recibo(), cobros: [], anulacionMotivo: null });
    await esperar(f);
    expect(boton(f, 'tesoreria.cobro.registrar')).toBeTruthy();
    expect(boton(f, 'tesoreria.anular.recibo')).toBeTruthy();
    expect(texto(f)).toContain('tesoreria.detalle.sin_cobros');
  });

  it('con un cobro no se puede anular el recibo y el cobro anulado sale tachado con su motivo', async () => {
    const f = TestBed.createComponent(ReciboPagina);
    f.detectChanges();
    await new Promise((r) => setTimeout(r));
    backend.expectOne(`${API}/recibos/r-1`).flush({
      recibo: recibo({ estado: 'PARCIAL', importeCobrado: 40, pendiente: 60 }),
      cobros: [
        {
          id: 'c-1',
          fecha: '2030-02-01',
          importe: 40,
          medio: 'EFECTIVO',
          nota: null,
          creado: '2030-02-01T10:00:00Z',
          anulado: null,
          motivoAnulacion: null,
        },
        {
          id: 'c-2',
          fecha: '2030-02-02',
          importe: 5,
          medio: 'TRANSFERENCIA',
          nota: 'mal',
          creado: '2030-02-02T10:00:00Z',
          anulado: '2030-02-03T10:00:00Z',
          motivoAnulacion: 'Error',
        },
      ],
      anulacionMotivo: null,
    });
    await esperar(f);
    expect(boton(f, 'tesoreria.anular.recibo')).toBeUndefined();
    expect(boton(f, 'tesoreria.anular.cobro')).toBeTruthy();
    expect((f.nativeElement as HTMLElement).querySelectorAll('li.tachado').length).toBe(1);
  });

  // Estabilización E6: anular a mano un cargo del banco hacía que la remesa siguiente lo cobrase otra vez.
  it('un cobro por domiciliación no ofrece anularlo a mano', async () => {
    const f = TestBed.createComponent(ReciboPagina);
    f.detectChanges();
    await new Promise((r) => setTimeout(r));
    backend.expectOne(`${API}/recibos/r-1`).flush({
      recibo: recibo({ estado: 'COBRADO', importeCobrado: 100, pendiente: 0 }),
      cobros: [
        {
          id: 'c-1',
          fecha: '2030-02-01',
          importe: 100,
          medio: 'DOMICILIACION',
          nota: null,
          creado: '2030-02-01T10:00:00Z',
          anulado: null,
          motivoAnulacion: null,
        },
      ],
      anulacionMotivo: null,
    });
    await esperar(f);
    expect(boton(f, 'tesoreria.anular.cobro')).toBeUndefined();
    expect(texto(f)).toContain('tesoreria.anular.cobro_domiciliado');
  });

  it('con solo VER el detalle no muestra acciones de cobro ni anulación', async () => {
    permisos = ['TESORERIA:VER'];
    const f = TestBed.createComponent(ReciboPagina);
    f.detectChanges();
    await new Promise((r) => setTimeout(r));
    backend
      .expectOne(`${API}/recibos/r-1`)
      .flush({ recibo: recibo(), cobros: [], anulacionMotivo: null });
    await esperar(f);
    expect(boton(f, 'tesoreria.cobro.registrar')).toBeUndefined();
    expect(boton(f, 'tesoreria.anular.recibo')).toBeUndefined();
    expect(boton(f, 'tesoreria.detalle.pdf')).toBeTruthy();
  });

  it('la morosidad lista pagadores y, al elegir uno, sus recibos vencidos', async () => {
    const f = TestBed.createComponent(MorosidadPagina);
    f.detectChanges();
    await new Promise((r) => setTimeout(r));
    backend
      .expectOne((r) => r.url === `${API}/morosidad`)
      .flush({
        elementos: [
          {
            pagadorId: 'h-1',
            pagadorNumero: 1,
            pagadorNombre: 'Ana Pérez',
            recibos: 2,
            pendiente: 160,
            masAntiguo: '2030-01-01',
          },
        ],
        pagina: 0,
        tamano: 50,
        total: 1,
        totalPendiente: 160,
        hasta: '2030-12-31',
      });
    await esperar(f);
    expect(texto(f)).toContain('Ana Pérez');
    boton(f, 'Ana Pérez')!.click();
    await new Promise((r) => setTimeout(r));
    backend
      .expectOne((r) => r.url === `${API}/morosidad/h-1`)
      .flush([recibo({ pendiente: 100 }), recibo({ id: 'r-2', pendiente: 60 })]);
    await esperar(f);
    expect(boton(f, 'tesoreria.moroso.cobrar_todo')).toBeTruthy();
  });

  it('la morosidad sin recibos vencidos muestra el estado vacío', async () => {
    const f = TestBed.createComponent(MorosidadPagina);
    f.detectChanges();
    await new Promise((r) => setTimeout(r));
    backend
      .expectOne((r) => r.url === `${API}/morosidad`)
      .flush({
        elementos: [],
        pagina: 0,
        tamano: 50,
        total: 0,
        totalPendiente: 0,
        hasta: '2030-12-31',
      });
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.moroso.vacio');
  });
});
