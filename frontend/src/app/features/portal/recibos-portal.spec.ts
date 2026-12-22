import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../core/api/interceptores';
import { ReciboPortalPagina } from './recibo';
import { RecibosPortalPagina } from './recibos';
import { ReciboPortal, RecibosPortalService, claveEstadoPortal } from './recibos-portal.service';

const API = '/api/portal/recibos';

// Datos inventados.
function recibo(cambios: Partial<ReciboPortal> = {}): ReciboPortal {
  return {
    id: 'r-1',
    ejercicio: 2026,
    numero: '2026/000012',
    hermanoId: 'h-1',
    hermanoNombre: 'Ana Pérez',
    propio: true,
    pagadorNombre: 'Ana Pérez',
    concepto: 'Cuota 2026',
    tipo: 'ORDINARIA',
    fechaInicio: '2026-01-01',
    fechaFin: '2026-12-31',
    importe: 60,
    importeCobrado: 0,
    pendiente: 60,
    formaPago: 'VENTANILLA',
    estado: 'PENDIENTE',
    motivoDevolucion: null,
    ...cambios,
  };
}

function pagina(elementos: ReciboPortal[], ejercicios = [2026, 2025]) {
  return {
    elementos,
    pagina: 0,
    tamano: 50,
    total: elementos.length,
    ejercicio: 2026,
    ejercicios,
    resumen: { pendientes: 1, importePendiente: 60, futuros: 0, importeFuturo: 0 },
  };
}

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

describe('Mis recibos (portal)', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideTranslateService({ lang: 'es' }),
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  describe('RecibosPortalService', () => {
    it('nunca manda un id de hermano y solo los filtros pedidos', async () => {
      const servicio = TestBed.inject(RecibosPortalService);
      const espera = servicio.listar(null, false, 0);
      const peticion = backend.expectOne((r) => r.url === API);
      expect(peticion.request.params.keys()).toEqual(['pagina']);
      peticion.flush(pagina([]));
      await espera;

      const otra = servicio.listar(2025, true, 2);
      const conFiltros = backend.expectOne((r) => r.url === API);
      expect(conFiltros.request.params.get('ejercicio')).toBe('2025');
      expect(conFiltros.request.params.get('soloPendientes')).toBe('true');
      expect(conFiltros.request.params.get('pagina')).toBe('2');
      conFiltros.flush(pagina([]));
      await otra;
    });

    it('explica el estado en lenguaje llano y distingue lo domiciliado', () => {
      expect(claveEstadoPortal({ estado: 'PENDIENTE', formaPago: 'DOMICILIACION' })).toBe(
        'portal.recibos.estado.PENDIENTE_DOMICILIADO',
      );
      expect(claveEstadoPortal({ estado: 'PENDIENTE', formaPago: 'VENTANILLA' })).toBe(
        'portal.recibos.estado.PENDIENTE',
      );
      expect(claveEstadoPortal({ estado: 'DEVUELTO', formaPago: 'DOMICILIACION' })).toBe(
        'portal.recibos.estado.DEVUELTO',
      );
    });
  });

  describe('Listado', () => {
    async function abrir(
      elementos: ReciboPortal[],
    ): Promise<ComponentFixture<RecibosPortalPagina>> {
      const f = TestBed.createComponent(RecibosPortalPagina);
      f.detectChanges();
      backend.expectOne((r) => r.url === API).flush(pagina(elementos));
      await esperar(f);
      return f;
    }

    it('muestra el total pendiente, los recibos de la familia y el enlace al detalle', async () => {
      const f = await abrir([
        recibo(),
        recibo({
          id: 'r-2',
          propio: false,
          hermanoNombre: 'Lucía Pérez',
          importeCobrado: 20,
          pendiente: 40,
          estado: 'PARCIAL',
        }),
      ]);
      const texto = f.nativeElement.textContent as string;
      expect(texto).toContain('portal.recibos.resumen');
      expect(texto).toContain('portal.recibos.de');
      expect(texto).toContain('portal.recibos.estado.PARCIAL');
      expect(texto).toContain('portal.recibos.queda');
      const enlace = f.nativeElement.querySelector('.recibos-portal a') as HTMLAnchorElement;
      expect(enlace.getAttribute('href')).toBe('/portal/recibos/r-1');
      const opciones = Array.from(f.nativeElement.querySelectorAll('option')).map(
        (o) => (o as HTMLOptionElement).value,
      );
      expect(opciones).toEqual(['2026', '2025']);
    });

    it('«solo pendientes» y el año van en la URL y recargan', async () => {
      const f = await abrir([recibo()]);
      const router = TestBed.inject(Router);
      const casilla = f.nativeElement.querySelector('input[type="checkbox"]') as HTMLInputElement;
      casilla.click();
      await f.whenStable();
      expect(router.url).toContain('pendientes=1');
      const pendientes = backend.expectOne((r) => r.url === API);
      expect(pendientes.request.params.get('soloPendientes')).toBe('true');
      pendientes.flush(pagina([recibo()]));
      await esperar(f);

      const selector = f.nativeElement.querySelector('select') as HTMLSelectElement;
      selector.value = '2025';
      selector.dispatchEvent(new Event('change'));
      await f.whenStable();
      expect(router.url).toContain('ejercicio=2025');
      const anio = backend.expectOne((r) => r.url === API);
      expect(anio.request.params.get('ejercicio')).toBe('2025');
      expect(anio.request.params.get('soloPendientes')).toBe('true');
      anio.flush(pagina([]));
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('portal.recibos.vacio_pendientes');
    });

    it('descarga el PDF de un recibo', async () => {
      const f = await abrir([recibo()]);
      (f.nativeElement.querySelector('.recibos-portal button') as HTMLButtonElement).click();
      const peticion = backend.expectOne(`${API}/r-1/pdf`);
      expect(peticion.request.responseType).toBe('blob');
      peticion.flush(new Blob(['%PDF']), {
        headers: { 'Content-Disposition': 'attachment; filename="recibo-2026-000012.pdf"' },
      });
      await esperar(f);
      expect(f.nativeElement.querySelector('[role="alert"]')).toBeNull();
    });

    it('si se pasa del límite de descargas, lo explica', async () => {
      const f = await abrir([recibo()]);
      (f.nativeElement.querySelector('.recibos-portal button') as HTMLButtonElement).click();
      backend.expectOne(`${API}/r-1/pdf`).flush(
        new Blob([JSON.stringify({ error: 'demasiadas_peticiones' })], {
          type: 'application/problem+json',
        }),
        { status: 429, statusText: 'Too Many Requests' },
      );
      await esperar(f);
      await esperar(f);
      expect(f.nativeElement.querySelector('[role="alert"]')?.textContent).toContain(
        'errores.demasiadas_peticiones',
      );
    });

    it('sin ficha vinculada lo explica y no muestra filtros', async () => {
      const f = TestBed.createComponent(RecibosPortalPagina);
      f.detectChanges();
      backend
        .expectOne((r) => r.url === API)
        .flush({ error: 'sin_ficha' }, { status: 404, statusText: 'Not Found' });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('portal.sin_ficha');
      expect(f.nativeElement.querySelector('select')).toBeNull();
    });
  });

  describe('Detalle', () => {
    async function abrir(
      cuerpo: object,
      estado = 200,
    ): Promise<ComponentFixture<ReciboPortalPagina>> {
      const f = TestBed.createComponent(ReciboPortalPagina);
      f.componentRef.setInput('id', 'r-1');
      f.detectChanges();
      const peticion = backend.expectOne(`${API}/r-1`);
      if (estado === 200) {
        peticion.flush(cuerpo);
      } else {
        peticion.flush(cuerpo, { status: estado, statusText: 'Error' });
      }
      await esperar(f);
      return f;
    }

    it('muestra los pagos y el motivo de la devolución en lenguaje llano', async () => {
      const f = await abrir({
        recibo: recibo({
          estado: 'DEVUELTO',
          formaPago: 'DOMICILIACION',
          motivoDevolucion: 'AM04',
          importeCobrado: 10,
          pendiente: 50,
        }),
        pagos: [{ fecha: '2026-02-01', importe: 10, medio: 'EFECTIVO' }],
      });
      const texto = f.nativeElement.textContent as string;
      expect(texto).toContain('Cuota 2026');
      expect(texto).toContain('portal.recibos.estado.DEVUELTO');
      expect(texto).toContain('tesoreria.devoluciones.motivos.AM04');
      expect(texto).toContain('portal.recibos.ayuda_devuelto');
      expect(f.nativeElement.querySelectorAll('.pagos li').length).toBe(1);

      (f.nativeElement.querySelector('.acciones button') as HTMLButtonElement).click();
      backend.expectOne(`${API}/r-1/pdf`).flush(new Blob(['%PDF']));
      await esperar(f);
    });

    it('sin pagos lo dice', async () => {
      const f = await abrir({ recibo: recibo(), pagos: [] });
      expect(f.nativeElement.textContent).toContain('portal.recibos.sin_pagos');
    });

    it('un recibo que no es mío da el mismo mensaje que uno inexistente', async () => {
      const f = await abrir({ error: 'no_encontrado' }, 404);
      expect(f.nativeElement.textContent).toContain('portal.recibos.no_encontrado');
    });
  });
});
