import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { PlanesPagina, errorTramos } from './planes';
import { Plan, importeDeTexto } from './planes.service';
import { SuscripcionEntidadBloque } from './suscripcion-entidad';
import { SuscripcionesPagina } from './suscripciones';

const PLANES = '/api/plataforma/planes';
const CONFIGURACION = '/api/plataforma/suscripcion/configuracion';

const PLAN: Plan = {
  id: 'p1',
  nombre: 'Plan general',
  descripcion: null,
  tramos: [
    { hastaHermanos: 50, importe: 15 },
    { hastaHermanos: null, importe: 25.5 },
  ],
  entidades: 2,
  porDefecto: true,
};

/** Acceso de prueba a lo protegido de la página de planes. */
interface PaginaPlanes {
  nuevo(): void;
  anadirTramo(): void;
  guardar(): Promise<void>;
  pedirBorrado(plan: Plan): void;
  borrar(plan: Plan): Promise<void>;
  formulario: {
    controls: {
      nombre: { setValue(v: string): void };
      tramos: { length: number; at(i: number): { setValue(v: object): void } };
    };
  };
  errorPlan(): string | null;
  errorBorrado(): string | null;
}

describe('Plataforma: planes y suscripciones', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideTranslateService({ lang: 'es' }),
      ],
    });
    TestBed.inject(TranslateService).setTranslation('es', {
      suscripcion: {
        tramo_hasta: 'De {{desde}} a {{hasta}} hermanos: {{importe}} al mes',
        tramo_primero: 'Hasta {{hasta}} hermanos: {{importe}} al mes',
        tramo_sin_limite: 'Desde {{desde}} hermanos: {{importe}} al mes',
        tramo_actual: 'tramo de hoy',
      },
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  async function estable<T>(fixture: ComponentFixture<T>) {
    await new Promise((r) => setTimeout(r));
    await fixture.whenStable();
    fixture.detectChanges();
  }

  describe('validación', () => {
    it('lee importes con coma o punto y rechaza los demás', () => {
      expect(importeDeTexto('15,5')).toBe(15.5);
      expect(importeDeTexto(' 20.00 € ')).toBe(20);
      expect(importeDeTexto('-1')).toBeNull();
      expect(importeDeTexto('1,234')).toBeNull();
      expect(importeDeTexto('')).toBeNull();
    });

    it('exige límites crecientes salvo en el último tramo', () => {
      expect(errorTramos([{ hasta: '', importe: '10' }])).toBeNull();
      expect(
        errorTramos([
          { hasta: '50', importe: '10' },
          { hasta: '150', importe: '20' },
          { hasta: '', importe: '30' },
        ]),
      ).toBeNull();
      expect(
        errorTramos([
          { hasta: '50', importe: '10' },
          { hasta: '50', importe: '20' },
          { hasta: '', importe: '30' },
        ]),
      ).toBe('plataforma.planes.error.creciente');
      expect(
        errorTramos([
          { hasta: '', importe: '10' },
          { hasta: '', importe: '30' },
        ]),
      ).toBe('plataforma.planes.error.hasta');
      expect(errorTramos([{ hasta: '', importe: 'abc' }])).toBe('plataforma.planes.error.importe');
    });
  });

  describe('PlanesPagina', () => {
    async function abrir() {
      const fixture = TestBed.createComponent(PlanesPagina);
      fixture.detectChanges();
      backend.expectOne(PLANES).flush([PLAN]);
      backend.expectOne(CONFIGURACION).flush({ diasPrueba: 30, planPorDefectoId: 'p1' });
      await estable(fixture);
      return fixture;
    }

    it('muestra los planes con sus tramos en palabras', async () => {
      const fixture = await abrir();
      const texto = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(texto).toContain('Plan general');
      expect(texto).toContain('Hasta 50 hermanos: 15,00');
      expect(texto).toContain('Desde 51 hermanos: 25,50');
    });

    it('crea un plan con sus tramos y el último sin límite', async () => {
      const fixture = await abrir();
      const pagina = fixture.componentInstance as unknown as PaginaPlanes;
      pagina.nuevo();
      pagina.anadirTramo();
      pagina.formulario.controls.nombre.setValue('  Plan pequeño ');
      pagina.formulario.controls.tramos.at(0).setValue({ hasta: '25', importe: '9,90' });
      pagina.formulario.controls.tramos.at(1).setValue({ hasta: 'ignorado', importe: '19' });
      void pagina.guardar();
      const peticion = backend.expectOne((r) => r.method === 'POST' && r.url === PLANES);
      expect(peticion.request.body).toEqual({
        nombre: 'Plan pequeño',
        descripcion: null,
        tramos: [
          { hastaHermanos: 25, importe: 9.9 },
          { hastaHermanos: null, importe: 19 },
        ],
      });
      peticion.flush({ ...PLAN, id: 'p2' });
      await estable(fixture);
      backend.expectOne(PLANES).flush([PLAN]);
      await estable(fixture);
    });

    it('no envía tramos mal ordenados y explica un nombre repetido', async () => {
      const fixture = await abrir();
      const pagina = fixture.componentInstance as unknown as PaginaPlanes;
      pagina.nuevo();
      pagina.anadirTramo();
      pagina.anadirTramo();
      pagina.formulario.controls.nombre.setValue('Plan');
      pagina.formulario.controls.tramos.at(0).setValue({ hasta: '30', importe: '1' });
      pagina.formulario.controls.tramos.at(1).setValue({ hasta: '20', importe: '2' });
      pagina.formulario.controls.tramos.at(2).setValue({ hasta: '', importe: '3' });
      await pagina.guardar();
      expect(pagina.errorPlan()).toBe('plataforma.planes.error.creciente');

      pagina.formulario.controls.tramos.at(1).setValue({ hasta: '40', importe: '2' });
      void pagina.guardar();
      backend
        .expectOne((r) => r.method === 'POST')
        .flush({ error: 'nombre_repetido' }, { status: 409, statusText: 'Conflict' });
      await estable(fixture);
      expect(pagina.errorPlan()).toBe('plataforma.planes.error.nombre_repetido');
    });

    it('borrar pide confirmación y explica si está en uso', async () => {
      const fixture = await abrir();
      const pagina = fixture.componentInstance as unknown as PaginaPlanes;
      pagina.pedirBorrado(PLAN);
      fixture.detectChanges();
      expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).not.toBeNull();
      void pagina.borrar(PLAN);
      backend
        .expectOne((r) => r.method === 'DELETE' && r.url === `${PLANES}/p1`)
        .flush({ error: 'en_uso' }, { status: 409, statusText: 'Conflict' });
      await estable(fixture);
      expect(pagina.errorBorrado()).toBe('plataforma.planes.error.en_uso');
    });
  });

  describe('SuscripcionesPagina', () => {
    it('muestra la cuota de cada entidad y el total mensual', async () => {
      const fixture = TestBed.createComponent(SuscripcionesPagina);
      fixture.detectChanges();
      backend.expectOne('/api/plataforma/suscripciones').flush({
        entidades: [
          {
            id: 'e1',
            nombre: 'Cofradía de prueba',
            tipo: 'COFRADIA',
            estado: 'ACTIVA',
            cuota: {
              planId: 'p1',
              planNombre: 'Plan general',
              hermanosActivos: 120,
              tramo: 2,
              importe: 25.5,
            },
          },
        ],
        totalMensual: 1234.5,
        totalEnPrueba: 0,
      });
      await estable(fixture);
      const texto = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(texto).toContain('Cofradía de prueba');
      expect(texto).toContain('120');
      expect(texto).toContain('1234,50');
    });
  });

  describe('SuscripcionEntidadBloque', () => {
    it('cambia el plan de la entidad', async () => {
      const fixture = TestBed.createComponent(SuscripcionEntidadBloque);
      fixture.componentRef.setInput('entidad', 'e1');
      fixture.detectChanges();
      const suscripcion = {
        entidadId: 'e1',
        estado: 'ACTIVA',
        finPrueba: null,
        activaDesde: '2026-12-01',
        tramos: PLAN.tramos,
        cuota: { planId: null, planNombre: null, hermanosActivos: 3, tramo: null, importe: null },
      };
      backend.expectOne('/api/plataforma/entidades/e1/suscripcion').flush(suscripcion);
      backend.expectOne(PLANES).flush([PLAN]);
      await estable(fixture);

      const bloque = fixture.componentInstance as unknown as {
        formulario: { controls: { plan: { setValue(v: string): void } } };
        cambiarPlan(): Promise<void>;
      };
      bloque.formulario.controls.plan.setValue('p1');
      void bloque.cambiarPlan();
      const peticion = backend.expectOne(
        (r) => r.method === 'PUT' && r.url === '/api/plataforma/entidades/e1/suscripcion',
      );
      expect(peticion.request.body).toEqual({ planId: 'p1' });
      peticion.flush({
        ...suscripcion,
        cuota: {
          planId: 'p1',
          planNombre: 'Plan general',
          hermanosActivos: 3,
          tramo: 1,
          importe: 15,
        },
      });
      await estable(fixture);
      const texto = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(texto).toContain('Plan general');
      expect(texto).toContain('tramo de hoy');
    });
  });
});
