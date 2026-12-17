import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { vi } from 'vitest';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { RemesaPagina } from './remesa';
import { RemesaNuevaPagina } from './remesa-nueva';
import { RemesasPagina } from './remesas';
import {
  AdeudoRemesa,
  ConfiguracionRemesas,
  DetalleRemesa,
  VistaPreviaRemesa,
} from './tesoreria.service';

const API = '/api/tesoreria/remesas';

const CONFIG: ConfiguracionRemesas = {
  formaEnvio: 'FICHERO_SEPA',
  fechaCobroMinima: '2030-03-05',
  fechaCobroSugerida: '2030-03-08',
  acreedorCompleto: true,
  gastosDevolucion: 0,
};

function adeudo(id: string, importe: number, cambios: Partial<AdeudoRemesa> = {}): AdeudoRemesa {
  return {
    pagadorId: id,
    pagadorNumero: 1,
    titular: `Titular ${id}`,
    ibanFinal: '6789',
    mandatoReferencia: `REF-${id}`,
    mandatoFechaFirma: '2024-01-10',
    secuencia: 'FRST',
    concepto: 'Cuotas',
    importe,
    recibos: [
      { id: `r-${id}`, numero: '2030/000001', hermanoNombre: 'Ana', concepto: 'Cuota', importe },
    ],
    ...cambios,
  };
}

function previa(): VistaPreviaRemesa {
  return {
    fechaCobro: '2030-03-08',
    hasta: '2030-03-31',
    adeudos: [adeudo('p1', 30.1), adeudo('p2', 10.2, { secuencia: 'RCUR' })],
    excluidos: [
      {
        pagadorId: 'p3',
        pagadorNumero: 3,
        titular: 'Sin Mandato',
        motivo: 'SIN_MANDATO',
        recibos: 1,
        importe: 5,
      },
    ],
    recibos: 2,
    total: 40.3,
  };
}

function detalle(cambios: Partial<DetalleRemesa> = {}): DetalleRemesa {
  return {
    id: 'rem-1',
    referencia: 'REM-2030-0001',
    formaEnvio: 'FICHERO_SEPA',
    fechaCobro: '2030-03-08',
    hasta: '2030-03-31',
    estado: 'GENERADA',
    adeudos: 1,
    recibos: 1,
    total: 30.1,
    creado: '2030-03-01T10:00:00Z',
    cargada: null,
    anulada: null,
    motivoAnulacion: null,
    cargable: true,
    lista: [adeudo('p1', 30.1)],
    devueltos: 0,
    importeDevuelto: 0,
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

describe('Remesas SEPA (S30)', () => {
  let backend: HttpTestingController;
  let permisos: string[];

  beforeEach(() => {
    permisos = ['TESORERIA:EDITAR'];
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
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'rem-1' }) } },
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

  it('lista las remesas y guarda la forma de envío por defecto', async () => {
    const f = TestBed.createComponent(RemesasPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === API && r.params.get('pagina') === '0')
      .flush({
        elementos: [detalle()],
        pagina: 0,
        tamano: 25,
        total: 1,
      });
    backend.expectOne(`${API}/configuracion`).flush(CONFIG);
    await esperar(f);
    expect(texto(f)).toContain('REM-2030-0001');
    expect(texto(f)).toContain('tesoreria.remesas.estado.GENERADA');

    const manual = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[name="forma-defecto"][value="MANUAL"]',
    )!;
    manual.click();
    boton(f, 'tesoreria.remesas.guardar')!.click();
    const put = backend.expectOne(`${API}/configuracion`);
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ formaEnvio: 'MANUAL', gastosDevolucion: 0 });
    put.flush({ ...CONFIG, formaEnvio: 'MANUAL' });
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.remesas.config_guardada');
  });

  it('con solo VER no ofrece nueva remesa y avisa si faltan datos del acreedor', async () => {
    permisos = ['TESORERIA:VER'];
    const f = TestBed.createComponent(RemesasPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === API)
      .flush({ elementos: [], pagina: 0, tamano: 25, total: 0 });
    backend.expectOne(`${API}/configuracion`).flush({ ...CONFIG, acreedorCompleto: false });
    await esperar(f);
    expect(texto(f)).not.toContain('tesoreria.remesas.nueva');
    expect(texto(f)).toContain('tesoreria.remesas.acreedor_incompleto');
    expect(texto(f)).toContain('tesoreria.remesas.vacio');
  });

  it('nueva remesa: vista previa, quitar un pagador y generar con el total que se ve', async () => {
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const f = TestBed.createComponent(RemesaNuevaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/configuracion`).flush(CONFIG);
    await esperar(f);
    const fecha = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>('#fecha-cobro')!;
    expect(fecha.value).toBe('2030-03-08');
    expect(fecha.min).toBe('2030-03-05');

    boton(f, 'tesoreria.remesas.ver_previa')!.click();
    const p = backend.expectOne(`${API}/vista-previa`);
    expect(p.request.body).toEqual({ fechaCobro: '2030-03-08', hasta: null });
    p.flush(previa());
    await esperar(f);
    expect(texto(f)).toContain('Titular p1');
    expect(texto(f)).toContain('tesoreria.remesas.motivo.SIN_MANDATO');
    expect(texto(f)).toContain('tesoreria.remesas.secuencia.RCUR');

    const casillas = (f.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
      'input[type="checkbox"]',
    );
    casillas[1].click();
    await esperar(f);
    boton(f, 'tesoreria.remesas.generar')!.click();
    const g = backend.expectOne((r) => r.url === API && r.method === 'POST');
    expect(g.request.body).toEqual({
      fechaCobro: '2030-03-08',
      hasta: '2030-03-31',
      formaEnvio: 'FICHERO_SEPA',
      pagadoresExcluidos: ['p2'],
      totalEsperado: 30.1,
    });
    g.flush(detalle());
    await esperar(f);
    backend
      .expectOne(`${API}/rem-1/xml`)
      .flush(new Blob(['<xml/>']), { headers: { 'Content-Disposition': 'attachment' } });
    await esperar(f);
    expect(navegar).toHaveBeenCalledWith(['/gestion/tesoreria/remesas', 'rem-1']);
  });

  it('si los recibos cambiaron, muestra el error y pide repetir la vista previa', async () => {
    const f = TestBed.createComponent(RemesaNuevaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/configuracion`).flush({ ...CONFIG, formaEnvio: 'MANUAL' });
    await esperar(f);
    boton(f, 'tesoreria.remesas.ver_previa')!.click();
    backend.expectOne(`${API}/vista-previa`).flush(previa());
    await esperar(f);
    boton(f, 'tesoreria.remesas.generar')!.click();
    const g = backend.expectOne((r) => r.url === API && r.method === 'POST');
    expect(g.request.body.formaEnvio).toBe('MANUAL');
    expect(g.request.body.totalEsperado).toBe(40.3);
    g.flush({ error: 'recibos_cambiados', status: 409 }, { status: 409, statusText: 'Conflict' });
    await esperar(f);
    expect(texto(f)).toContain('errores.recibos_cambiados');
    expect(boton(f, 'tesoreria.remesas.generar')).toBeUndefined();
  });

  it('detalle: descarga, marca como cargada tras confirmar y anula con motivo', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    const f = TestBed.createComponent(RemesaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/rem-1`).flush(detalle());
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.remesas.detalle_titulo');
    expect(texto(f)).toContain('Titular p1');

    boton(f, 'tesoreria.remesas.descargar_pdf')!.click();
    const pdf = backend.expectOne((r) => r.url === `${API}/rem-1/relacion`);
    expect(pdf.request.params.get('formato')).toBe('PDF');
    pdf.flush(new Blob(['%PDF']));
    await esperar(f);

    boton(f, 'tesoreria.remesas.cargar')!.click();
    backend
      .expectOne(`${API}/rem-1/carga`)
      .flush(detalle({ estado: 'CARGADA', cargable: false, cargada: '2030-03-09T10:00:00Z' }));
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.remesas.cargada_ok');
    expect(texto(f)).toContain('tesoreria.remesas.estado.CARGADA');
    expect(boton(f, 'tesoreria.remesas.anular')).toBeUndefined();
  });

  it('detalle: anular exige motivo y no se puede cargar antes de la fecha', async () => {
    const f = TestBed.createComponent(RemesaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/rem-1`).flush(detalle({ cargable: false, formaEnvio: 'MANUAL' }));
    await esperar(f);
    expect(boton(f, 'tesoreria.remesas.descargar_xml')).toBeUndefined();
    expect(boton(f, 'tesoreria.remesas.cargar')!.disabled).toBe(true);
    expect(texto(f)).toContain('tesoreria.remesas.cargar_pronto');

    boton(f, 'tesoreria.remesas.anular')!.click();
    await esperar(f);
    const confirmar = boton(f, 'tesoreria.remesas.anular_confirmar')!;
    expect(confirmar.disabled).toBe(true);
    const motivo = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[formcontrolname="motivo"]',
    )!;
    motivo.value = 'El banco lo rechazó';
    motivo.dispatchEvent(new Event('input'));
    await esperar(f);
    (f.nativeElement as HTMLElement).querySelector('form')!.dispatchEvent(new Event('submit'));
    const a = backend.expectOne(`${API}/rem-1/anulacion`);
    expect(a.request.body).toEqual({ motivo: 'El banco lo rechazó', confirmado: false });
    a.flush(detalle({ estado: 'ANULADA', anulada: '2030-03-02T10:00:00Z', motivoAnulacion: 'x' }));
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.remesas.anulada_ok');
  });

  // Estabilización E6: si ya se descargó, anular pide confirmar que el banco no la cobró.
  it('detalle: anular una remesa descargada pide confirmación y la reenvía confirmada', async () => {
    const confirmar = vi.spyOn(window, 'confirm').mockReturnValue(true);
    const f = TestBed.createComponent(RemesaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/rem-1`).flush(detalle({ cargable: false, formaEnvio: 'MANUAL' }));
    await esperar(f);
    boton(f, 'tesoreria.remesas.anular')!.click();
    await esperar(f);
    const motivo = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[formcontrolname="motivo"]',
    )!;
    motivo.value = 'No se envió';
    motivo.dispatchEvent(new Event('input'));
    await esperar(f);
    (f.nativeElement as HTMLElement).querySelector('form')!.dispatchEvent(new Event('submit'));
    backend
      .expectOne(`${API}/rem-1/anulacion`)
      .flush({ error: 'remesa_descargada' }, { status: 409, statusText: 'Conflict' });
    await esperar(f);
    expect(confirmar).toHaveBeenCalledWith('tesoreria.remesas.confirmar_anular_descargada');
    const segunda = backend.expectOne(`${API}/rem-1/anulacion`);
    expect(segunda.request.body).toEqual({ motivo: 'No se envió', confirmado: true });
    segunda.flush(
      detalle({ estado: 'ANULADA', anulada: '2030-03-02T10:00:00Z', motivoAnulacion: 'x' }),
    );
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.remesas.anulada_ok');
  });
});
