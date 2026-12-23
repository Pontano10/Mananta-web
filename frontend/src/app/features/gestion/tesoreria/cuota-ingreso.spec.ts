import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { of } from 'rxjs';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { ConfigIngreso } from './config-ingreso';
import { ExtraordinariasPagina } from './extraordinarias';
import { IngresoHermanoSeccion } from './ingreso-hermano';
import {
  CuotaIngreso,
  IngresoHermano,
  ResumenCuotaExtra,
  plazosPosibles,
  sumarMeses,
} from './tesoreria.service';

const API = '/api/tesoreria';
const HERMANO = `${API}/cuota-ingreso/hermanos/h-1`;

const CONFIG: CuotaIngreso = {
  activa: true,
  concepto: 'Derecho de propiedad',
  importe: 300,
  frecuencia: 'MENSUAL',
  plazos: 24,
  duracionMaxima: 36,
};

const COBRADA: ResumenCuotaExtra = {
  id: 'x-9',
  concepto: 'Derecho de propiedad',
  importe: 300,
  fechaCargo: '2030-01-10',
  plazos: 24,
  alcance: 'HERMANOS',
  estado: 'EMITIDA',
  hermanos: 1,
  recibos: 24,
  total: 300,
  frecuencia: 'MENSUAL',
  ingreso: true,
  hermano: 'Ana Pérez',
};

function ingreso(cambios: Partial<IngresoHermano> = {}): IngresoHermano {
  return {
    fechaPropuesta: '2030-01-10',
    conMandato: false,
    deBaja: false,
    cobradas: [],
    configuracion: CONFIG,
    ...cambios,
  };
}

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

const nativo = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (f: ComponentFixture<unknown>) => nativo(f).textContent ?? '';
const boton = (f: ComponentFixture<unknown>, clave: string) =>
  Array.from(nativo(f).querySelectorAll('button')).find((b) => b.textContent?.includes(clave));

function elegir(f: ComponentFixture<unknown>, selector: string, valor: string): void {
  const s = nativo(f).querySelector<HTMLSelectElement>(selector)!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
  f.detectChanges();
}

function escribir(f: ComponentFixture<unknown>, selector: string, valor: string): void {
  const s = nativo(f).querySelector<HTMLInputElement>(selector)!;
  s.value = valor;
  s.dispatchEvent(new Event('input'));
  f.detectChanges();
}

describe('Plazos de un pago (S50)', () => {
  it('ofrece solo los plazos que caben en la duración máxima', () => {
    expect(plazosPosibles('MENSUAL', 12)).toHaveLength(12);
    expect(plazosPosibles('TRIMESTRAL', 18)).toEqual([1, 2, 3, 4, 5, 6]);
    expect(plazosPosibles('ANUAL', 12)).toEqual([1]);
    expect(plazosPosibles('ANUAL', 60)).toEqual([1, 2, 3, 4, 5]);
  });

  it('suma meses sin saltarse el fin de mes', () => {
    expect(sumarMeses('2030-01-31', 1)).toBe('2030-02-28');
    expect(sumarMeses('2030-12-15', 1)).toBe('2031-01-15');
    expect(sumarMeses('2030-03-10', -12)).toBe('2029-03-10');
    expect(sumarMeses('2030-01-10', 59)).toBe('2034-12-10');
  });
});

describe('Cuota de ingreso (S50)', () => {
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
          useValue: { queryParamMap: of(convertToParamMap({ ingreso: '1' })) },
        },
        {
          provide: SesionService,
          useValue: {
            yo: signal(null),
            tienePermiso: (p: string) =>
              permisos.includes(p) || permisos.includes(p.replace(':VER', ':EDITAR')),
          },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  async function abrirHermano(
    datos: IngresoHermano,
  ): Promise<ComponentFixture<IngresoHermanoSeccion>> {
    const f = TestBed.createComponent(IngresoHermanoSeccion);
    f.componentRef.setInput('hermanoId', 'h-1');
    f.detectChanges();
    backend.expectOne(HERMANO).flush(datos);
    await esperar(f);
    return f;
  }

  it('cobra con lo configurado y deja cambiarlo en cada caso', async () => {
    const f = await abrirHermano(ingreso());
    boton(f, 'tesoreria.ingreso.cobrar')!.click();
    await esperar(f);
    // Sin mandato se propone ventanilla; anual con 36 meses como mucho deja 3 plazos.
    elegir(f, 'select[id$="-frecuencia"]', 'ANUAL');
    expect(nativo(f).querySelector<HTMLSelectElement>('select[id$="-plazos"]')!.value).toBe('3');
    escribir(f, 'input[id$="-importe"]', '450,50');
    escribir(f, 'input[type="date"]', '2030-03-01');
    expect(texto(f)).toContain('tesoreria.ingreso.resumen');
    boton(f, 'tesoreria.ingreso.crear_recibos')!.click();
    const post = backend.expectOne(HERMANO);
    expect(post.request.body).toEqual({
      concepto: 'Derecho de propiedad',
      importe: 450.5,
      frecuencia: 'ANUAL',
      plazos: 3,
      primerCobro: '2030-03-01',
      formaPago: 'VENTANILLA',
      previas: 0,
    });
    post.flush({ hermanos: 1, recibos: 3, total: 450.5, yaExistian: 0 });
    await new Promise((r) => setTimeout(r));
    backend.expectOne(HERMANO).flush(ingreso({ cobradas: [COBRADA] }));
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.ingreso.cobrada');
    expect(texto(f)).toContain('tesoreria.ingreso.cobrar_otra');
  });

  it('con una ya cobrada avisa antes de repetirla y lo dice al servidor', async () => {
    const f = await abrirHermano(ingreso({ cobradas: [COBRADA], conMandato: true }));
    boton(f, 'tesoreria.ingreso.cobrar_otra')!.click();
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.ingreso.aviso_repetida');
    boton(f, 'tesoreria.ingreso.crear_recibos')!.click();
    const post = backend.expectOne(HERMANO);
    expect(post.request.body).toMatchObject({ previas: 1, formaPago: 'DOMICILIACION' });
    post.flush(
      { error: 'ingreso_ya_cobrado', title: 'x', detail: 'x', status: 409 },
      { status: 409, statusText: 'Conflict' },
    );
    await new Promise((r) => setTimeout(r));
    backend.expectOne(HERMANO).flush(ingreso({ cobradas: [COBRADA, { ...COBRADA, id: 'x-10' }] }));
    await esperar(f);
    expect(texto(f)).toContain('errores.ingreso_ya_cobrado');
  });

  it('un importe mal escrito no se envía', async () => {
    const f = await abrirHermano(ingreso());
    boton(f, 'tesoreria.ingreso.cobrar')!.click();
    await esperar(f);
    escribir(f, 'input[id$="-importe"]', '0');
    boton(f, 'tesoreria.ingreso.crear_recibos')!.click();
    await esperar(f);
    backend.expectNone(HERMANO);
    expect(texto(f)).toContain('tesoreria.extra.error.importe');
  });

  it('no se ofrece de baja, sin permiso de editar ni apagada', async () => {
    const baja = await abrirHermano(ingreso({ deBaja: true }));
    expect(boton(baja, 'tesoreria.ingreso.cobrar')).toBeUndefined();
    baja.destroy();
    const apagada = await abrirHermano(ingreso({ configuracion: { ...CONFIG, activa: false } }));
    expect(texto(apagada).trim()).toBe('');
    apagada.destroy();
    permisos = ['TESORERIA:VER'];
    const lector = await abrirHermano(ingreso());
    expect(texto(lector)).toContain('tesoreria.ingreso.sin_cobrar');
    expect(boton(lector, 'tesoreria.ingreso.cobrar')).toBeUndefined();
  });

  it('la configuración exige importe si está activa y recorta los plazos al bajar la duración', async () => {
    const f = TestBed.createComponent(ConfigIngreso);
    f.componentRef.setInput('ingreso', CONFIG);
    f.componentRef.setInput('puedeEditar', true);
    f.detectChanges();
    escribir(f, '#ingreso-importe', '');
    boton(f, 'tesoreria.ingreso.config_guardar')!.click();
    await esperar(f);
    backend.expectNone(`${API}/cuotas/ingreso`);
    expect(texto(f)).toContain('tesoreria.extra.error.importe');

    escribir(f, '#ingreso-importe', '120');
    elegir(f, '#ingreso-duracion', '12');
    boton(f, 'tesoreria.ingreso.config_guardar')!.click();
    const put = backend.expectOne(`${API}/cuotas/ingreso`);
    expect(put.request.body).toEqual({ ...CONFIG, importe: 120, plazos: 12, duracionMaxima: 12 });
    put.flush({ ingreso: put.request.body });
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.ingreso.config_guardada');
  });

  it('la lista de ingreso enseña las altas sin cobrar y deja prepararlas', async () => {
    const f = TestBed.createComponent(ExtraordinariasPagina);
    f.detectChanges();
    backend
      .expectOne(`${API}/cuota-ingreso/altas-sin-cuota`)
      .flush([{ id: 'h-1', numero: 7, nombre: 'Luis Gil', fechaAlta: '2030-01-10' }]);
    const lista = backend.expectOne((r) => r.url === `${API}/extraordinarias`);
    expect(lista.request.params.get('ingreso')).toBe('true');
    lista.flush({ elementos: [COBRADA], pagina: 0, tamano: 25, total: 1 });
    await esperar(f);
    expect(texto(f)).toContain('Luis Gil');
    expect(texto(f)).toContain('Ana Pérez');
    boton(f, 'tesoreria.ingreso.preparar')!.click();
    f.detectChanges();
    backend.expectOne(HERMANO).flush(ingreso());
    await esperar(f);
    expect(boton(f, 'tesoreria.ingreso.cobrar')).toBeDefined();
  });
});
