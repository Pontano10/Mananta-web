import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, ParamMap, convertToParamMap, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { Observable, of } from 'rxjs';
import { vi } from 'vitest';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { ExtraordinariaPagina } from './extraordinaria';
import { ExtraordinariasPagina } from './extraordinarias';
import {
  CuotasVista,
  ResumenCuotaExtra,
  VistaCuotaExtra,
  fechaCorta,
  repartoEnPlazos,
} from './tesoreria.service';

const API = '/api/tesoreria';

function resumen(cambios: Partial<ResumenCuotaExtra> = {}): ResumenCuotaExtra {
  return {
    id: 'x-1',
    concepto: 'Túnicas nuevas',
    importe: 25,
    fechaCargo: '2030-06-15',
    plazos: 1,
    alcance: 'TODOS',
    estado: 'BORRADOR',
    hermanos: 0,
    recibos: 0,
    total: 0,
    frecuencia: 'MENSUAL',
    ingreso: false,
    hermano: null,
    ...cambios,
  };
}

function vista(cambios: Partial<ResumenCuotaExtra> = {}): VistaCuotaExtra {
  return {
    cuota: resumen(cambios),
    descripcion: null,
    categorias: [],
    hermanos: [],
    version: 3,
    asistencia: null,
  };
}

const CUOTAS: Partial<CuotasVista> = {
  ingreso: {
    activa: false,
    concepto: 'Cuota de ingreso',
    importe: null,
    frecuencia: 'MENSUAL',
    plazos: 1,
    duracionMaxima: 12,
  },
  importes: [
    { categoriaId: 'c-1', nombre: 'Adulto', activa: true, importeAnual: 120 },
    { categoriaId: 'c-2', nombre: 'Menor', activa: true, importeAnual: 60 },
  ],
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

describe('Funciones de cuotas extraordinarias (S28)', () => {
  it('reparte un importe en plazos con los céntimos en el último', () => {
    expect(repartoEnPlazos(100, 3)).toEqual({ normal: 33.33, ultimo: 33.34 });
    expect(repartoEnPlazos(25, 1)).toEqual({ normal: 25, ultimo: 25 });
  });

  it('muestra las fechas como día/mes/año', () => {
    expect(fechaCorta('2030-06-15')).toBe('15/06/2030');
  });
});

describe('Pantallas de cuotas extraordinarias (S28)', () => {
  let backend: HttpTestingController;
  let permisos: string[];
  let ruta: {
    snapshot: {
      paramMap: ReturnType<typeof convertToParamMap>;
      queryParamMap: ReturnType<typeof convertToParamMap>;
    };
    queryParamMap: Observable<ParamMap>;
  };

  beforeEach(() => {
    permisos = ['TESORERIA:EDITAR'];
    ruta = {
      snapshot: {
        paramMap: convertToParamMap({ id: 'nueva' }),
        queryParamMap: convertToParamMap({}),
      },
      queryParamMap: of(convertToParamMap({})),
    };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([{ path: '**', children: [] }]),
        provideTranslateService({ lang: 'es' }),
        {
          provide: ActivatedRoute,
          useFactory: () => ruta,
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

  async function abrirLista(): Promise<ComponentFixture<ExtraordinariasPagina>> {
    const f = TestBed.createComponent(ExtraordinariasPagina);
    f.detectChanges();
    await new Promise((r) => setTimeout(r));
    backend
      .expectOne((r) => r.url === `${API}/extraordinarias`)
      .flush({
        elementos: [
          resumen(),
          resumen({ id: 'x-2', concepto: 'Cena', estado: 'EMITIDA', recibos: 4 }),
        ],
        pagina: 0,
        tamano: 25,
        total: 2,
      });
    await esperar(f);
    return f;
  }

  async function abrirEditor(
    id: string,
    datos: VistaCuotaExtra | null,
  ): Promise<ComponentFixture<ExtraordinariaPagina>> {
    ruta.snapshot.paramMap = convertToParamMap({ id });
    const f = TestBed.createComponent(ExtraordinariaPagina);
    f.detectChanges();
    await new Promise((r) => setTimeout(r));
    backend.expectOne(`${API}/cuotas`).flush(CUOTAS);
    await new Promise((r) => setTimeout(r));
    if (datos) backend.expectOne(`${API}/extraordinarias/${id}`).flush(datos);
    await esperar(f);
    return f;
  }

  it('la lista muestra las cuotas con su estado y ofrece crear una nueva', async () => {
    const f = await abrirLista();
    expect(texto(f)).toContain('Túnicas nuevas');
    expect(texto(f)).toContain('Cena');
    expect(texto(f)).toContain('tesoreria.extra.nueva');
  });

  it('quien solo puede ver no tiene el botón de crear', async () => {
    permisos = ['TESORERIA:VER'];
    const f = await abrirLista();
    expect(texto(f)).not.toContain('tesoreria.extra.nueva');
  });

  it('un importe mal escrito avisa y no envía nada', async () => {
    const f = await abrirEditor('nueva', null);
    const el = f.nativeElement as HTMLElement;
    const concepto = el.querySelector<HTMLInputElement>('input[formControlName="concepto"]')!;
    concepto.value = 'Obras';
    concepto.dispatchEvent(new Event('input'));
    const importe = el.querySelector<HTMLInputElement>('input[formControlName="importe"]')!;
    importe.value = '0';
    importe.dispatchEvent(new Event('input'));
    boton(f, 'tesoreria.extra.guardar')!.click();
    await esperar(f);
    backend.expectNone(`${API}/extraordinarias`);
    expect(texto(f)).toContain('tesoreria.extra.error.importe');
  });

  it('crea un borrador con los datos escritos', async () => {
    const f = await abrirEditor('nueva', null);
    const el = f.nativeElement as HTMLElement;
    const escribir = (nombre: string, valor: string): void => {
      const campo = el.querySelector<HTMLInputElement>(`[formControlName="${nombre}"]`)!;
      campo.value = valor;
      campo.dispatchEvent(new Event('input'));
    };
    escribir('concepto', ' Obras ');
    escribir('importe', '100,50');
    escribir('fechaCargo', '2030-06-15');
    boton(f, 'tesoreria.extra.guardar')!.click();
    await new Promise((r) => setTimeout(r));
    const post = backend.expectOne(`${API}/extraordinarias`);
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toMatchObject({
      concepto: 'Obras',
      importe: 100.5,
      fechaCargo: '2030-06-15',
      plazos: 1,
      frecuencia: 'MENSUAL',
      alcance: 'TODOS',
      categorias: [],
      hermanos: [],
      version: null,
    });
    post.flush(vista({ concepto: 'Obras', importe: 100.5 }));
    await esperar(f);
  });

  it('un borrador se emite tras ver la vista previa', async () => {
    const f = await abrirEditor('x-1', vista());
    expect(boton(f, 'tesoreria.extra.emitir')!.disabled).toBe(true);
    boton(f, 'tesoreria.extra.ver_previa')!.click();
    backend
      .expectOne(`${API}/extraordinarias/x-1/vista-previa`)
      .flush({ hermanos: 3, recibos: 3, total: 75, yaExistian: 0 });
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.extra.previa');
    const emitir = boton(f, 'tesoreria.extra.emitir')!;
    expect(emitir.disabled).toBe(false);
    emitir.click();
    const post = backend.expectOne(`${API}/extraordinarias/x-1/emision`);
    expect(post.request.method).toBe('POST');
    post.flush({ hermanos: 3, recibos: 3, total: 75, yaExistian: 0 });
    await new Promise((r) => setTimeout(r));
    backend
      .expectOne(`${API}/extraordinarias/x-1`)
      .flush(vista({ estado: 'EMITIDA', recibos: 3, total: 75, hermanos: 3 }));
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.extra.retirar');
  });

  it('una cuota emitida no se puede editar y permite añadir y quitar hermanos', async () => {
    const emitida = {
      ...vista({ id: 'x-2', estado: 'EMITIDA', recibos: 1, hermanos: 1 }),
      hermanos: [{ id: 'h-1', numero: 7, nombre: 'Ana Pérez' }],
    };
    const f = await abrirEditor('x-2', emitida);
    const concepto = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[formControlName="concepto"]',
    )!;
    expect(concepto.disabled).toBe(true);
    expect(texto(f)).toContain('Ana Pérez');

    // Añadir: busca y pulsa «Añadir».
    const busqueda = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[type="search"]',
    )!;
    busqueda.value = 'Lu';
    busqueda.dispatchEvent(new Event('input'));
    backend
      .expectOne((r) => r.url === `${API}/extraordinarias/buscar-hermanos`)
      .flush([{ id: 'h-2', numero: 9, nombre: 'Luis Gómez' }]);
    await esperar(f);
    boton(f, 'tesoreria.extra.anadir')!.click();
    const anadir = backend.expectOne(`${API}/extraordinarias/x-2/hermanos`);
    expect(anadir.request.body).toEqual({ hermanos: ['h-2'] });
    anadir.flush({ hermanos: 1, recibos: 1, total: 25, yaExistian: 0 });
    await new Promise((r) => setTimeout(r));
    backend.expectOne(`${API}/extraordinarias/x-2`).flush(emitida);
    await esperar(f);

    // Quitar pide confirmación.
    vi.spyOn(window, 'confirm').mockReturnValue(false);
    boton(f, 'tesoreria.extra.quitar')!.click();
    await esperar(f);
    backend.expectNone(`${API}/extraordinarias/x-2/hermanos/h-1`);
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    boton(f, 'tesoreria.extra.quitar')!.click();
    const quitar = backend.expectOne(`${API}/extraordinarias/x-2/hermanos/h-1`);
    expect(quitar.request.method).toBe('DELETE');
    quitar.flush(null);
    await new Promise((r) => setTimeout(r));
    backend.expectOne(`${API}/extraordinarias/x-2`).flush(emitida);
    await esperar(f);
  });

  it('desde una convocatoria, propone el concepto y envía la convocatoria y las categorías (S49)', async () => {
    ruta.snapshot.queryParamMap = convertToParamMap({ convocatoria: 'cv-1' });
    ruta.snapshot.paramMap = convertToParamMap({ id: 'nueva' });
    const f = TestBed.createComponent(ExtraordinariaPagina);
    f.detectChanges();
    await new Promise((r) => setTimeout(r));
    backend.expectOne(`${API}/cuotas`).flush(CUOTAS);
    await new Promise((r) => setTimeout(r));
    backend
      .expectOne((r) => r.url === `${API}/extraordinarias/convocatorias`)
      .flush({
        elementos: [
          { id: 'cv-1', titulo: 'Comida', fecha: '2030-03-10', presentes: 12, cuotas: 1 },
        ],
        pagina: 0,
        tamano: 50,
        total: 1,
      });
    await esperar(f);
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector<HTMLSelectElement>('#convocatoria-cobro')!.value).toBe('cv-1');
    expect(texto(f)).toContain('tesoreria.extra.asistencia.ya_cobrada');
    expect(el.querySelector<HTMLInputElement>('input[formControlName="concepto"]')!.value).toBe(
      'tesoreria.extra.asistencia.concepto',
    );
    const menor = Array.from(el.querySelectorAll<HTMLLabelElement>('label.casilla'))
      .find((l) => l.textContent?.includes('Menor'))!
      .querySelector('input')!;
    menor.click();
    const importe = el.querySelector<HTMLInputElement>('input[formControlName="importe"]')!;
    importe.value = '20';
    importe.dispatchEvent(new Event('input'));
    boton(f, 'tesoreria.extra.guardar')!.click();
    await new Promise((r) => setTimeout(r));
    const post = backend.expectOne(`${API}/extraordinarias`);
    expect(post.request.body).toMatchObject({
      alcance: 'ASISTENTES',
      convocatoriaId: 'cv-1',
      categorias: ['c-2'],
      hermanos: [],
      importe: 20,
    });
    post.flush(vista({ alcance: 'ASISTENTES' }));
    await esperar(f);
  });

  it('sin convocatoria elegida no envía nada (S49)', async () => {
    const f = await abrirEditor('nueva', null);
    const el = f.nativeElement as HTMLElement;
    const radio = el.querySelector<HTMLInputElement>('input[type="radio"][value="ASISTENTES"]')!;
    radio.click();
    backend
      .expectOne((r) => r.url === `${API}/extraordinarias/convocatorias`)
      .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.extra.asistencia.sin_convocatorias');
    const escribir = (nombre: string, valor: string): void => {
      const campo = el.querySelector<HTMLInputElement>(`[formControlName="${nombre}"]`)!;
      campo.value = valor;
      campo.dispatchEvent(new Event('input'));
    };
    escribir('concepto', 'Comida');
    escribir('importe', '20');
    boton(f, 'tesoreria.extra.guardar')!.click();
    await esperar(f);
    backend.expectNone(`${API}/extraordinarias`);
    expect(texto(f)).toContain('tesoreria.extra.error.sin_convocatoria');
  });

  it('una cuota por asistencia emitida avisa de los presentes sin recibo y los añade (S49)', async () => {
    const emitida: VistaCuotaExtra = {
      ...vista({ id: 'x-3', alcance: 'ASISTENTES', estado: 'EMITIDA', recibos: 2, hermanos: 2 }),
      asistencia: {
        convocatoriaId: 'cv-1',
        titulo: 'Comida',
        fecha: '2030-03-10',
        celebrada: true,
        presentes: 3,
        sinFicha: 1,
        deBaja: 0,
        otraCategoria: 0,
        faltantes: [{ id: 'h-3', numero: 11, nombre: 'Rosa Díaz' }],
        cobrados: [],
        enRemesa: [],
      },
    };
    const f = await abrirEditor('x-3', emitida);
    expect(texto(f)).toContain('tesoreria.extra.asistencia.fuera');
    expect(texto(f)).toContain('11 Rosa Díaz');
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    boton(f, 'tesoreria.extra.asistencia.anadir_faltantes')!.click();
    const post = backend.expectOne(`${API}/extraordinarias/x-3/asistentes`);
    expect(post.request.method).toBe('POST');
    post.flush({ hermanos: 1, recibos: 1, total: 20, yaExistian: 0 });
    await new Promise((r) => setTimeout(r));
    backend
      .expectOne(`${API}/extraordinarias/x-3`)
      .flush({ ...emitida, asistencia: { ...emitida.asistencia!, faltantes: [] } });
    await esperar(f);
    expect(boton(f, 'tesoreria.extra.asistencia.anadir_faltantes')).toBeUndefined();
    expect(texto(f)).toContain('tesoreria.extra.hermano_anadido');
  });

  it('apunta de una vez quién pagó en mano (S49)', async () => {
    const emitida: VistaCuotaExtra = {
      ...vista({ id: 'x-4', alcance: 'ASISTENTES', estado: 'EMITIDA', recibos: 3, hermanos: 3 }),
      hermanos: [
        { id: 'h-1', numero: 1, nombre: 'Ana' },
        { id: 'h-2', numero: 2, nombre: 'Luis' },
        { id: 'h-3', numero: 3, nombre: 'Rosa' },
      ],
      asistencia: {
        convocatoriaId: 'cv-1',
        titulo: 'Comida',
        fecha: '2030-03-10',
        celebrada: true,
        presentes: 3,
        sinFicha: 0,
        deBaja: 0,
        otraCategoria: 0,
        faltantes: [],
        cobrados: ['h-3'],
        enRemesa: [],
      },
    };
    const f = await abrirEditor('x-4', emitida);
    const el = f.nativeElement as HTMLElement;
    const casilla = (nombre: string): HTMLInputElement =>
      Array.from(el.querySelectorAll<HTMLLabelElement>('#titulo-en-mano ~ fieldset label.casilla'))
        .find((l) => l.textContent?.includes(nombre))!
        .querySelector('input')!;
    expect(casilla('Rosa').disabled).toBe(true);
    expect(boton(f, 'tesoreria.extra.en_mano.apuntar')!.disabled).toBe(true);
    casilla('Ana').click();
    casilla('Luis').click();
    await esperar(f);
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    boton(f, 'tesoreria.extra.en_mano.apuntar')!.click();
    const post = backend.expectOne(`${API}/extraordinarias/x-4/cobros`);
    expect(post.request.body).toMatchObject({ hermanos: ['h-1', 'h-2'], medio: 'EFECTIVO' });
    post.flush({ recibos: 2, importe: 40 });
    await new Promise((r) => setTimeout(r));
    backend.expectOne(`${API}/extraordinarias/x-4`).flush(emitida);
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.extra.en_mano.hecho');
  });

  it('un error del servidor se muestra con su mensaje', async () => {
    const f = await abrirEditor('x-1', vista());
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    boton(f, 'tesoreria.extra.ver_previa')!.click();
    backend
      .expectOne(`${API}/extraordinarias/x-1/vista-previa`)
      .flush(
        { error: 'seleccion_vacia', detail: 'x', status: 422, title: 'x' },
        { status: 422, statusText: 'Unprocessable' },
      );
    await esperar(f);
    expect(texto(f)).toContain('errores.seleccion_vacia');
  });
});
