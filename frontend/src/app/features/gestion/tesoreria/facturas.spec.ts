import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { AvisoFacturas } from './aviso-facturas';
import { FacturaPagina } from './factura';
import { FacturasPagina, filtroDeUrl } from './facturas';
import {
  Factura,
  FacturaDetalle,
  PaginaFacturas,
  Proveedor,
  ResumenVencimientos,
  parametrosFacturas,
} from './facturas.service';
import { CategoriaMovimiento, CuentaTesoreria } from './libro.service';
import { ProveedoresPagina } from './proveedores';

const API = '/api/tesoreria';

const CATEGORIAS: CategoriaMovimiento[] = [
  {
    id: 'don',
    tipo: 'INGRESO',
    nombre: 'Donativos',
    codigoPgc: null,
    sistema: false,
    archivada: false,
    version: 0,
  },
  {
    id: 'seg',
    tipo: 'GASTO',
    nombre: 'Seguros',
    codigoPgc: null,
    sistema: false,
    archivada: false,
    version: 0,
  },
  {
    id: 'flo',
    tipo: 'GASTO',
    nombre: 'Flores y cera',
    codigoPgc: null,
    sistema: false,
    archivada: false,
    version: 0,
  },
];

function proveedor(cambios: Partial<Proveedor> = {}): Proveedor {
  return {
    id: 'p1',
    nombre: 'Floristería La Rosa',
    nif: null,
    correo: null,
    telefono: null,
    ibanEnmascarado: null,
    categoriaId: 'flo',
    categoria: 'Flores y cera',
    nota: null,
    archivado: false,
    pendientes: 0,
    importePendiente: 0,
    version: 0,
    ...cambios,
  };
}

function factura(cambios: Partial<Factura> = {}): Factura {
  return {
    id: 'f1',
    proveedorId: 'p1',
    proveedor: 'Floristería La Rosa',
    numero: 'F-15',
    fechaEmision: '2030-03-01',
    fechaVencimiento: '2030-03-31',
    concepto: 'Flores del triduo',
    categoriaId: 'flo',
    categoria: 'Flores y cera',
    importe: 120.5,
    estado: 'PENDIENTE',
    vencida: false,
    vencePronto: false,
    conFichero: true,
    version: 0,
    ...cambios,
  };
}

function detalle(f: Factura = factura(), cambios: Partial<FacturaDetalle> = {}): FacturaDetalle {
  return {
    factura: f,
    nota: null,
    ficheroNombre: 'factura.pdf',
    ficheroTipo: 'application/pdf',
    ficheroTamano: 1234,
    motivoAnulacion: null,
    anulada: null,
    pagos: [],
    ...cambios,
  };
}

function pagina(elementos: Factura[]): PaginaFacturas {
  return {
    elementos,
    pagina: 0,
    tamano: 50,
    total: elementos.length,
    importe: 120.5,
    pendiente: 120.5,
    vencido: 0,
  };
}

const SIN_VENCIMIENTOS: ResumenVencimientos = {
  vencidas: 0,
  importeVencido: 0,
  proximas: 0,
  importeProximo: 0,
  dias: 7,
};

const CUENTAS = [
  { id: 'caja', nombre: 'Caja', uso: 'EFECTIVO', archivada: false },
  { id: 'banco', nombre: 'Banco', uso: 'BANCO', archivada: false },
] as CuentaTesoreria[];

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

function escribir(f: ComponentFixture<unknown>, selector: string, valor: string): void {
  const el = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement | HTMLSelectElement>(
    selector,
  )!;
  el.value = valor;
  el.dispatchEvent(new Event(el instanceof HTMLSelectElement ? 'change' : 'input'));
}

describe('Filtro de facturas (S34)', () => {
  it('sin nada en la URL muestra las pendientes, salvo que se pidan todas', () => {
    expect(filtroDeUrl({})).toEqual({ estado: 'PENDIENTE' });
    expect(filtroDeUrl({ todas: '1' })).toEqual({});
    expect(filtroDeUrl({ plazo: 'ambas' })).toEqual({ plazo: 'ambas' });
    expect(filtroDeUrl({ proveedor: 'p1', estado: 'RARO', plazo: 'otro' })).toEqual({
      proveedor: 'p1',
    });
  });

  it('el plazo se traduce en los parámetros vencidas y proximas', () => {
    const ambas = parametrosFacturas({ plazo: 'ambas', estado: 'PENDIENTE' }, 2);
    expect(ambas.get('vencidas')).toBe('true');
    expect(ambas.get('proximas')).toBe('true');
    expect(ambas.get('estado')).toBe('PENDIENTE');
    expect(ambas.get('pagina')).toBe('2');
    const proximas = parametrosFacturas({ plazo: 'proximas' }, 0);
    expect(proximas.has('vencidas')).toBe(false);
    expect(proximas.get('proximas')).toBe('true');
  });
});

describe('Proveedores y facturas (S34)', () => {
  let backend: HttpTestingController;
  let permisos: string[];
  let consulta: Record<string, string>;
  let parametros: Record<string, string>;

  beforeEach(() => {
    permisos = ['TESORERIA:EDITAR'];
    consulta = {};
    parametros = { id: 'f1' };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([{ path: '**', children: [] }]),
        provideTranslateService({ lang: 'es' }),
        {
          provide: ActivatedRoute,
          useFactory: () => ({
            snapshot: {
              queryParams: consulta,
              paramMap: convertToParamMap(parametros),
            },
          }),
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
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  afterEach(() => backend.verify());

  async function abrirLista(facturas: Factura[], resumen = SIN_VENCIMIENTOS) {
    const f = TestBed.createComponent(FacturasPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === `${API}/proveedores` && r.params.get('archivados') === 'true')
      .flush({ elementos: [proveedor()], pagina: 0, tamano: 50, total: 1 });
    backend.expectOne(`${API}/categorias-movimiento`).flush(CATEGORIAS);
    backend.expectOne(`${API}/facturas/configuracion`).flush({ avisoDias: 7 });
    backend.expectOne(`${API}/facturas/resumen-vencimientos`).flush(resumen);
    await esperar(f);
    backend
      .expectOne((r) => r.url === `${API}/facturas` && r.params.get('pagina') === '0')
      .flush(pagina(facturas));
    await esperar(f);
    return f;
  }

  it('lista las pendientes con su aviso de vencida y filtra por plazo', async () => {
    const f = await abrirLista([factura({ vencida: true })], {
      ...SIN_VENCIMIENTOS,
      vencidas: 1,
      importeVencido: 120.5,
    });
    expect(texto(f)).toContain('Floristería La Rosa');
    expect(texto(f)).toContain('tesoreria.facturas.chip.vencida');
    expect(texto(f)).toContain('tesoreria.facturas.tarjeta.vencidas');

    escribir(f, '#filtro-plazo', 'ambas');
    const peticion = backend.expectOne((r) => r.url === `${API}/facturas`);
    expect(peticion.request.params.get('vencidas')).toBe('true');
    expect(peticion.request.params.get('proximas')).toBe('true');
    expect(peticion.request.params.get('estado')).toBe('PENDIENTE');
    peticion.flush(pagina([]));
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.facturas.vacio');
  });

  it('registra una factura con su PDF y la categoría del proveedor, y abre su ficha', async () => {
    const f = await abrirLista([]);
    const navegar = TestBed.inject(Router).navigate;
    boton(f, 'tesoreria.facturas.nueva')!.click();
    await esperar(f);
    escribir(f, '#fac-proveedor', 'p1');
    escribir(f, 'input[formcontrolname="numero"]', 'F-15');
    escribir(f, 'input[formcontrolname="concepto"]', 'Flores del triduo');
    escribir(f, 'input[formcontrolname="importe"]', '120,50');
    const pdf = new File(['%PDF-1.4'], 'factura.pdf', { type: 'application/pdf' });
    const entrada = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      '#fac-fichero',
    )!;
    Object.defineProperty(entrada, 'files', { value: [pdf] });
    entrada.dispatchEvent(new Event('change'));
    await esperar(f);
    boton(f, 'tesoreria.libro.guardar')!.click();

    const post = backend.expectOne(`${API}/facturas`);
    expect(post.request.method).toBe('POST');
    const cuerpo = post.request.body as FormData;
    expect((cuerpo.get('fichero') as File).name).toBe('factura.pdf');
    const datos = JSON.parse(await (cuerpo.get('datos') as Blob).text());
    expect(datos).toMatchObject({
      proveedorId: 'p1',
      numero: 'F-15',
      categoriaId: 'flo',
      importe: 120.5,
      fechaVencimiento: null,
    });
    post.flush(detalle());
    await esperar(f);
    expect(navegar).toHaveBeenCalledWith(['/gestion/tesoreria/facturas', 'f1']);
  });

  it('un vencimiento anterior a la factura no se envía', async () => {
    const f = await abrirLista([]);
    boton(f, 'tesoreria.facturas.nueva')!.click();
    await esperar(f);
    escribir(f, '#fac-proveedor', 'p1');
    escribir(f, 'input[formcontrolname="numero"]', 'F-16');
    escribir(f, 'input[formcontrolname="fechaEmision"]', '2030-03-10');
    escribir(f, 'input[formcontrolname="fechaVencimiento"]', '2030-03-01');
    escribir(f, 'input[formcontrolname="concepto"]', 'Cera');
    escribir(f, 'input[formcontrolname="importe"]', '10');
    await esperar(f);
    boton(f, 'tesoreria.libro.guardar')!.click();
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.facturas.vencimiento_anterior');
  });

  async function abrirFactura(d: FacturaDetalle) {
    const f = TestBed.createComponent(FacturaPagina);
    f.detectChanges();
    backend.expectOne(`${API}/facturas/f1`).flush(d);
    await esperar(f);
    return f;
  }

  it('paga una factura con la cuenta del banco por defecto', async () => {
    const f = await abrirFactura(detalle());
    boton(f, 'tesoreria.facturas.pagar')!.click();
    backend.expectOne(`${API}/cuentas`).flush(CUENTAS);
    await esperar(f);
    const cuenta = (f.nativeElement as HTMLElement).querySelector<HTMLSelectElement>(
      '#pago-cuenta',
    )!;
    expect(cuenta.value).toBe('banco');
    boton(f, 'tesoreria.facturas.confirmar_pago')!.click();
    const post = backend.expectOne(`${API}/facturas/f1/pago`);
    expect(post.request.body).toMatchObject({ cuentaId: 'banco', version: 0, nota: null });
    post.flush(
      detalle(factura({ estado: 'PAGADA', version: 1 }), {
        pagos: [
          {
            id: 'pg1',
            fecha: '2030-03-20',
            cuentaId: 'banco',
            cuenta: 'Banco',
            importe: 120.5,
            nota: null,
            vigente: true,
            motivo: null,
            deshecho: null,
            movimientoId: 'm1',
          },
        ],
      }),
    );
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.facturas.pagada');
    expect(texto(f)).toContain('tesoreria.facturas.estados.PAGADA');
    expect(boton(f, 'tesoreria.facturas.deshacer')).toBeDefined();
    expect(boton(f, 'tesoreria.facturas.confirmar_pago')).toBeUndefined();
  });

  it('deshacer un pago pide motivo y muestra el error del servidor', async () => {
    const f = await abrirFactura(detalle(factura({ estado: 'PAGADA', version: 1 })));
    boton(f, 'tesoreria.facturas.deshacer')!.click();
    await esperar(f);
    // Sin motivo no se envía nada y se dice qué falta junto al botón.
    boton(f, 'tesoreria.facturas.si.deshacer')!.click();
    await esperar(f);
    backend.expectNone(`${API}/facturas/f1/pago/deshacer`);
    expect(texto(f)).toContain('tesoreria.facturas.falta_motivo');
    escribir(f, 'input[formcontrolname="texto"]', 'Se pagó por el banco');
    await esperar(f);
    boton(f, 'tesoreria.facturas.si.deshacer')!.click();
    const post = backend.expectOne(`${API}/facturas/f1/pago/deshacer`);
    expect(post.request.body).toEqual({ motivo: 'Se pagó por el banco', version: 1 });
    post.flush(
      { error: 'factura_no_pagada', status: 409 },
      { status: 409, statusText: 'Conflict' },
    );
    await esperar(f);
    expect(texto(f)).toContain('errores.factura_no_pagada');
  });

  it('sustituir el fichero pide confirmación y no se ofrece si la factura está pagada', async () => {
    const f = await abrirFactura(detalle());
    const png = new File(['png'], 'nueva.png', { type: 'image/png' });
    const entrada = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      '#fac-sustituir',
    )!;
    Object.defineProperty(entrada, 'files', { value: [png] });
    entrada.dispatchEvent(new Event('change'));
    await esperar(f);
    backend.expectNone(`${API}/facturas/f1/fichero`);
    expect(texto(f)).toContain('tesoreria.facturas.confirmar_sustituir');
    boton(f, 'tesoreria.facturas.si_sustituir')!.click();
    const put = backend.expectOne(`${API}/facturas/f1/fichero`);
    expect(put.request.method).toBe('PUT');
    expect(((put.request.body as FormData).get('fichero') as File).name).toBe('nueva.png');
    put.flush(detalle());
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.facturas.fichero_guardado');

    const pagada = await abrirFactura(detalle(factura({ estado: 'PAGADA' })));
    expect((pagada.nativeElement as HTMLElement).querySelector('#fac-sustituir')).toBeNull();
    expect(texto(pagada)).toContain('tesoreria.facturas.fichero_pagada');
  });

  it('con solo VER no se ofrece pagar ni anular', async () => {
    permisos = ['TESORERIA:VER'];
    const f = await abrirFactura(detalle());
    expect(boton(f, 'tesoreria.facturas.pagar')).toBeUndefined();
    expect(boton(f, 'tesoreria.facturas.anular')).toBeUndefined();
    expect(boton(f, 'tesoreria.facturas.descargar')).toBeDefined();
  });

  it('da de alta un proveedor y muestra si el NIF ya existe', async () => {
    const f = TestBed.createComponent(ProveedoresPagina);
    f.detectChanges();
    backend.expectOne(`${API}/categorias-movimiento`).flush(CATEGORIAS);
    await esperar(f);
    backend
      .expectOne((r) => r.url === `${API}/proveedores`)
      .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.proveedores.vacio');
    boton(f, 'tesoreria.proveedores.nuevo')!.click();
    await esperar(f);
    escribir(f, 'input[formcontrolname="nombre"]', 'Cerería San José');
    escribir(f, 'input[formcontrolname="nif"]', 'B12345674');
    escribir(f, '#prov-categoria', 'seg');
    await esperar(f);
    boton(f, 'tesoreria.libro.guardar')!.click();
    const post = backend.expectOne(`${API}/proveedores`);
    expect(post.request.body).toEqual({
      nombre: 'Cerería San José',
      nif: 'B12345674',
      correo: null,
      telefono: null,
      iban: null,
      quitarIban: false,
      categoriaId: 'seg',
      nota: null,
    });
    post.flush({ error: 'nif_repetido', status: 409 }, { status: 409, statusText: 'Conflict' });
    await esperar(f);
    expect(texto(f)).toContain('errores.nif_repetido');
  });

  it('la tarjeta de vencimientos no se muestra si no hay nada que pagar', async () => {
    const f = TestBed.createComponent(AvisoFacturas);
    f.detectChanges();
    backend.expectOne(`${API}/facturas/resumen-vencimientos`).flush(SIN_VENCIMIENTOS);
    await esperar(f);
    expect(texto(f).trim()).toBe('');
  });
});
