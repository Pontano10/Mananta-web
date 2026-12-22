import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { vi } from 'vitest';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { DevolucionesPagina } from './devoluciones';
import { RecibosPagina } from './recibos';
import { RemesaPagina } from './remesa';
import {
  AdeudoRemesa,
  AnalisisDevoluciones,
  CuotasVista,
  DetalleRemesa,
  Recibo,
  importeEditable,
} from './tesoreria.service';

const API = '/api/tesoreria';

function analisis(cambios: Partial<AnalisisDevoluciones> = {}): AnalisisDevoluciones {
  return {
    formato: 'pain.002.001.03',
    huella: 'a'.repeat(64),
    importadoEl: null,
    devoluciones: [
      {
        remesaId: 'rem-1',
        remesaReferencia: 'REM-2030-0001',
        adeudoId: 'ad-1',
        endToEndId: 'REM-2030-0001-00001',
        pagadorId: 'p1',
        pagadorNumero: 1,
        titular: 'Padre Prueba',
        recibos: 3,
        importe: 30,
        motivo: 'AC04',
        revisarCuenta: true,
        fecha: '2030-03-10',
      },
    ],
    incidencias: [{ tipo: 'NO_ENCONTRADO', referencia: 'X-1', motivo: 'MS02', importe: 1 }],
    otras: 2,
    total: 30,
    gastosPorDefecto: 2.5,
    ...cambios,
  };
}

function adeudo(cambios: Partial<AdeudoRemesa> = {}): AdeudoRemesa {
  return {
    id: 'ad-1',
    pagadorId: 'p1',
    pagadorNumero: 1,
    titular: 'Padre Prueba',
    ibanFinal: '6789',
    mandatoReferencia: 'REF-1',
    mandatoFechaFirma: '2024-01-10',
    secuencia: 'FRST',
    concepto: 'Cuotas',
    importe: 30,
    recibos: [
      { id: 'r-1', numero: '2030/000001', hermanoNombre: 'Padre', concepto: 'Cuota', importe: 10 },
      { id: 'r-2', numero: '2030/000002', hermanoNombre: 'Hija', concepto: 'Cuota', importe: 20 },
    ],
    devolucion: null,
    ...cambios,
  };
}

function remesa(cambios: Partial<DetalleRemesa> = {}): DetalleRemesa {
  return {
    id: 'rem-1',
    referencia: 'REM-2030-0001',
    formaEnvio: 'MANUAL',
    fechaCobro: '2030-03-08',
    hasta: '2030-03-31',
    estado: 'CARGADA',
    adeudos: 1,
    recibos: 2,
    total: 30,
    creado: '2030-03-01T10:00:00Z',
    cargada: '2030-03-08T10:00:00Z',
    anulada: null,
    motivoAnulacion: null,
    cargable: false,
    lista: [adeudo()],
    devueltos: 0,
    importeDevuelto: 0,
    ...cambios,
  };
}

function recibo(cambios: Partial<Recibo> = {}): Recibo {
  return {
    id: 'r-1',
    ejercicio: 2030,
    numero: '2030/000001',
    hermanoId: 'h-1',
    hermanoNumero: 7,
    hermanoNombre: 'Ana Pérez',
    pagadorId: 'h-1',
    pagadorNombre: 'Ana Pérez',
    concepto: 'Cuota 2030',
    importe: 10,
    prorrateado: false,
    formaPago: 'DOMICILIACION',
    estado: 'DEVUELTO',
    fechaInicio: '2030-01-01',
    fechaFin: '2030-12-31',
    tipo: 'ORDINARIA',
    importeCobrado: 0,
    pendiente: 10,
    version: 3,
    motivoDevolucion: 'AM04',
    ...cambios,
  };
}

const CUOTAS: CuotasVista = {
  ejercicio: 2030,
  etiqueta: '2030',
  ejercicioActual: 2030,
  inicio: '2030-01-01',
  fin: '2030-12-31',
  fraccionamiento: 'ANUAL',
  prorrateoAltas: false,
  conRecibos: true,
  ingreso: {
    activa: false,
    concepto: 'Cuota de ingreso',
    importe: null,
    frecuencia: 'MENSUAL',
    plazos: 1,
    duracionMaxima: 12,
  },
  importes: [],
};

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

function elegirFichero(f: ComponentFixture<unknown>, fichero: File): void {
  const entrada = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
    'input[type="file"]',
  )!;
  Object.defineProperty(entrada, 'files', { value: [fichero], configurable: true });
  entrada.dispatchEvent(new Event('change'));
}

describe('Devoluciones (S31)', () => {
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
          useValue: {
            snapshot: {
              paramMap: convertToParamMap({ id: 'rem-1' }),
              queryParamMap: convertToParamMap({}),
            },
          },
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
    // La tarjeta de vencimientos de facturas (S34) de la página de recibos no es objeto de estas pruebas.
    backend.match(`${API}/facturas/resumen-vencimientos`);
    backend.match(`${API}/informes/estado`);
    backend.verify();
    vi.restoreAllMocks();
  });

  async function abrirDevoluciones(): Promise<ComponentFixture<DevolucionesPagina>> {
    const f = TestBed.createComponent(DevolucionesPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === `${API}/devoluciones` && r.method === 'GET')
      .flush({ elementos: [], pagina: 0, tamano: 25, total: 0 });
    await esperar(f);
    return f;
  }

  it('importa: revisa el fichero, muestra incidencias y aplica con los gastos propuestos', async () => {
    const f = await abrirDevoluciones();
    expect(texto(f)).toContain('tesoreria.devoluciones.vacio');
    const fichero = new File(['<Document/>'], 'devoluciones.xml', { type: 'application/xml' });
    elegirFichero(f, fichero);
    const p = backend.expectOne(`${API}/devoluciones/analisis`);
    expect((p.request.body as FormData).get('fichero')).toBe(fichero);
    p.flush(analisis());
    await esperar(f);
    expect(texto(f)).toContain('Padre Prueba');
    expect(texto(f)).toContain('tesoreria.devoluciones.motivos.AC04');
    expect(texto(f)).toContain('tesoreria.devoluciones.revisar_cuenta');
    expect(texto(f)).toContain('tesoreria.devoluciones.incidencia.NO_ENCONTRADO');
    const gastos = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[inputmode="decimal"]',
    )!;
    expect(gastos.value).toBe('2,50');

    boton(f, 'tesoreria.devoluciones.aplicar')!.click();
    const a = backend.expectOne((r) => r.url === `${API}/devoluciones` && r.method === 'POST');
    const cuerpo = a.request.body as FormData;
    expect(cuerpo.get('huella')).toBe('a'.repeat(64));
    expect(cuerpo.get('totalEsperado')).toBe('30');
    expect(cuerpo.get('gastos')).toBe('2.5');
    a.flush({
      importacionId: 'i-1',
      devoluciones: 1,
      recibos: 3,
      importe: 30,
      recibosGastos: 1,
      gastos: 2.5,
    });
    await esperar(f);
    backend
      .expectOne((r) => r.url === `${API}/devoluciones` && r.method === 'GET')
      .flush({
        elementos: [
          {
            id: 'i-1',
            creado: '2030-03-10T09:00:00Z',
            formato: 'pain.002.001.03',
            nombreFichero: 'devoluciones.xml',
            devoluciones: 1,
            incidencias: 1,
            importe: 30,
            gastos: 2.5,
          },
        ],
        pagina: 0,
        tamano: 25,
        total: 1,
      });
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.devoluciones.aplicadas');
    expect(texto(f)).toContain('tesoreria.devoluciones.gastos_creados');
    expect(texto(f)).toContain('devoluciones.xml');
    expect(boton(f, 'tesoreria.devoluciones.aplicar')).toBeUndefined();
  });

  it('un fichero ya importado no se puede aplicar y unos gastos mal escritos tampoco', async () => {
    const f = await abrirDevoluciones();
    elegirFichero(f, new File(['x'], 'a.xml'));
    backend
      .expectOne(`${API}/devoluciones/analisis`)
      .flush(analisis({ importadoEl: '2030-03-09T10:00:00Z' }));
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.devoluciones.ya_importado');
    expect(boton(f, 'tesoreria.devoluciones.aplicar')!.disabled).toBe(true);

    elegirFichero(f, new File(['y'], 'b.xml'));
    backend.expectOne(`${API}/devoluciones/analisis`).flush(analisis());
    await esperar(f);
    const gastos = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[inputmode="decimal"]',
    )!;
    gastos.value = '150';
    gastos.dispatchEvent(new Event('input'));
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.devoluciones.gastos_error');
    expect(boton(f, 'tesoreria.devoluciones.aplicar')!.disabled).toBe(true);
  });

  it('un fichero que no es de devoluciones muestra el error; un XML roto, el detalle del servidor', async () => {
    const f = await abrirDevoluciones();
    elegirFichero(f, new File(['x'], 'a.xml'));
    backend
      .expectOne(`${API}/devoluciones/analisis`)
      .flush(
        { error: 'formato_no_admitido', status: 422 },
        { status: 422, statusText: 'Unprocessable' },
      );
    await esperar(f);
    expect(texto(f)).toContain('errores.formato_no_admitido');

    elegirFichero(f, new File(['x'], 'b.xml'));
    backend
      .expectOne(`${API}/devoluciones/analisis`)
      .flush(
        { error: 'fichero_no_valido', status: 400, detail: 'El fichero no es un XML válido.' },
        { status: 400, statusText: 'Bad Request' },
      );
    await esperar(f);
    expect(texto(f)).toContain('El fichero no es un XML válido.');
    expect(texto(f)).not.toContain('errores.fichero_no_valido');
  });

  it('con solo VER se ve el historial pero no se importa', async () => {
    permisos = ['TESORERIA:VER'];
    const f = await abrirDevoluciones();
    expect((f.nativeElement as HTMLElement).querySelector('input[type="file"]')).toBeNull();
  });

  it('remesa: marca un cargo como devuelto con motivo y gastos por defecto', async () => {
    const f = TestBed.createComponent(RemesaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/remesas/rem-1`).flush(remesa());
    await esperar(f);
    boton(f, 'tesoreria.devoluciones.marcar')!.click();
    backend.expectOne(`${API}/remesas/configuracion`).flush({
      formaEnvio: 'MANUAL',
      fechaCobroMinima: '2030-03-05',
      fechaCobroSugerida: '2030-03-08',
      acreedorCompleto: true,
      gastosDevolucion: 1.5,
    });
    await esperar(f);
    const form = (f.nativeElement as HTMLElement).querySelector('form')!;
    const motivo = form.querySelector<HTMLSelectElement>('select')!;
    expect(motivo.value).toBe('MS02');
    motivo.value = 'AM04';
    motivo.dispatchEvent(new Event('change'));
    await esperar(f);
    form.dispatchEvent(new Event('submit'));
    const p = backend.expectOne(`${API}/remesas/rem-1/adeudos/ad-1/devolucion`);
    expect(p.request.body).toEqual({ motivo: 'AM04', fecha: null, gastos: 1.5 });
    p.flush(
      remesa({
        devueltos: 1,
        importeDevuelto: 30,
        lista: [
          adeudo({
            devolucion: {
              fecha: '2030-03-10',
              motivo: 'AM04',
              origen: 'MANUAL',
              revisarCuenta: false,
              reciboGastosId: 'g-1',
            },
          }),
        ],
      }),
    );
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.devoluciones.marcado_ok');
    expect(texto(f)).toContain('tesoreria.devoluciones.devuelto_el');
    expect(texto(f)).toContain('tesoreria.devoluciones.recibo_gastos');
    expect(boton(f, 'tesoreria.devoluciones.marcar')).toBeUndefined();
  });

  it('remesa: volver a remesar un cargo con cuenta inválida pide la confirmación expresa', async () => {
    const confirmar = vi.spyOn(window, 'confirm').mockReturnValue(true);
    const f = TestBed.createComponent(RemesaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/remesas/rem-1`).flush(
      remesa({
        lista: [
          adeudo({
            devolucion: {
              fecha: '2030-03-10',
              motivo: 'AC04',
              origen: 'IMPORTACION',
              revisarCuenta: true,
              reciboGastosId: null,
            },
          }),
        ],
      }),
    );
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.devoluciones.revisar_cuenta');
    boton(f, 'tesoreria.devoluciones.volver_a_remesar')!.click();
    expect(confirmar).toHaveBeenCalledWith('tesoreria.devoluciones.confirmar_volver_cuenta');
    const p = backend.expectOne(`${API}/recibos/volver-a-remesar`);
    expect(p.request.body).toEqual({ recibos: ['r-1', 'r-2'], confirmado: true });
    p.flush({ recibos: 2, importe: 30 });
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.devoluciones.vuelven_ok');
  });

  it('remesa generada o sin permiso de editar: no se marca nada', async () => {
    permisos = ['TESORERIA:VER'];
    const f = TestBed.createComponent(RemesaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/remesas/rem-1`).flush(remesa());
    await esperar(f);
    expect(boton(f, 'tesoreria.devoluciones.marcar')).toBeUndefined();
  });

  it('recibos: muestra el motivo de un devuelto y lo vuelve a remesar desde la selección', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    const f = TestBed.createComponent(RecibosPagina);
    f.detectChanges();
    await new Promise((r) => setTimeout(r));
    backend.expectOne(`${API}/cuotas`).flush(CUOTAS);
    await new Promise((r) => setTimeout(r));
    backend
      .expectOne((r) => r.url === `${API}/recibos`)
      .flush({ elementos: [recibo()], pagina: 0, tamano: 50, total: 1, totalImporte: 10 });
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.estado.DEVUELTO');
    expect(texto(f)).toContain('tesoreria.devoluciones.motivo_corto');
    (f.nativeElement as HTMLElement)
      .querySelector<HTMLInputElement>('input[type="checkbox"]')!
      .click();
    await esperar(f);
    // Un devuelto también se puede cobrar en ventanilla.
    expect(boton(f, 'tesoreria.recibos.cobrar_seleccion')!.disabled).toBe(false);
    boton(f, 'tesoreria.devoluciones.volver_a_remesar')!.click();
    const p = backend.expectOne(`${API}/recibos/volver-a-remesar`);
    expect(p.request.body).toEqual({ recibos: ['r-1'], confirmado: false });
    p.flush({ recibos: 1, importe: 10 });
    await esperar(f);
    backend
      .expectOne((r) => r.url === `${API}/recibos`)
      .flush({
        elementos: [recibo({ estado: 'PENDIENTE', motivoDevolucion: null })],
        pagina: 0,
        tamano: 50,
        total: 1,
        totalImporte: 10,
      });
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.devoluciones.vuelven_n');
  });

  it('importeEditable da el formato del campo', () => {
    expect(importeEditable(2.5)).toBe('2,50');
    expect(importeEditable(10)).toBe('10,00');
  });
});
