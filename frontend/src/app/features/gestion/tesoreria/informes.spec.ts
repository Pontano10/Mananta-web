import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { InformesPagina, opcionesDeUrl } from './informes';
import { EstadoTesoreria, InformeResultados, porcentaje } from './informes.service';
import { filtroLibroDeUrl, LibroPagina } from './libro';
import { CuentaTesoreria, Ejercicio, PaginaMovimientos } from './libro.service';
import { ResumenTesoreria } from './resumen-tesoreria';

const API = '/api/tesoreria';

function ejercicio(n: number, estado: 'ABIERTO' | 'CERRADO' = 'ABIERTO'): Ejercicio {
  return {
    ejercicio: n,
    etiqueta: String(n),
    inicio: `${n}-01-01`,
    fin: `${n}-12-31`,
    estado,
    cerrado: null,
    ingresos: 0,
    gastos: 0,
    resultado: 0,
    saldos: [],
    cerrable: false,
    confirmacion: `CERRAR ${n}`,
  };
}

const CUENTAS: CuentaTesoreria[] = [
  {
    id: 'caja',
    tipo: 'CAJA',
    nombre: 'Caja',
    ibanEnmascarado: null,
    uso: 'EFECTIVO',
    codigoPgc: null,
    saldoApertura: 0,
    ejercicioApertura: 2030,
    ejercicioAperturaEtiqueta: '2030',
    aperturaEditable: true,
    archivada: false,
    saldo: 0,
    version: 0,
  },
];

function resultados(cambios: Partial<InformeResultados> = {}): InformeResultados {
  return {
    ejercicio: 2030,
    etiqueta: '2030',
    inicio: '2030-01-01',
    fin: '2030-12-31',
    provisional: true,
    anterior: 2029,
    etiquetaAnterior: '2029',
    cuentaId: null,
    cuentaNombre: null,
    ingresos: [
      {
        categoriaId: 'don',
        nombre: 'Donativos',
        codigoPgc: '723',
        archivada: false,
        importe: 100.1,
        porcentaje: 80,
        anterior: 200,
        diferencia: -99.9,
        variacion: -50,
      },
    ],
    gastos: [
      {
        categoriaId: 'flo',
        nombre: 'Flores y cera',
        codigoPgc: '602',
        archivada: true,
        importe: 30.05,
        porcentaje: 100,
        anterior: 0,
        diferencia: 30.05,
        variacion: null,
      },
    ],
    totalIngresos: 100.1,
    totalGastos: 30.05,
    resultado: 70.05,
    ingresosAnterior: 200,
    gastosAnterior: 0,
    resultadoAnterior: 200,
    meses: Array.from({ length: 12 }, (_, i) => ({
      anio: 2030,
      mes: i + 1,
      desde: `2030-${String(i + 1).padStart(2, '0')}-01`,
      hasta: `2030-${String(i + 1).padStart(2, '0')}-28`,
      ingresos: i === 2 ? 100.1 : 0,
      gastos: i === 2 ? 30.05 : 0,
      resultado: i === 2 ? 70.05 : 0,
      acumulado: i >= 2 ? 70.05 : 0,
    })),
    ...cambios,
  };
}

function estadoTesoreria(): EstadoTesoreria {
  const saldo = {
    cuentaId: 'caja',
    nombre: 'Caja',
    tipo: 'CAJA' as const,
    archivada: false,
    inicial: 0,
    ingresos: 130,
    gastos: 0,
    traspasosEntrada: 0,
    traspasosSalida: 50,
    saldoFinal: 80,
  };
  return {
    ejercicio: 2030,
    etiqueta: '2030',
    inicio: '2030-01-01',
    fin: '2030-12-31',
    provisional: false,
    cuentas: [saldo],
    total: { ...saldo, cuentaId: null, nombre: null, tipo: null },
    recibosPendientes: 2,
    pendienteCobro: 100,
    devuelto: 0,
    vencidoCobro: 100,
    facturasPendientes: 1,
    pendientePago: 45.5,
    vencidoPago: 0,
    posicionNeta: 134.5,
    fecha: '2030-06-01',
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

describe('Informes de tesorería (S35)', () => {
  let backend: HttpTestingController;
  let consulta: Record<string, string>;

  beforeEach(() => {
    consulta = {};
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:prueba');
    vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([{ path: '**', children: [] }]),
        provideTranslateService({ lang: 'es' }),
        {
          provide: ActivatedRoute,
          useFactory: () => ({
            snapshot: { queryParams: consulta, queryParamMap: convertToParamMap(consulta) },
          }),
        },
        {
          provide: SesionService,
          useValue: { yo: signal(null), tienePermiso: () => true },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
    vi.restoreAllMocks();
  });

  it('lee de la URL la pestaña, el ejercicio y la comparativa, e ignora lo que no vale', () => {
    expect(opcionesDeUrl({})).toEqual({
      pestana: 'resultados',
      ejercicio: undefined,
      cuenta: undefined,
      meses: false,
      desde: undefined,
      hasta: undefined,
    });
    const o = opcionesDeUrl({ pestana: 'estado', ejercicio: '2029', meses: '1', desde: 'x' });
    expect(o.pestana).toBe('estado');
    expect(o.ejercicio).toBe(2029);
    expect(o.meses).toBe(true);
    expect(o.desde).toBeUndefined();
    expect(opcionesDeUrl({ pestana: 'otra' }).pestana).toBe('resultados');
    expect(filtroLibroDeUrl({ ejercicio: '2030', categoria: 'don', desde: '2030-03-01' })).toEqual({
      ejercicio: 2030,
      categoria: 'don',
      desde: '2030-03-01',
    });
    expect(filtroLibroDeUrl({ tipo: 'OTRO', hasta: 'ayer' })).toEqual({});
    expect(porcentaje(12.5)).toBe('12,5 %');
    expect(porcentaje(null)).toBe('');
  });

  async function abrir(): Promise<ComponentFixture<InformesPagina>> {
    const f = TestBed.createComponent(InformesPagina);
    f.detectChanges();
    backend.expectOne(`${API}/ejercicios`).flush([ejercicio(2030), ejercicio(2029, 'CERRADO')]);
    backend.expectOne(`${API}/cuentas`).flush(CUENTAS);
    await esperar(f);
    return f;
  }

  it('muestra la cuenta de ingresos y gastos con el anterior, avisa de que es provisional y enlaza al libro', async () => {
    consulta['meses'] = '1';
    const f = await abrir();
    backend.expectOne(`${API}/informes/resultados`).flush(resultados());
    await esperar(f);

    expect(texto(f)).toContain('tesoreria.informes.provisional');
    expect(texto(f)).toContain('Donativos');
    expect(texto(f)).toContain('2029');
    expect(texto(f)).toContain('80,0 %');
    expect(texto(f)).toContain('(-50,0 %)');
    expect(texto(f)).toContain('tesoreria.informes.archivada');
    expect(texto(f)).toContain('tesoreria.informes.mes.3');
    const enlace = (f.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
      'a[href*="categoria=don"]',
    );
    expect(enlace?.getAttribute('href')).toContain('ejercicio=2030');
    const pestanas = (f.nativeElement as HTMLElement).querySelectorAll('[role="tab"]');
    expect(pestanas).toHaveLength(4);
    expect(pestanas[0].getAttribute('aria-selected')).toBe('true');
    expect(pestanas[1].getAttribute('tabindex')).toBe('-1');
  });

  it('descarga el PDF de lo que se ve, con el ejercicio y la cuenta elegidos', async () => {
    consulta['ejercicio'] = '2029';
    consulta['cuenta'] = 'caja';
    const f = await abrir();
    const r = backend.expectOne((q) => q.url === `${API}/informes/resultados`);
    expect(r.request.params.get('ejercicio')).toBe('2029');
    expect(r.request.params.get('cuenta')).toBe('caja');
    r.flush(resultados({ provisional: false, anterior: null, etiquetaAnterior: null }));
    await esperar(f);
    expect(texto(f)).not.toContain('tesoreria.informes.provisional');

    boton(f, 'tesoreria.informes.pdf')!.click();
    const pdf = backend.expectOne((q) => q.url === `${API}/informes/resultados/pdf`);
    expect(pdf.request.params.get('ejercicio')).toBe('2029');
    expect(pdf.request.params.get('cuenta')).toBe('caja');
    expect(pdf.request.params.has('meses')).toBe(false);
    pdf.flush(new Blob(['%PDF']));
    await esperar(f);
    expect(URL.createObjectURL).toHaveBeenCalled();
  });

  it('cambia de pestaña al estado de tesorería con las flechas y muestra lo pendiente', async () => {
    const f = await abrir();
    backend.expectOne(`${API}/informes/resultados`).flush(resultados());
    await esperar(f);

    const primera = (f.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '#pestana-resultados',
    )!;
    primera.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight' }));
    backend.expectOne(`${API}/informes/estado`).flush(estadoTesoreria());
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.informes.cobro');
    expect(texto(f)).toContain('tesoreria.informes.col.final');
    expect(
      (f.nativeElement as HTMLElement)
        .querySelector('#pestana-estado')
        ?.getAttribute('aria-selected'),
    ).toBe('true');
  });

  it('un ejercicio sin datos muestra el error en la página y no la tira', async () => {
    consulta['pestana'] = 'comparativa';
    const f = await abrir();
    backend
      .expectOne(`${API}/informes/comparativa`)
      .flush({ error: 'ejercicio_no_encontrado' }, { status: 404, statusText: 'Not Found' });
    await esperar(f);
    expect(texto(f)).toContain('errores.ejercicio_no_encontrado');
    expect(texto(f)).toContain('tesoreria.informes.sin_datos');
  });

  it('la pestaña de morosidad usa la pantalla de morosidad dentro de los informes', async () => {
    consulta['pestana'] = 'morosidad';
    const f = await abrir();
    backend
      .expectOne((q) => q.url === `${API}/morosidad`)
      .flush({
        elementos: [
          {
            pagadorId: 'h-1',
            pagadorNumero: 7,
            pagadorNombre: 'Moroso Prueba',
            recibos: 2,
            pendiente: 30,
            masAntiguo: '2029-01-15',
            hasta30: 10,
            hasta90: 0,
            hasta365: 0,
            masDeUnAnio: 20,
          },
        ],
        pagina: 0,
        tamano: 50,
        total: 1,
        totalPendiente: 30,
        hasta: '2030-06-01',
        hasta30: 10,
        hasta90: 0,
        hasta365: 0,
        masDeUnAnio: 20,
      });
    await esperar(f);
    expect(texto(f)).toContain('Moroso Prueba');
    expect(texto(f)).toContain('tesoreria.moroso.tramo.mas');
    expect((f.nativeElement as HTMLElement).querySelector('h1')?.textContent).toContain(
      'tesoreria.informes.titulo',
    );
    boton(f, 'tesoreria.moroso.pdf')!.click();
    backend.expectOne((q) => q.url === `${API}/morosidad/pdf`).flush(new Blob(['%PDF']));
    await esperar(f);
  });

  it('la tarjeta-resumen calcula el resultado y no se ve si falla', async () => {
    const f = TestBed.createComponent(ResumenTesoreria);
    f.detectChanges();
    backend.expectOne(`${API}/informes/estado`).flush(estadoTesoreria());
    await esperar(f);
    expect(texto(f)).toContain('130,00');
    expect(texto(f)).toContain('45,50');

    const g = TestBed.createComponent(ResumenTesoreria);
    g.detectChanges();
    backend
      .expectOne(`${API}/informes/estado`)
      .flush({ error: 'error_interno' }, { status: 500, statusText: 'Error' });
    await esperar(g);
    expect(texto(g).trim()).toBe('');
  });

  it('el libro toma los filtros de la URL y se descarga en Excel con ellos', async () => {
    consulta['ejercicio'] = '2030';
    consulta['categoria'] = 'don';
    consulta['desde'] = '2030-03-01';
    consulta['hasta'] = '2030-03-31';
    const f = TestBed.createComponent(LibroPagina);
    f.detectChanges();
    backend.expectOne(`${API}/ejercicios`).flush([ejercicio(2030)]);
    backend.expectOne(`${API}/cuentas`).flush(CUENTAS);
    backend.expectOne(`${API}/categorias-movimiento`).flush([]);
    await esperar(f);
    const lista = backend.expectOne((q) => q.url === `${API}/movimientos`);
    expect(lista.request.params.get('categoria')).toBe('don');
    expect(lista.request.params.get('desde')).toBe('2030-03-01');
    const vacia: PaginaMovimientos = {
      elementos: [
        {
          id: 'm1',
          ejercicio: 2030,
          fecha: '2030-03-05',
          tipo: 'INGRESO',
          cuentaId: 'caja',
          cuenta: 'Caja',
          cuentaDestinoId: null,
          cuentaDestino: null,
          categoriaId: 'don',
          categoria: 'Donativos',
          importe: 10,
          concepto: 'Donativo',
          nota: null,
          origen: 'MANUAL',
          reciboId: null,
          remesaId: null,
          facturaId: null,
          editable: true,
          version: 0,
        },
      ],
      pagina: 0,
      tamano: 50,
      total: 1,
      ingresos: 10,
      gastos: 0,
      resultado: 10,
    };
    lista.flush(vacia);
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.libro.entre_fechas');

    boton(f, 'tesoreria.libro.excel')!.click();
    const excel = backend.expectOne((q) => q.url === `${API}/movimientos/excel`);
    expect(excel.request.params.get('categoria')).toBe('don');
    expect(excel.request.params.get('hasta')).toBe('2030-03-31');
    excel.flush(new Blob(['PK']));
    await esperar(f);
    expect(URL.createObjectURL).toHaveBeenCalled();
  });
});
