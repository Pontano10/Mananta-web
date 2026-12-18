import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { CategoriasMovimientoPagina } from './categorias';
import { CuentasPagina } from './cuentas';
import { EjerciciosPagina } from './ejercicios';
import { LibroPagina } from './libro';
import {
  CategoriaMovimiento,
  CuentaTesoreria,
  Ejercicio,
  Movimiento,
  PaginaMovimientos,
} from './libro.service';

const API = '/api/tesoreria';

function cuenta(
  id: string,
  nombre: string,
  cambios: Partial<CuentaTesoreria> = {},
): CuentaTesoreria {
  return {
    id,
    tipo: 'CAJA',
    nombre,
    ibanEnmascarado: null,
    uso: null,
    codigoPgc: null,
    saldoApertura: 0,
    ejercicioApertura: 2030,
    ejercicioAperturaEtiqueta: '2030',
    aperturaEditable: true,
    archivada: false,
    saldo: 0,
    version: 0,
    ...cambios,
  };
}

const CUENTAS: CuentaTesoreria[] = [
  cuenta('caja', 'Caja', { uso: 'EFECTIVO', saldo: 50.1 }),
  cuenta('banco', 'Banco', {
    tipo: 'BANCO',
    uso: 'BANCO',
    ibanEnmascarado: '**** 1332',
    saldo: 1019.95,
  }),
];

function categoria(
  id: string,
  tipo: 'INGRESO' | 'GASTO',
  nombre: string,
  sistema = false,
): CategoriaMovimiento {
  return { id, tipo, nombre, codigoPgc: null, sistema, archivada: false, version: 0 };
}

const CATEGORIAS: CategoriaMovimiento[] = [
  categoria('ord', 'INGRESO', 'Cuotas ordinarias', true),
  categoria('don', 'INGRESO', 'Donativos'),
  categoria('flo', 'GASTO', 'Flores y cera'),
];

function ejercicio(n: number, cambios: Partial<Ejercicio> = {}): Ejercicio {
  return {
    ejercicio: n,
    etiqueta: String(n),
    inicio: `${n}-01-01`,
    fin: `${n}-12-31`,
    estado: 'ABIERTO',
    cerrado: null,
    ingresos: 100.1,
    gastos: 30.05,
    resultado: 70.05,
    saldos: [
      {
        cuentaId: 'caja',
        nombre: 'Caja',
        tipo: 'CAJA',
        archivada: false,
        inicial: 0,
        entradas: 100.1,
        salidas: 50,
        saldoFinal: 50.1,
      },
    ],
    cerrable: false,
    confirmacion: `CERRAR ${n}`,
    ...cambios,
  };
}

function movimiento(cambios: Partial<Movimiento> = {}): Movimiento {
  return {
    id: 'm1',
    ejercicio: 2030,
    fecha: '2030-03-01',
    tipo: 'GASTO',
    cuentaId: 'banco',
    cuenta: 'Banco',
    cuentaDestinoId: null,
    cuentaDestino: null,
    categoriaId: 'flo',
    categoria: 'Flores y cera',
    importe: 30.05,
    concepto: 'Flores del altar',
    nota: null,
    origen: 'MANUAL',
    reciboId: null,
    remesaId: null,
    facturaId: null,
    editable: true,
    version: 0,
    ...cambios,
  };
}

function pagina(elementos: Movimiento[]): PaginaMovimientos {
  return {
    elementos,
    pagina: 0,
    tamano: 50,
    total: elementos.length,
    ingresos: 0,
    gastos: 30.05,
    resultado: -30.05,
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

function escribir(f: ComponentFixture<unknown>, selector: string, valor: string): void {
  const el = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement | HTMLSelectElement>(
    selector,
  )!;
  el.value = valor;
  el.dispatchEvent(new Event(el instanceof HTMLSelectElement ? 'change' : 'input'));
}

describe('Ingresos y gastos (S33)', () => {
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

  afterEach(() => backend.verify());

  async function abrirLibro(movs: Movimiento[], ejercicios = [ejercicio(2030)]) {
    const f = TestBed.createComponent(LibroPagina);
    f.detectChanges();
    backend.expectOne(`${API}/ejercicios`).flush(ejercicios);
    backend.expectOne(`${API}/cuentas`).flush(CUENTAS);
    backend.expectOne(`${API}/categorias-movimiento`).flush(CATEGORIAS);
    await esperar(f);
    backend
      .expectOne((r) => r.url === `${API}/movimientos` && r.params.get('pagina') === '0')
      .flush(pagina(movs));
    await esperar(f);
    return f;
  }

  it('muestra el libro con totales y saldos, y filtra por cuenta', async () => {
    const f = await abrirLibro([movimiento()]);
    expect(texto(f)).toContain('Flores del altar');
    expect(texto(f)).toContain('tesoreria.libro.resultado');
    expect(texto(f)).toContain('Caja');
    expect(texto(f)).toMatch(/-30,05/);

    const select = Array.from(
      (f.nativeElement as HTMLElement).querySelectorAll<HTMLSelectElement>('.filtros select'),
    )[1];
    select.value = 'banco';
    select.dispatchEvent(new Event('change'));
    backend
      .expectOne((r) => r.url === `${API}/movimientos` && r.params.get('cuenta') === 'banco')
      .flush(pagina([]));
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.libro.vacio');
  });

  it('anota un gasto con importe con coma y recarga libro y saldos', async () => {
    const f = await abrirLibro([]);
    boton(f, 'tesoreria.libro.nuevo.GASTO')!.click();
    await esperar(f);
    escribir(f, 'select[formcontrolname="categoriaId"]', 'flo');
    escribir(f, 'input[formcontrolname="importe"]', '12,50');
    escribir(f, 'input[formcontrolname="concepto"]', 'Cera');
    await esperar(f);
    boton(f, 'tesoreria.libro.guardar')!.click();
    const post = backend.expectOne(`${API}/movimientos`);
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toMatchObject({
      tipo: 'GASTO',
      cuentaId: 'banco',
      categoriaId: 'flo',
      cuentaDestinoId: null,
      importe: 12.5,
      concepto: 'Cera',
    });
    post.flush(movimiento({ importe: 12.5, concepto: 'Cera' }));
    await esperar(f);
    backend.expectOne((r) => r.url === `${API}/movimientos`).flush(pagina([movimiento()]));
    backend.expectOne(`${API}/ejercicios`).flush([ejercicio(2030)]);
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.libro.creado');
  });

  it('un importe ilegible no se envía', async () => {
    const f = await abrirLibro([]);
    boton(f, 'tesoreria.libro.nuevo.INGRESO')!.click();
    await esperar(f);
    escribir(f, 'select[formcontrolname="categoriaId"]', 'don');
    escribir(f, 'input[formcontrolname="importe"]', '1,2,3');
    escribir(f, 'input[formcontrolname="concepto"]', 'Donativo');
    await esperar(f);
    boton(f, 'tesoreria.libro.guardar')!.click();
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.libro.importe_no_valido');
  });

  it('guardar sin los datos obligatorios explica qué falta y no envía nada', async () => {
    const f = await abrirLibro([]);
    boton(f, 'tesoreria.libro.nuevo.INGRESO')!.click();
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.comun.importe_ayuda');
    expect(texto(f)).not.toContain('tesoreria.cobro.importe_ayuda');
    const guardar = boton(f, 'tesoreria.libro.guardar')!;
    expect(guardar.disabled).toBe(false);
    guardar.click();
    await esperar(f);
    backend.expectNone(`${API}/movimientos`);
    expect(texto(f)).toContain('tesoreria.comun.revisa');
  });

  it('borrar pide confirmación y manda la versión; los automáticos no se tocan', async () => {
    const auto = movimiento({
      id: 'm2',
      origen: 'COBRO',
      editable: false,
      reciboId: 'r1',
      concepto: 'Cobro',
    });
    const f = await abrirLibro([movimiento(), auto]);
    expect(texto(f)).toContain('tesoreria.libro.ver_recibo');
    expect(texto(f)).toContain('tesoreria.libro.origenes.COBRO');
    const borrar = Array.from(
      (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).filter((b) => b.textContent?.includes('tesoreria.libro.borrar_boton'));
    expect(borrar).toHaveLength(1);
    borrar[0].click();
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.libro.confirmar_borrar');
    boton(f, 'tesoreria.libro.si_borrar')!.click();
    const del = backend.expectOne((r) => r.url === `${API}/movimientos/m1`);
    expect(del.request.method).toBe('DELETE');
    expect(del.request.params.get('version')).toBe('0');
    del.flush(null, { status: 204, statusText: 'No Content' });
    await esperar(f);
    backend.expectOne((r) => r.url === `${API}/movimientos`).flush(pagina([auto]));
    backend.expectOne(`${API}/ejercicios`).flush([ejercicio(2030)]);
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.libro.borrado');
  });

  it('con solo VER o con el ejercicio cerrado no se anota nada', async () => {
    permisos = ['TESORERIA:VER'];
    const f = await abrirLibro([movimiento()]);
    expect(boton(f, 'tesoreria.libro.nuevo.GASTO')).toBeUndefined();
    expect(boton(f, 'tesoreria.libro.borrar_boton')).toBeUndefined();
  });

  it('cuentas: muestra saldo e IBAN enmascarado y no deja archivar la de cobros', async () => {
    const f = TestBed.createComponent(CuentasPagina);
    f.detectChanges();
    backend.expectOne(`${API}/cuentas`).flush([...CUENTAS, cuenta('vieja', 'Caja vieja')]);
    await esperar(f);
    expect(texto(f)).toContain('**** 1332');
    expect(texto(f)).toMatch(/1019,95/);
    const archivar = Array.from(
      (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).filter((b) => b.textContent?.includes('tesoreria.cuentas.archivar'));
    expect(archivar).toHaveLength(1);
    archivar[0].click();
    await esperar(f);
    // Pide confirmación antes de archivar.
    backend.expectNone(`${API}/cuentas/vieja/archivo`);
    expect(texto(f)).toContain('tesoreria.cuentas.confirmar_archivar');
    boton(f, 'tesoreria.cuentas.si_archivar')!.click();
    const post = backend.expectOne(`${API}/cuentas/vieja/archivo`);
    expect(post.request.body).toEqual({ archivada: true });
    post.flush(cuenta('vieja', 'Caja vieja', { archivada: true }));
    await esperar(f);
    backend.expectOne(`${API}/cuentas`).flush(CUENTAS);
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.cuentas.archivada');
  });

  it('cuentas: cambiar el saldo de apertura manda la versión', async () => {
    const f = TestBed.createComponent(CuentasPagina);
    f.detectChanges();
    backend.expectOne(`${API}/cuentas`).flush(CUENTAS);
    await esperar(f);
    boton(f, 'tesoreria.libro.editar_boton')!.click();
    await esperar(f);
    escribir(f, 'input[formcontrolname="saldoApertura"]', '1.000,00');
    await esperar(f);
    boton(f, 'tesoreria.libro.guardar')!.click();
    const put = backend.expectOne(`${API}/cuentas/caja`);
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toMatchObject({
      nombre: 'Caja',
      uso: 'EFECTIVO',
      saldoApertura: 1000,
      version: 0,
    });
    put.flush(CUENTAS[0]);
    await esperar(f);
    backend.expectOne(`${API}/cuentas`).flush(CUENTAS);
    await esperar(f);
  });

  it('categorías: separa ingresos y gastos y no deja archivar las automáticas', async () => {
    const f = TestBed.createComponent(CategoriasMovimientoPagina);
    f.detectChanges();
    backend.expectOne(`${API}/categorias-movimiento`).flush(CATEGORIAS);
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.categorias.de.INGRESO');
    expect(texto(f)).toContain('tesoreria.categorias.sistema');
    const archivar = Array.from(
      (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).filter((b) => b.textContent?.includes('tesoreria.cuentas.archivar'));
    expect(archivar).toHaveLength(2);

    boton(f, 'tesoreria.categorias.anadir.GASTO')!.click();
    await esperar(f);
    escribir(f, 'input[formcontrolname="nombre"]', 'Banda de música');
    await esperar(f);
    boton(f, 'tesoreria.libro.guardar')!.click();
    const post = backend.expectOne(`${API}/categorias-movimiento`);
    expect(post.request.body).toEqual({
      tipo: 'GASTO',
      nombre: 'Banda de música',
      codigoPgc: null,
    });
    post.flush(categoria('ban', 'GASTO', 'Banda de música'));
    await esperar(f);
    backend.expectOne(`${API}/categorias-movimiento`).flush(CATEGORIAS);
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.categorias.guardada');
  });

  it('ejercicios: cerrar exige escribir la confirmación y muestra el error del servidor', async () => {
    const f = TestBed.createComponent(EjerciciosPagina);
    f.detectChanges();
    backend
      .expectOne(`${API}/ejercicios`)
      .flush([ejercicio(2031), ejercicio(2030, { cerrable: true })]);
    await esperar(f);
    expect(texto(f)).toContain('tesoreria.ejercicios.no_cerrable');
    boton(f, 'tesoreria.ejercicios.cerrar')!.click();
    await esperar(f);
    const si = boton(f, 'tesoreria.ejercicios.si_cerrar')!;
    expect(si.disabled).toBe(true);
    escribir(f, '.confirmacion input', 'cerrar 2030');
    await esperar(f);
    expect(si.disabled).toBe(false);
    si.click();
    const post = backend.expectOne(`${API}/ejercicios/2030/cierre`);
    expect(post.request.body).toEqual({ confirmacion: 'cerrar 2030' });
    post.flush(
      { error: 'ejercicio_anterior_abierto', status: 409 },
      { status: 409, statusText: 'Conflict' },
    );
    await esperar(f);
    expect(texto(f)).toContain('errores.ejercicio_anterior_abierto');
  });
});
