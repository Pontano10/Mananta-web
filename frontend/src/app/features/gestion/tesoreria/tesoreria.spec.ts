import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { vi } from 'vitest';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { CuotaHermanoSeccion } from './cuota-hermano';
import { CuotasPagina } from './cuotas';
import { RecibosPagina, mesesDelEjercicio } from './recibos';
import {
  CuotaHermano,
  CuotasVista,
  Recibo,
  euros,
  leerImporte,
  repartoPlazos,
} from './tesoreria.service';

const API = '/api/tesoreria';

function vista(cambios: Partial<CuotasVista> = {}): CuotasVista {
  return {
    ejercicio: 2030,
    etiqueta: '2030',
    ejercicioActual: 2030,
    inicio: '2030-01-01',
    fin: '2030-12-31',
    fraccionamiento: 'ANUAL',
    prorrateoAltas: false,
    conRecibos: false,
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
      { categoriaId: 'c-2', nombre: 'Menor', activa: true, importeAnual: null },
    ],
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
    concepto: 'Cuota ordinaria 2030',
    importe: 120,
    prorrateado: false,
    formaPago: 'VENTANILLA',
    estado: 'PENDIENTE',
    fechaInicio: '2030-01-01',
    fechaFin: '2030-12-31',
    tipo: 'ORDINARIA',
    importeCobrado: 0,
    pendiente: 120,
    version: 0,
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

function botonPorTexto(f: ComponentFixture<unknown>, clave: string): HTMLButtonElement | undefined {
  return Array.from(
    (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
  ).find((b) => b.textContent?.includes(clave));
}

describe('Funciones de cuotas (S27)', () => {
  it('lee importes con coma, punto de millar y rechaza lo que no es un importe', () => {
    expect(leerImporte('60')).toBe(60);
    expect(leerImporte('12,5')).toBe(12.5);
    expect(leerImporte('1.234,50')).toBe(1234.5);
    expect(leerImporte('0')).toBe(0);
    expect(leerImporte('')).toBeNull();
    expect(leerImporte('-3')).toBeNull();
    expect(leerImporte('12,345')).toBeNull();
    expect(leerImporte('10000')).toBeNull();
    expect(leerImporte('abc')).toBeNull();
    // Regresión (estabilización E6): «12.50» se leía como 1.250 €.
    expect(leerImporte('12.50')).toBe(12.5);
    expect(leerImporte('12.5')).toBe(12.5);
    expect(leerImporte('1.234')).toBe(1234);
    expect(leerImporte('1.234,5')).toBe(1234.5);
    expect(leerImporte('1.2.3')).toBeNull();
    expect(leerImporte('12,50.')).toBeNull();
    expect(leerImporte('1,234.50')).toBeNull();
  });

  it('reparte la cuota con los céntimos sobrantes en el último plazo', () => {
    expect(repartoPlazos(100, 'MENSUAL')).toEqual({ normal: 8.33, ultimo: 8.37 });
    expect(repartoPlazos(120, 'MENSUAL')).toEqual({ normal: 10, ultimo: 10 });
    expect(repartoPlazos(100, 'ANUAL')).toEqual({ normal: 100, ultimo: 100 });
    expect(repartoPlazos(100, 'TRIMESTRAL')).toEqual({ normal: 25, ultimo: 25 });
  });

  it('da formato español a los euros', () => {
    expect(euros(1234.5).replace(/\s/g, ' ')).toBe('1234,50 €');
    expect(euros(null)).toBe('—');
  });

  it('los meses del ejercicio empiezan en el mes de inicio', () => {
    const meses = mesesDelEjercicio('2030-09-01');
    expect(meses).toHaveLength(12);
    expect(meses[0]).toEqual({ numero: 1, nombre: 'septiembre' });
    expect(meses[4].nombre).toBe('enero');
  });
});

describe('Pantallas de tesorería (S27)', () => {
  let backend: HttpTestingController;
  let permisos: string[];

  beforeEach(() => {
    permisos = ['TESORERIA:EDITAR'];
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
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

  afterEach(() => {
    // La tarjeta de vencimientos de facturas (S34) de la página de recibos no es objeto de estas pruebas.
    backend.match(`${API}/facturas/resumen-vencimientos`);
    backend.match(`${API}/informes/estado`);
    backend.match(`${API}/cuota-ingreso/hermanos/h-1`);
    backend.verify();
    vi.restoreAllMocks();
  });

  describe('Cuotas', () => {
    it('muestra las cuotas y guarda solo los importes escritos', async () => {
      const f = TestBed.createComponent(CuotasPagina);
      f.detectChanges();
      backend.expectOne(`${API}/cuotas`).flush(vista());
      await esperar(f);
      expect(texto(f)).toContain('Adulto');
      const campos = (f.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'ul.categorias input',
      );
      expect(campos[0].value).toBe('120,00');
      expect(campos[1].value).toBe('');

      campos[1].value = '60';
      campos[1].dispatchEvent(new Event('input'));
      f.detectChanges();
      const guardar = Array.from(
        (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find((b) => b.textContent?.includes('tesoreria.cuotas.guardar_importes'))!;
      guardar.click();
      const peticion = backend.expectOne(`${API}/cuotas/2030/importes`);
      expect(peticion.request.method).toBe('PUT');
      expect(peticion.request.body).toEqual({
        importes: [
          { categoriaId: 'c-1', importe: 120 },
          { categoriaId: 'c-2', importe: 60 },
        ],
      });
      peticion.flush(vista());
      await esperar(f);
      expect(texto(f)).toContain('tesoreria.cuotas.importes_guardados');
    });

    it('un importe mal escrito avisa y no deja guardar', async () => {
      const f = TestBed.createComponent(CuotasPagina);
      f.detectChanges();
      backend.expectOne(`${API}/cuotas`).flush(vista());
      await esperar(f);
      const campo = (f.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'ul.categorias input',
      )[0];
      campo.value = '12,345';
      campo.dispatchEvent(new Event('input'));
      f.detectChanges();
      expect(texto(f)).toContain('tesoreria.cuotas.error_importe');
      const guardar = Array.from(
        (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find((b) => b.textContent?.includes('tesoreria.cuotas.guardar_importes'))!;
      expect(guardar.disabled).toBe(true);
    });

    it('quien solo puede ver no tiene botones de guardar', async () => {
      permisos = ['TESORERIA:VER'];
      const f = TestBed.createComponent(CuotasPagina);
      f.detectChanges();
      backend.expectOne(`${API}/cuotas`).flush(vista());
      await esperar(f);
      expect(texto(f)).not.toContain('tesoreria.cuotas.guardar_importes');
      expect(texto(f)).not.toContain('tesoreria.cuotas.copiar');
    });

    it('un error del servidor se muestra con su mensaje', async () => {
      const confirmar = vi.spyOn(window, 'confirm').mockReturnValue(true);
      const f = TestBed.createComponent(CuotasPagina);
      f.detectChanges();
      backend.expectOne(`${API}/cuotas`).flush(vista());
      await esperar(f);
      const copiar = Array.from(
        (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find((b) => b.textContent?.includes('tesoreria.cuotas.copiar'))!;
      copiar.click();
      // Ya hay importes: copiar los sustituye y se pide confirmación.
      expect(confirmar).toHaveBeenCalledWith('tesoreria.cuotas.confirmar_copiar');
      backend
        .expectOne(`${API}/cuotas/2030/importes/copiar-anterior`)
        .flush({ error: 'sin_importes_anteriores' }, { status: 422, statusText: 'x' });
      await esperar(f);
      expect(texto(f)).toContain('errores.sin_importes_anteriores');
    });
  });

  describe('Recibos', () => {
    async function abrir(): Promise<ComponentFixture<RecibosPagina>> {
      const f = TestBed.createComponent(RecibosPagina);
      f.detectChanges();
      await new Promise((r) => setTimeout(r));
      backend.expectOne(`${API}/cuotas`).flush(vista());
      await new Promise((r) => setTimeout(r));
      backend
        .expectOne((r) => r.url === `${API}/recibos`)
        .flush({ elementos: [recibo()], pagina: 0, tamano: 50, total: 1, totalImporte: 120 });
      await esperar(f);
      return f;
    }

    it('lista los recibos con su total', async () => {
      const f = await abrir();
      expect(texto(f)).toContain('2030/000001');
      expect(texto(f)).toContain('Ana Pérez');
      expect(texto(f)).toContain('Cuota ordinaria 2030');
    });

    it('genera con vista previa y confirmación', async () => {
      const f = await abrir();
      const generar = Array.from(
        (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find((b) => b.textContent?.includes('tesoreria.recibos.generar'))!;
      generar.click();
      const previa = backend.expectOne((r) => r.url === `${API}/recibos/generacion`);
      expect(previa.request.params.get('hastaMes')).toBe('1');
      previa.flush({
        ejercicio: 2030,
        hastaMes: 1,
        recibos: 3,
        total: 360,
        yaExistian: 0,
        noPagan: 1,
        categoriasSinImporte: [],
      });
      await esperar(f);
      const crear = Array.from(
        (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find((b) => b.textContent?.includes('tesoreria.recibos.confirmar_generar'))!;
      expect(crear.disabled).toBe(false);
      crear.click();
      const post = backend.expectOne(`${API}/recibos/generacion`);
      expect(post.request.method).toBe('POST');
      expect(post.request.body).toEqual({ ejercicio: 2030, hastaMes: 1 });
      post.flush({
        ejercicio: 2030,
        hastaMes: 1,
        recibos: 3,
        total: 360,
        yaExistian: 0,
        noPagan: 1,
        categoriasSinImporte: [],
      });
      await new Promise((r) => setTimeout(r));
      backend
        .expectOne((r) => r.url === `${API}/recibos`)
        .flush({ elementos: [recibo()], pagina: 0, tamano: 50, total: 1, totalImporte: 120 });
      await esperar(f);
      expect(texto(f)).toContain('tesoreria.recibos.generados');
    });

    it('si faltan cuotas de una categoría no deja crear los recibos', async () => {
      const f = await abrir();
      Array.from((f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'))
        .find((b) => b.textContent?.includes('tesoreria.recibos.generar'))!
        .click();
      backend
        .expectOne((r) => r.url === `${API}/recibos/generacion`)
        .flush({
          ejercicio: 2030,
          hastaMes: 1,
          recibos: 0,
          total: 0,
          yaExistian: 0,
          noPagan: 0,
          categoriasSinImporte: ['Menor'],
        });
      await esperar(f);
      expect(texto(f)).toContain('tesoreria.recibos.sin_importes');
      const crear = Array.from(
        (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find((b) => b.textContent?.includes('tesoreria.recibos.confirmar_generar'))!;
      expect(crear.disabled).toBe(true);
    });

    it('deshacer pide confirmación y no hace nada si se rechaza', async () => {
      const f = await abrir();
      vi.spyOn(window, 'confirm').mockReturnValue(false);
      Array.from((f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'))
        .find((b) => b.textContent?.includes('tesoreria.recibos.deshacer'))!
        .click();
      await esperar(f);
      backend.expectNone(`${API}/recibos/generacion/ultima`);
    });

    it('sin permiso de editar no se ofrece generar ni deshacer', async () => {
      permisos = ['TESORERIA:VER'];
      const f = await abrir();
      expect(texto(f)).not.toContain('tesoreria.recibos.generar');
      expect(texto(f)).not.toContain('tesoreria.recibos.deshacer');
    });
  });

  describe('Ficha del hermano', () => {
    function cuota(cambios: Partial<CuotaHermano> = {}): CuotaHermano {
      return {
        hermanoId: 'h-1',
        categoria: 'Adulto',
        ejercicio: 2030,
        etiquetaEjercicio: '2030',
        importeAnual: 120,
        fraccionamientoEntidad: 'ANUAL',
        fraccionamientoPropio: null,
        fraccionamientoAplicado: 'ANUAL',
        bloqueado: false,
        deBaja: false,
        recibos: [recibo()],
        ...cambios,
      };
    }

    it('un hermano de baja con recibos pendientes ofrece anularlos con motivo', async () => {
      const f = TestBed.createComponent(CuotaHermanoSeccion);
      f.componentRef.setInput('hermanoId', 'h-1');
      f.detectChanges();
      await new Promise((r) => setTimeout(r));
      backend.expectOne(`${API}/hermanos/h-1/cuota`).flush(cuota({ deBaja: true }));
      await esperar(f);
      expect(texto(f)).toContain('tesoreria.hermano.pendientes_baja');
      botonPorTexto(f, 'tesoreria.hermano.anular_pendientes')!.click();
      await esperar(f);
      botonPorTexto(f, 'tesoreria.anular.confirmar')!.click();
      await new Promise((r) => setTimeout(r));
      const p = backend.expectOne(`${API}/hermanos/h-1/recibos-pendientes/anulacion`);
      expect(p.request.body).toEqual({ motivo: 'tesoreria.hermano.motivo_baja' });
      p.flush({ recibos: 1, importe: 120 });
      await new Promise((r) => setTimeout(r));
      backend.expectOne(`${API}/hermanos/h-1/cuota`).flush(cuota({ deBaja: true, recibos: [] }));
      await esperar(f);
      expect(texto(f)).toContain('tesoreria.hermano.anulados');
    });

    it('muestra la cuota y cambia el fraccionamiento propio', async () => {
      const f = TestBed.createComponent(CuotaHermanoSeccion);
      f.componentRef.setInput('hermanoId', 'h-1');
      f.detectChanges();
      backend.expectOne(`${API}/hermanos/h-1/cuota`).flush(cuota());
      await esperar(f);
      expect(texto(f)).toContain('Adulto');
      expect(texto(f)).toContain('2030/000001');
      const selector = (f.nativeElement as HTMLElement).querySelector('select')!;
      selector.value = 'MENSUAL';
      selector.dispatchEvent(new Event('change'));
      const put = backend.expectOne(`${API}/hermanos/h-1/fraccionamiento`);
      expect(put.request.body).toEqual({ fraccionamiento: 'MENSUAL' });
      put.flush(cuota({ fraccionamientoPropio: 'MENSUAL', fraccionamientoAplicado: 'MENSUAL' }));
      await esperar(f);
      expect(texto(f)).toContain('tesoreria.hermano.guardado');
    });

    it('si ya tiene recibos avisa de que el cambio vale desde el ejercicio siguiente', async () => {
      const f = TestBed.createComponent(CuotaHermanoSeccion);
      f.componentRef.setInput('hermanoId', 'h-1');
      f.detectChanges();
      backend.expectOne(`${API}/hermanos/h-1/cuota`).flush(cuota({ bloqueado: true }));
      await esperar(f);
      const selector = (f.nativeElement as HTMLElement).querySelector('select')!;
      selector.value = '';
      selector.dispatchEvent(new Event('change'));
      backend
        .expectOne(`${API}/hermanos/h-1/fraccionamiento`)
        .flush(cuota({ bloqueado: true, fraccionamientoPropio: null }));
      await esperar(f);
      expect(texto(f)).toContain('tesoreria.hermano.desde_siguiente');
    });

    it('sin permiso de tesorería no se muestra nada ni se pide nada', async () => {
      permisos = [];
      const f = TestBed.createComponent(CuotaHermanoSeccion);
      f.componentRef.setInput('hermanoId', 'h-1');
      f.detectChanges();
      await esperar(f);
      expect(texto(f).trim()).toBe('');
      backend.expectNone(`${API}/hermanos/h-1/cuota`);
    });
  });
});
