import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { EntidadFichaPagina } from './entidad-ficha';
import { EntidadFormularioPagina } from './entidad-formulario';
import { EntidadesListaPagina } from './entidades-lista';
import { EntidadesService, FichaEntidad } from './entidades.service';

const API = '/api/plataforma/entidades';

/** Acceso de prueba a los formularios protegidos de los componentes. */
type ConParche<K extends string> = Record<K, { patchValue: (valor: object) => void }>;

function formularioDe(fixture: ComponentFixture<EntidadFormularioPagina>) {
  return (fixture.componentInstance as unknown as ConParche<'formulario'>).formulario;
}

const FICHA: FichaEntidad = {
  entidad: {
    id: 'e1',
    tipo: 'COFRADIA',
    slug: 'cofradia-de-prueba',
    estado: 'ACTIVA',
    motivoEstado: null,
    finPrueba: null,
    logoFicheroId: null,
    datos: {
      nombre: 'Cofradía de prueba',
      cif: 'G12345674',
      direccion: null,
      localidad: 'Puente Genil',
      provincia: null,
      codigoPostal: null,
      telefono: null,
      emailContacto: null,
      colorPrimario: '#1F4E79',
      colorSecundario: null,
      iban: null,
      acreedorSepa: null,
      inicioEjercicioMes: 9,
      inicioEjercicioDia: 1,
    },
    creado: '2026-12-14T10:00:00Z',
    actualizado: '2026-12-14T10:00:00Z',
  },
  perfiles: [
    { id: 'p1', codigo: 'PRESIDENCIA', nombre: 'Cofrade Mayor', tipo: 'BASE', editable: false },
  ],
};

const SUSCRIPCION = {
  entidadId: 'e1',
  estado: 'ACTIVA',
  finPrueba: null,
  activaDesde: null,
  tramos: [],
  cuota: { planId: null, planNombre: null, hermanosActivos: 0, tramo: null, importe: null },
};

describe('Plataforma: entidades', () => {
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
      plataforma: {
        entidades: {
          revisar: 'Revisa los datos marcados.',
          cif_repetido: 'Ya hay otra entidad con ese CIF.',
          confirmar: { SUSPENDIDA: 'Al suspenderla, ningún miembro podrá entrar.' },
          estado_cambiado: 'Estado cambiado.',
          estado: { ACTIVA: 'Activa', SUSPENDIDA: 'Suspendida' },
        },
      },
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  async function estable<T>(fixture: ComponentFixture<T>) {
    await fixture.whenStable();
    fixture.detectChanges();
  }

  describe('EntidadesService', () => {
    it('envía los filtros como parámetros y omite los vacíos', async () => {
      const servicio = TestBed.inject(EntidadesService);
      const respuesta = servicio.listar({ texto: '  ataos ', tipo: 'CORPORACION', estado: null });

      const peticion = backend.expectOne((r) => r.url === API);
      expect(peticion.request.params.get('texto')).toBe('ataos');
      expect(peticion.request.params.get('tipo')).toBe('CORPORACION');
      expect(peticion.request.params.has('estado')).toBe(false);
      expect(peticion.request.params.get('pagina')).toBe('0');
      peticion.flush({ elementos: [], pagina: 0, tamano: 20, total: 0 });
      await expect(respuesta).resolves.toMatchObject({ total: 0 });
    });

    it('sube el logotipo como formulario multiparte con el campo «fichero»', async () => {
      const servicio = TestBed.inject(EntidadesService);
      const fichero = new File([new Uint8Array([1, 2])], 'logo.png', { type: 'image/png' });
      const respuesta = servicio.subirLogotipo('e1', fichero);

      const peticion = backend.expectOne(`${API}/e1/logotipo`);
      expect(peticion.request.method).toBe('PUT');
      expect((peticion.request.body as FormData).get('fichero')).toBeInstanceOf(File);
      peticion.flush(FICHA);
      await respuesta;
    });

    it('la dirección del logotipo cambia con el fichero', () => {
      const servicio = TestBed.inject(EntidadesService);
      expect(servicio.urlLogotipo(FICHA.entidad)).toBeNull();
      expect(servicio.urlLogotipo({ ...FICHA.entidad, logoFicheroId: 'f1' })).toBe(
        `${API}/e1/logotipo?v=f1`,
      );
    });
  });

  describe('EntidadesListaPagina', () => {
    it('muestra las entidades con su estado y enlaza a su ficha', async () => {
      const fixture = TestBed.createComponent(EntidadesListaPagina);
      backend
        .expectOne((r) => r.url === API)
        .flush({
          elementos: [
            {
              id: 'e1',
              tipo: 'COFRADIA',
              nombre: 'Cofradía de prueba',
              localidad: 'Puente Genil',
              estado: 'SUSPENDIDA',
              finPrueba: null,
              creado: '2026-12-14T10:00:00Z',
            },
          ],
          pagina: 0,
          tamano: 20,
          total: 1,
        });
      await estable(fixture);

      const tarjeta: HTMLAnchorElement = fixture.nativeElement.querySelector('a.tarjeta');
      expect(tarjeta.textContent).toContain('Cofradía de prueba');
      expect(tarjeta.querySelector('.insignia')?.textContent).toContain('Suspendida');
      expect(tarjeta.getAttribute('href')).toContain('e1');
    });

    it('si no hay resultados lo dice y si falla deja reintentar', async () => {
      const fixture = TestBed.createComponent(EntidadesListaPagina);
      backend
        .expectOne((r) => r.url === API)
        .flush({ error: 'error_interno' }, { status: 500, statusText: 'Error' });
      await estable(fixture);
      const reintentar: HTMLButtonElement =
        fixture.nativeElement.querySelector('[role="alert"] button');
      reintentar.click();
      backend
        .expectOne((r) => r.url === API)
        .flush({ elementos: [], pagina: 0, tamano: 20, total: 0 });
      await estable(fixture);
      expect(fixture.nativeElement.querySelector('a.tarjeta')).toBeNull();
      expect(fixture.nativeElement.querySelector('[role="status"]')).not.toBeNull();
    });
  });

  describe('EntidadFormularioPagina', () => {
    it('da de alta con los datos normalizados y va a la ficha', async () => {
      const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const fixture = TestBed.createComponent(EntidadFormularioPagina);
      await estable(fixture);
      const formulario = formularioDe(fixture);
      formulario.patchValue({
        tipo: 'COFRADIA',
        nombre: '  Cofradía nueva ',
        cif: 'g12345674',
        localidad: ' ',
      });
      fixture.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));

      const peticion = backend.expectOne(API);
      expect(peticion.request.method).toBe('POST');
      expect(peticion.request.body).toMatchObject({
        tipo: 'COFRADIA',
        finPrueba: null,
        datos: {
          nombre: 'Cofradía nueva',
          cif: 'g12345674',
          localidad: null,
          inicioEjercicioMes: 1,
        },
      });
      peticion.flush(FICHA);
      await estable(fixture);
      expect(navegar).toHaveBeenCalledWith(['/plataforma/entidades', 'e1']);
    });

    it('no envía si falta el nombre o el color no tiene contraste', async () => {
      const fixture = TestBed.createComponent(EntidadFormularioPagina);
      await estable(fixture);
      const formulario = formularioDe(fixture);
      formulario.patchValue({ nombre: '', colorPrimario: '#FFFF00' });
      fixture.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));
      await estable(fixture);

      backend.expectNone(API);
      expect(fixture.nativeElement.querySelector('[role="alert"]').textContent).toContain(
        'Revisa los datos marcados.',
      );
    });

    it('muestra en cada campo los errores del servidor', async () => {
      const fixture = TestBed.createComponent(EntidadFormularioPagina);
      await estable(fixture);
      const formulario = formularioDe(fixture);
      formulario.patchValue({ nombre: 'Con CIF malo', cif: 'G12345675' });
      fixture.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));
      backend.expectOne(API).flush(
        {
          error: 'validacion',
          campos: [{ campo: 'datos.cif', mensaje: 'No es un NIF o CIF válido.' }],
        },
        { status: 422, statusText: 'Unprocessable' },
      );
      await estable(fixture);

      expect(fixture.nativeElement.textContent).toContain('No es un NIF o CIF válido.');
    });

    it('en edición carga la entidad, no deja cambiar el tipo y guarda con PUT', async () => {
      const fixture = TestBed.createComponent(EntidadFormularioPagina);
      fixture.componentRef.setInput('id', 'e1');
      fixture.detectChanges();
      backend.expectOne(`${API}/e1`).flush(FICHA);
      await estable(fixture);
      vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      fixture.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));
      const peticion = backend.expectOne(`${API}/e1`);
      expect(peticion.request.method).toBe('PUT');
      expect(peticion.request.body).toMatchObject({
        nombre: 'Cofradía de prueba',
        inicioEjercicioMes: 9,
      });
      expect(peticion.request.body).not.toHaveProperty('tipo');
      peticion.flush(FICHA);
      await estable(fixture);
    });
  });

  describe('EntidadFichaPagina', () => {
    async function crearFicha() {
      const fixture = TestBed.createComponent(EntidadFichaPagina);
      fixture.componentRef.setInput('id', 'e1');
      fixture.detectChanges();
      backend.expectOne(`${API}/e1`).flush(FICHA);
      await estable(fixture);
      // La ficha incluye la suscripción (S38), la domiciliación y cuotas (S39) y las invitaciones (S09).
      backend.expectOne(`${API}/e1/suscripcion`).flush(SUSCRIPCION);
      backend.expectOne('/api/plataforma/planes').flush([]);
      backend.expectOne(`${API}/e1/mandatos`).flush({
        vigente: null,
        historial: [],
        referenciaSugerida: 'MNT-E1-01',
        titularSugerido: 'X',
      });
      backend
        .expectOne((r) => r.url === '/api/plataforma/cobros/cuotas')
        .flush({ elementos: [], total: 0, pagina: 0, tamano: 50 });
      backend.expectOne(`${API}/e1/invitaciones`).flush([]);
      await estable(fixture);
      return fixture;
    }

    it('muestra los datos y los perfiles', async () => {
      const fixture = await crearFicha();
      expect(fixture.nativeElement.querySelector('h1').textContent).toContain('Cofradía de prueba');
      expect(fixture.nativeElement.querySelector('.perfiles').textContent).toContain(
        'Cofrade Mayor',
      );
    });

    it('suspender pide confirmación antes de enviar', async () => {
      const fixture = await crearFicha();
      const cambio = (fixture.componentInstance as unknown as ConParche<'cambioEstado'>)
        .cambioEstado;
      cambio.patchValue({ estado: 'SUSPENDIDA', motivo: 'Impago' });
      const formulario: HTMLFormElement = fixture.nativeElement.querySelectorAll('form')[0];

      formulario.dispatchEvent(new Event('submit'));
      await estable(fixture);
      backend.expectNone(`${API}/e1/estado`);
      expect(fixture.nativeElement.textContent).toContain(
        'Al suspenderla, ningún miembro podrá entrar.',
      );

      formulario.dispatchEvent(new Event('submit'));
      const peticion = backend.expectOne(`${API}/e1/estado`);
      expect(peticion.request.body).toEqual({
        estado: 'SUSPENDIDA',
        motivo: 'Impago',
        finPrueba: null,
      });
      peticion.flush({ ...FICHA, entidad: { ...FICHA.entidad, estado: 'SUSPENDIDA' } });
      await estable(fixture);
      expect(fixture.nativeElement.textContent).toContain('Estado cambiado.');
    });

    it('sin motivo no cambia el estado', async () => {
      const fixture = await crearFicha();
      fixture.nativeElement.querySelectorAll('form')[0].dispatchEvent(new Event('submit'));
      await estable(fixture);
      backend.expectNone(`${API}/e1/estado`);
    });
  });
});
