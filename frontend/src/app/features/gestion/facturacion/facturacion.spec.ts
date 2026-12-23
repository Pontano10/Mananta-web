import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { FacturaPagina } from './factura';
import { EstadoFacturacion, FacturaDetalle, totalConIva } from './facturacion.service';
import { FacturasEmitidasPagina } from './facturas';
import { rutaControl } from './lineas';

const API = '/api/facturacion';

function factura(cambios: Partial<FacturaDetalle> = {}): FacturaDetalle {
  return {
    id: 'f1',
    numero: 'F-2026-0001',
    tipo: 'F1',
    fecha: '2026-07-01',
    fechaOperacion: null,
    destinatario: { nombre: 'Ana Pérez', nif: '12345678Z', domicilio: 'Calle Mayor 2' },
    lineas: [{ descripcion: 'Alquiler', base: 100, tratamiento: 'IVA_21' }],
    desglose: [{ tratamiento: 'IVA_21', base: 100, cuota: 21 }],
    base: 100,
    cuota: 21,
    total: 121,
    rectifica: null,
    motivoRectificacion: null,
    rectificativas: [],
    estado: 'VIGENTE',
    motivoAnulacion: null,
    anulada: null,
    envio: 'ACEPTADO',
    registros: [
      {
        anulacion: false,
        momento: '2026-07-01T10:00:00Z',
        estado: 'ACEPTADO',
        codigoError: null,
        error: null,
        csv: 'A-1',
      },
    ],
    sePuedeRectificar: true,
    sePuedeAnular: true,
    sePuedeReenviar: false,
    ...cambios,
  };
}

function envio(cambios: Partial<EstadoFacturacion> = {}): EstadoFacturacion {
  return {
    pruebas: false,
    datosCompletos: true,
    pendientes: 0,
    rechazados: 0,
    ultimoEnvio: null,
    incidencia: null,
    ...cambios,
  };
}

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

function raiz(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(f: ComponentFixture<unknown>): string {
  return raiz(f).textContent ?? '';
}

async function pulsar(f: ComponentFixture<unknown>, clave: string): Promise<void> {
  const boton = Array.from(raiz(f).querySelectorAll('button')).find((b) =>
    b.textContent?.includes(clave),
  );
  expect(boton, clave).toBeDefined();
  boton!.click();
  await esperar(f);
}

function escribir(f: ComponentFixture<unknown>, selector: string, valor: string): void {
  const el = raiz(f).querySelector<HTMLInputElement>(selector)!;
  el.value = valor;
  el.dispatchEvent(new Event('input'));
}

describe('Facturación (S43)', () => {
  let backend: HttpTestingController;
  let editar: boolean;

  beforeEach(() => {
    editar = true;
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideTranslateService(),
        {
          provide: SesionService,
          useValue: { yo: signal(null), tienePermiso: () => editar },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  async function lista(estado: EstadoFacturacion): Promise<ComponentFixture<unknown>> {
    const f = TestBed.createComponent(FacturasEmitidasPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === `${API}/facturas`)
      .flush({ elementos: [], pagina: 0, tamano: 50, total: 0, importeVigente: 0 });
    backend.expectOne(`${API}/estado`).flush(estado);
    await esperar(f);
    return f;
  }

  async function detalle(datos: FacturaDetalle): Promise<ComponentFixture<unknown>> {
    const f = TestBed.createComponent(FacturaPagina);
    f.componentRef.setInput('id', datos.id);
    f.detectChanges();
    backend.expectOne(`${API}/facturas/${datos.id}`).flush(datos);
    await esperar(f);
    return f;
  }

  it('calcula el IVA sobre la suma de cada tipo, como el servidor', () => {
    const linea = { base: 0.08, tratamiento: 'IVA_21' as const };
    expect(totalConIva([linea, linea, linea])).toBe(0.29);
    expect(totalConIva([{ base: 50, tratamiento: 'EXENTA_ART_20' }])).toBe(50);
    expect(rutaControl('lineas[2].base')).toBe('lineas.2.base');
  });

  it('avisa del modo de pruebas, de la incidencia y de las rechazadas', async () => {
    const f = await lista(
      envio({ pruebas: true, pendientes: 2, incidencia: 'Sin conexión.', rechazados: 1 }),
    );
    expect(texto(f)).toContain('facturacion.aviso.pruebas');
    expect(texto(f)).toContain('facturacion.aviso.incidencia');
    expect(texto(f)).toContain('facturacion.aviso.rechazados_uno');
  });

  it('sin datos fiscales no deja empezar una factura', async () => {
    const f = await lista(envio({ datosCompletos: false }));
    expect(texto(f)).toContain('facturacion.aviso.datos');
    expect(raiz(f).querySelector<HTMLButtonElement>('#fac-nueva')!.disabled).toBe(true);
  });

  it('con solo VER no ofrece emitir', async () => {
    editar = false;
    const f = await lista(envio());
    expect(raiz(f).querySelector('#fac-nueva')).toBeNull();
  });

  it('revisa antes de emitir y repite la misma clave si falla la conexión', async () => {
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const f = await lista(envio());
    await pulsar(f, 'facturacion.nueva');
    await pulsar(f, 'facturacion.revisar');
    expect(texto(f)).toContain('tesoreria.comun.revisa');
    escribir(f, '[formControlName=nombre]', 'Ana Pérez');
    escribir(f, '[formControlName=nif]', '12345678Z');
    escribir(f, '[formControlName=domicilio]', 'Calle Mayor 2');
    escribir(f, '[formControlName=descripcion]', ' Alquiler ');
    escribir(f, '[formControlName=base]', '100,50');
    await pulsar(f, 'facturacion.revisar');
    expect(texto(f)).toContain('facturacion.revision.aviso');
    expect(texto(f)).toContain('121,61');

    await pulsar(f, 'facturacion.revision.emitir');
    const primera = backend.expectOne(`${API}/facturas`);
    expect(primera.request.body).toEqual({
      clave: expect.any(String),
      destinatario: { nombre: 'Ana Pérez', nif: '12345678Z', domicilio: 'Calle Mayor 2' },
      fechaOperacion: null,
      lineas: [{ descripcion: 'Alquiler', base: '100.50', tratamiento: 'IVA_21' }],
    });
    primera.error(new ProgressEvent('error'));
    await esperar(f);
    expect(texto(f)).toContain('errores.sin_conexion');
    await pulsar(f, 'facturacion.revisar');
    await pulsar(f, 'facturacion.revision.emitir');
    const segunda = backend.expectOne(`${API}/facturas`);
    expect(segunda.request.body.clave).toBe(primera.request.body.clave);
    segunda.flush(factura());
    await esperar(f);
    expect(navegar).toHaveBeenCalledWith(['/gestion/facturacion', 'f1']);
  });

  it('sin destinatario no pasa de 400 € y no exige sus datos', async () => {
    const f = await lista(envio());
    await pulsar(f, 'facturacion.nueva');
    raiz(f).querySelector<HTMLInputElement>('[formControlName=conDestinatario]')!.click();
    await esperar(f);
    escribir(f, '[formControlName=descripcion]', 'Barra');
    escribir(f, '[formControlName=base]', '330,59');
    await pulsar(f, 'facturacion.revisar');
    expect(texto(f)).toContain('facturacion.falta_destinatario');
    escribir(f, '[formControlName=base]', '330,58');
    await pulsar(f, 'facturacion.revisar');
    expect(texto(f)).toContain('facturacion.revision.titulo');
  });

  it('rectifica en negativo cuando se cobra menos', async () => {
    const f = await detalle(factura());
    await pulsar(f, 'facturacion.rectificar.boton');
    escribir(f, '[formControlName=motivo]', 'Descuento');
    escribir(f, '[formControlName=descripcion]', 'Descuento');
    escribir(f, '[formControlName=base]', '20');
    await pulsar(f, 'facturacion.rectificar.si');
    const p = backend.expectOne(`${API}/facturas/f1/rectificar`);
    expect(p.request.body.lineas).toEqual([
      { descripcion: 'Descuento', base: '-20.00', tratamiento: 'IVA_21' },
    ]);
    p.flush(factura({ id: 'r1' }));
    await esperar(f);
    backend
      .expectOne(`${API}/facturas/f1`)
      .flush(factura({ rectificativas: [{ id: 'r1', numero: 'R-2026-0001' }] }));
    await esperar(f);
    expect(texto(f)).toContain('facturacion.rectificar.hecho');
    expect(texto(f)).toContain('R-2026-0001');
  });

  it('coloca junto a su concepto el error de importe del servidor', async () => {
    const f = await detalle(factura());
    await pulsar(f, 'facturacion.rectificar.boton');
    escribir(f, '[formControlName=motivo]', 'Descuento');
    escribir(f, '[formControlName=descripcion]', 'Descuento');
    escribir(f, '[formControlName=base]', '200');
    await pulsar(f, 'facturacion.rectificar.si');
    backend.expectOne(`${API}/facturas/f1/rectificar`).flush(
      {
        error: 'validacion',
        status: 422,
        campos: [{ campo: 'lineas[0].base', mensaje: 'Descuentas más de lo que se facturó.' }],
      },
      { status: 422, statusText: 'Unprocessable' },
    );
    await esperar(f);
    expect(raiz(f).querySelector('mat-error')).not.toBeNull();
  });

  it('exige motivo para anular y solo ofrece lo que se puede hacer', async () => {
    const f = await detalle(factura({ sePuedeRectificar: false }));
    expect(raiz(f).querySelector('#fac-rectificar')).toBeNull();
    expect(raiz(f).querySelector('#fac-reenviar')).toBeNull();
    await pulsar(f, 'facturacion.anular.boton');
    await pulsar(f, 'facturacion.anular.si');
    expect(texto(f)).toContain('facturacion.anular.falta_motivo');
    escribir(f, '[formControlName=motivo]', 'Error');
    await pulsar(f, 'facturacion.anular.si');
    backend
      .expectOne(`${API}/facturas/f1/anular`)
      .flush(factura({ estado: 'ANULADA', motivoAnulacion: 'Error', sePuedeAnular: false }));
    await esperar(f);
    expect(texto(f)).toContain('facturacion.anulada_por');
  });
});
