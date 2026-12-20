import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../core/api/interceptores';
import { SesionService } from '../../core/sesion/sesion.service';
import { DependientePagina } from './dependiente';
import { MisDatosPagina } from './mis-datos';
import { PortalInicioPagina } from './portal-inicio';
import { InicioPortal, MisDatos, PortalService, fechaCorta, nombrePersona } from './portal.service';
import { SolicitudCambioPagina } from './solicitud-cambio';

// Datos inventados.
const YO = { id: 'h-1', numero: 7, nombre: 'Ana', apellido1: 'Pérez', apellido2: null };
const HIJA = { id: 'h-2', numero: 8, nombre: 'Lucía', apellido1: 'Pérez', apellido2: 'Gil' };
const MIS_DATOS: MisDatos = {
  numero: 7,
  nombre: 'Ana',
  apellido1: 'Pérez',
  apellido2: null,
  dniFinal: '678Z',
  fechaNacimiento: '1980-02-03',
  fechaAlta: '2000-01-01',
  antiguedad: { desde: '2000-01-01', anios: 26, meses: 11 },
  categoria: 'Adulto',
  email: 'ana@ejemplo.test',
  telefono: '600000000',
  direccion: 'Calle Mayor 1',
  codigoPostal: '14500',
  localidad: 'Puente Genil',
  provincia: 'Córdoba',
  ibanFinal: '1332',
  mandatoVigente: true,
  pagador: null,
};

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

describe('Portal del hermano', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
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
            tienePermiso: () => false,
            moduloActivo: () => false,
            recargar: () => Promise.resolve(),
          },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  describe('PortalService', () => {
    it('no manda nunca un id de hermano para pedir mis datos', async () => {
      const servicio = TestBed.inject(PortalService);
      const espera = servicio.misDatos();
      const peticion = backend.expectOne('/api/portal/mis-datos');
      expect(peticion.request.params.keys()).toEqual([]);
      peticion.flush(MIS_DATOS);
      expect((await espera).dniFinal).toBe('678Z');
    });

    it('sin solicitud (204) devuelve null', async () => {
      const espera = TestBed.inject(PortalService).solicitud();
      backend
        .expectOne('/api/portal/solicitud')
        .flush(null, { status: 204, statusText: 'No Content' });
      expect(await espera).toBeNull();
    });

    it('formatea nombres y fechas', () => {
      expect(nombrePersona(HIJA)).toBe('Lucía Pérez Gil');
      expect(nombrePersona(YO)).toBe('Ana Pérez');
      expect(fechaCorta('2024-03-01')).toBe('01/03/2024');
      expect(fechaCorta(null)).toBe('');
    });
  });

  describe('Inicio', () => {
    const ANUNCIOS = ['a-1', 'a-2', 'a-3', 'a-4'].map((id) => ({
      id,
      titulo: `Anuncio ${id}`,
      extracto: 'Texto',
      publicadoEn: '2026-12-15T10:00:00Z',
      caducaEl: null,
      adjuntos: 0,
    }));

    async function abrir(
      inicio: InicioPortal,
      anuncios: unknown[] | 'error' = [],
      eventos: unknown[] = [],
      documentos: unknown[] = [],
      convocatorias: object = { proximas: [], pasadas: [] },
      recibos: object | 'error' = { pendientes: 0, importePendiente: 0 },
    ): Promise<ComponentFixture<PortalInicioPagina>> {
      const f = TestBed.createComponent(PortalInicioPagina);
      f.detectChanges();
      backend.expectOne('/api/portal/inicio').flush(inicio);
      const tablon = backend.expectOne((r) => r.url === '/api/portal/tablon');
      if (anuncios === 'error') {
        tablon.flush({ error: 'error_interno' }, { status: 500, statusText: 'Error' });
      } else {
        tablon.flush({ elementos: anuncios, pagina: 0, tamano: 20, total: anuncios.length });
      }
      backend.expectOne('/api/portal/calendario/proximos').flush(eventos);
      backend.expectOne('/api/portal/documentos/recientes').flush(documentos);
      backend.expectOne('/api/portal/convocatorias').flush(convocatorias);
      const resumen = backend.expectOne('/api/portal/recibos/resumen');
      if (recibos === 'error') {
        resumen.flush({ error: 'sin_ficha' }, { status: 404, statusText: 'Not Found' });
      } else {
        resumen.flush(recibos);
      }
      await esperar(f);
      return f;
    }

    it('muestra lo pendiente de mis recibos y enlaza a ellos', async () => {
      const f = await abrir(
        { ficha: YO, pagador: null, dependientes: [], solicitud: null },
        [],
        [],
        [],
        { proximas: [], pasadas: [] },
        { pendientes: 2, importePendiente: 35.5 },
      );
      const texto = f.nativeElement.textContent as string;
      expect(texto).toContain('portal.recibos.titulo');
      expect(texto).toContain('portal.recibos.resumen');
      const enlaces = Array.from(f.nativeElement.querySelectorAll('a')).map((a) =>
        (a as HTMLAnchorElement).getAttribute('href'),
      );
      expect(enlaces).toContain('/portal/recibos');
    });

    it('al día dice que no hay nada pendiente y sin resumen no muestra la tarjeta', async () => {
      const f = await abrir({ ficha: YO, pagador: null, dependientes: [], solicitud: null });
      expect(f.nativeElement.textContent).toContain('portal.recibos.al_dia');
      f.destroy();
      const g = await abrir(
        { ficha: YO, pagador: null, dependientes: [], solicitud: null },
        [],
        [],
        [],
        { proximas: [], pasadas: [] },
        'error',
      );
      expect(g.nativeElement.textContent).not.toContain('portal.recibos.titulo');
    });

    it('muestra los próximos eventos y enlaza al calendario', async () => {
      const f = await abrir(
        { ficha: YO, pagador: null, dependientes: [], solicitud: null },
        [],
        [
          {
            id: 'e-1',
            titulo: 'Convivencia',
            tipoActo: null,
            inicio: '2030-03-14T23:00:00Z',
            fin: '2030-03-15T23:00:00Z',
            todoElDia: true,
            fechaInicio: '2030-03-15',
            horaInicio: null,
            fechaFin: '2030-03-15',
            horaFin: null,
            lugar: null,
            descripcion: null,
            visibilidad: 'TODOS',
            cancelado: false,
          },
        ],
      );
      const tarjeta = f.nativeElement.querySelector('.proximos') as HTMLElement;
      expect(tarjeta.textContent).toContain('Convivencia');
      expect(tarjeta.textContent).toContain('calendario.todo_el_dia');
      expect(tarjeta.querySelector('a')?.getAttribute('href')).toBe('/portal/calendario/e-1');
    });

    it('muestra los documentos recientes y enlaza a la biblioteca', async () => {
      const f = await abrir(
        { ficha: YO, pagador: null, dependientes: [], solicitud: null },
        [],
        [],
        [
          {
            id: 'd-1',
            titulo: 'Estatutos',
            descripcion: null,
            carpetaId: null,
            nombre: 'estatutos.pdf',
            tipoMime: 'application/pdf',
            tamano: 2048,
            version: 1,
            actualizado: '2026-12-15T10:00:00Z',
          },
        ],
      );
      const tarjeta = f.nativeElement.querySelector('.recientes') as HTMLElement;
      expect(tarjeta.textContent).toContain('Estatutos');
      const enlaces = Array.from(tarjeta.querySelectorAll('a')).map((a) => a.getAttribute('href'));
      expect(enlaces).toContain('/portal/documentos?buscar=Estatutos');
      expect(enlaces).toContain('/portal/documentos');
    });

    it('muestra los tres últimos anuncios y enlaza al tablón', async () => {
      const f = await abrir(
        { ficha: YO, pagador: null, dependientes: [], solicitud: null },
        ANUNCIOS,
      );
      const enlaces = Array.from(
        f.nativeElement.querySelectorAll('a') as NodeListOf<HTMLAnchorElement>,
      ).map((a) => a.getAttribute('href'));
      expect(enlaces).toContain('/portal/tablon/a-1');
      expect(enlaces).toContain('/portal/tablon/a-3');
      expect(enlaces).not.toContain('/portal/tablon/a-4');
      expect(enlaces).toContain('/portal/tablon');
    });

    it('muestra mis próximas convocatorias y enlaza a ellas', async () => {
      const f = await abrir(
        { ficha: YO, pagador: null, dependientes: [], solicitud: null },
        [],
        [],
        [],
        {
          proximas: [
            {
              id: 'c-1',
              titulo: 'Junta ordinaria',
              tipoActo: 'Junta ordinaria',
              fecha: '2030-03-15',
              horaPrimera: '20:00',
              horaSegunda: '20:30',
              primera: '2030-03-15T19:00:00Z',
              lugar: null,
              observaciones: null,
              puntos: [],
              estado: 'CONVOCADA',
              miConfirmacion: null,
              puedeConfirmar: true,
            },
          ],
          pasadas: [],
        },
      );
      const enlaces = Array.from(
        f.nativeElement.querySelectorAll('a') as NodeListOf<HTMLAnchorElement>,
      ).map((a) => a.getAttribute('href'));
      expect(f.nativeElement.textContent).toContain('Junta ordinaria');
      expect(enlaces).toContain('/portal/convocatorias/c-1');
      expect(enlaces).toContain('/portal/convocatorias');
    });

    it('si nunca me han convocado no muestra la tarjeta de convocatorias', async () => {
      const f = await abrir({ ficha: YO, pagador: null, dependientes: [], solicitud: null });
      expect(f.nativeElement.textContent).not.toContain('portal.convocatorias.proximas');
    });

    it('si el tablón falla, el resto del inicio se ve igual', async () => {
      const f = await abrir(
        { ficha: YO, pagador: null, dependientes: [], solicitud: null },
        'error',
      );
      expect(f.nativeElement.textContent).toContain('portal.saludo');
      expect(f.nativeElement.textContent).not.toContain('portal.tablon.ultimos');
    });

    it('saluda y enlaza a mis datos, a mi familia y a la solicitud', async () => {
      const f = await abrir({ ficha: YO, pagador: null, dependientes: [HIJA], solicitud: null });
      const texto = f.nativeElement.textContent as string;
      expect(texto).toContain('portal.saludo');
      const enlaces = Array.from(
        f.nativeElement.querySelectorAll('a') as NodeListOf<HTMLAnchorElement>,
      ).map((a) => a.getAttribute('href'));
      expect(enlaces).toContain('/portal/mis-datos');
      expect(enlaces).toContain('/portal/familia/h-2');
      expect(enlaces).toContain('/portal/solicitud');
    });

    it('sin dependientes no muestra «Mi familia»', async () => {
      const f = await abrir({ ficha: YO, pagador: HIJA, dependientes: [], solicitud: null });
      expect(f.nativeElement.textContent).not.toContain('portal.familia.titulo');
      expect(f.nativeElement.textContent).toContain('portal.inicio.pagador');
    });

    it('sin ficha vinculada explica qué hacer y solo muestra anuncios, eventos y documentos', async () => {
      const f = await abrir({ ficha: null, pagador: null, dependientes: [], solicitud: null });
      expect(f.nativeElement.textContent).toContain('portal.sin_ficha');
      const tarjetas = f.nativeElement.querySelectorAll('.tarjeta');
      expect(tarjetas.length).toBe(3);
      expect(tarjetas[2].textContent).toContain('portal.documentos.sin_recientes');
      expect(tarjetas[0].textContent).toContain('portal.tablon.sin_anuncios');
      expect(tarjetas[1].textContent).toContain('portal.calendario.sin_proximos');
    });

    it('muestra el motivo de una solicitud rechazada', async () => {
      const f = await abrir({
        ficha: YO,
        pagador: null,
        dependientes: [],
        solicitud: {
          id: 's-1',
          estado: 'RECHAZADA',
          campos: ['telefono'],
          comentario: null,
          creadaEn: '2026-12-01T10:00:00Z',
          resueltaEn: '2026-12-02T10:00:00Z',
          motivoRechazo: 'Trae el DNI',
        },
      });
      expect(f.nativeElement.textContent).toContain('portal.solicitud.estado_RECHAZADA');
      expect(f.nativeElement.textContent).toContain('portal.solicitud.motivo');
    });
  });

  describe('Mis datos', () => {
    it('muestra DNI y cuenta solo con sus últimos caracteres', async () => {
      const f = TestBed.createComponent(MisDatosPagina);
      f.detectChanges();
      backend.expectOne('/api/portal/mis-datos').flush(MIS_DATOS);
      await esperar(f);
      const texto = f.nativeElement.textContent as string;
      expect(texto).toContain('portal.mis_datos.acaba_en');
      expect(texto).toContain('Calle Mayor 1, 14500 Puente Genil, Córdoba');
      expect(texto).toContain('portal.mis_datos.con_mandato');
    });

    it('sin ficha lo explica en lugar de dar un error', async () => {
      const f = TestBed.createComponent(MisDatosPagina);
      f.detectChanges();
      backend
        .expectOne('/api/portal/mis-datos')
        .flush({ error: 'sin_ficha', status: 404 }, { status: 404, statusText: 'Not Found' });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('portal.sin_ficha');
    });
  });

  describe('Dependiente', () => {
    it('uno que no es mío se muestra como no encontrado', async () => {
      const f = TestBed.createComponent(DependientePagina);
      f.componentRef.setInput('id', 'h-9');
      f.detectChanges();
      backend
        .expectOne('/api/portal/familia/h-9')
        .flush({ error: 'no_encontrado', status: 404 }, { status: 404, statusText: 'Not Found' });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('portal.familia.no_encontrado');
    });
  });

  describe('Solicitud de cambio', () => {
    async function abrir(): Promise<ComponentFixture<SolicitudCambioPagina>> {
      const f = TestBed.createComponent(SolicitudCambioPagina);
      f.detectChanges();
      backend.expectOne('/api/portal/mis-datos').flush(MIS_DATOS);
      backend
        .expectOne('/api/portal/solicitud')
        .flush(null, { status: 204, statusText: 'No Content' });
      await esperar(f);
      return f;
    }

    type Interna = {
      formulario: { patchValue: (v: object) => void };
      enviar: () => Promise<void>;
      error: () => string | null;
    };

    it('envía solo lo que cambia y un campo vaciado como «quitar»', async () => {
      const f = await abrir();
      const interna = f.componentInstance as unknown as Interna;
      interna.formulario.patchValue({
        telefono: '611222333',
        provincia: '',
        comentario: ' Tilde ',
      });
      const envio = interna.enviar();
      const peticion = backend.expectOne('/api/portal/solicitud');
      expect(peticion.request.method).toBe('POST');
      expect(peticion.request.body).toEqual({
        telefono: '611222333',
        provincia: '',
        comentario: 'Tilde',
      });
      peticion.flush({
        id: 's-1',
        estado: 'PENDIENTE',
        campos: ['telefono', 'provincia'],
        comentario: 'Tilde',
        creadaEn: '2026-12-15T10:00:00Z',
        resueltaEn: null,
        motivoRechazo: null,
      });
      await envio;
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('portal.solicitud.enviada');
      expect(f.nativeElement.querySelector('form')).toBeNull();
    });

    it('sin cambios ni comentario no envía nada', async () => {
      const f = await abrir();
      const interna = f.componentInstance as unknown as Interna;
      await interna.enviar();
      expect(interna.error()).toBe('portal.solicitud.sin_cambios');
    });

    it('con una pendiente se puede anular tras confirmar', async () => {
      const f = TestBed.createComponent(SolicitudCambioPagina);
      f.detectChanges();
      backend.expectOne('/api/portal/mis-datos').flush(MIS_DATOS);
      backend.expectOne('/api/portal/solicitud').flush({
        id: 's-1',
        estado: 'PENDIENTE',
        campos: ['telefono'],
        comentario: null,
        creadaEn: '2026-12-15T10:00:00Z',
        resueltaEn: null,
        motivoRechazo: null,
      });
      await esperar(f);
      expect(f.nativeElement.querySelector('form')).toBeNull();
      const botones = () =>
        Array.from(f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>);
      botones()
        .find((b) => b.textContent?.includes('portal.solicitud.anular'))!
        .click();
      f.detectChanges();
      botones()
        .find((b) => b.textContent?.includes('portal.solicitud.si_anular'))!
        .click();
      const borrar = backend.expectOne('/api/portal/solicitud/s-1');
      expect(borrar.request.method).toBe('DELETE');
      borrar.flush(null, { status: 204, statusText: 'No Content' });
      await new Promise((r) => setTimeout(r));
      backend.expectOne('/api/portal/solicitud').flush({
        id: 's-1',
        estado: 'ANULADA',
        campos: ['telefono'],
        comentario: null,
        creadaEn: '2026-12-15T10:00:00Z',
        resueltaEn: '2026-12-15T11:00:00Z',
        motivoRechazo: null,
      });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('portal.solicitud.anulada');
      expect(f.nativeElement.querySelector('form')).not.toBeNull();
    });
  });
});
