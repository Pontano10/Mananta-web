import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { vi } from 'vitest';
import { erroresInterceptor } from '../../../core/api/interceptores';
import {
  CuotaEntidad,
  DetalleRemesaCobro,
  ImpagoEntidad,
  MandatosEntidad,
  VistaPreviaCobro,
  fechaCorta,
  nombreMes,
} from './cobros.service';
import { CuotasLista } from './cuotas-lista';
import { ImpagosLista } from './impagos-lista';
import { DomiciliacionEntidadBloque } from './domiciliacion-entidad';
import { NuevaRemesaCobroPagina } from './nueva-remesa';
import { RemesaCobroPagina } from './remesa-cobro';

const REMESAS = '/api/plataforma/cobros/remesas';

const VISTA: VistaPreviaCobro = {
  mes: '2027-01',
  fechaCobro: '2027-01-05',
  cargos: [
    {
      entidadId: 'a',
      entidad: 'Corporación A',
      secuencia: 'FRST',
      mandatoReferencia: 'MNT-A-01',
      ibanFinal: '6789',
      cuotas: [{ mes: '2027-01', importe: 25, plan: 'General', hermanos: 40, nueva: true }],
      importe: 25,
    },
    {
      entidadId: 'b',
      entidad: 'Cofradía B',
      secuencia: 'RCUR',
      mandatoReferencia: 'MNT-B-01',
      ibanFinal: '5416',
      cuotas: [
        { mes: '2026-12', importe: 30.1, plan: 'General', hermanos: 80, nueva: false },
        { mes: '2027-01', importe: 30.2, plan: 'General', hermanos: 80, nueva: true },
      ],
      importe: 60.3,
    },
  ],
  excluidas: [
    { entidadId: 'c', entidad: 'Nueva C', motivo: 'ANTES_DEL_PRIMER_MES', desde: '2027-02' },
  ],
  cuotas: 3,
  total: 85.3,
};

const DETALLE: DetalleRemesaCobro = {
  remesa: {
    id: 'r1',
    referencia: 'MAN-2027-0001',
    mes: '2027-01',
    fechaCobro: '2027-01-05',
    estado: 'CARGADA',
    adeudos: 1,
    cuotas: 1,
    total: 25,
    devueltos: 0,
    importeDevuelto: 0,
    creado: '2026-12-28T10:00:00Z',
  },
  descargada: '2026-12-28T10:01:00Z',
  cargada: '2027-01-05T10:00:00Z',
  anulada: null,
  motivoAnulacion: null,
  adeudos: [
    {
      id: 'ad1',
      entidadId: 'a',
      titular: 'Corporacion A',
      secuencia: 'FRST',
      mandatoReferencia: 'MNT-A-01',
      ibanFinal: '6789',
      concepto: 'Cuota Mananta Corporacion A 01/2027',
      importe: 25,
      meses: ['2027-01'],
      devueltoFecha: null,
      devueltoMotivo: null,
    },
  ],
};

const CUOTA: CuotaEntidad = {
  id: 'q1',
  entidadId: 'a',
  entidad: 'Corporación A',
  mes: '2027-01',
  importe: 25,
  plan: 'General',
  tramo: 1,
  hermanos: 40,
  estado: 'DEVUELTA',
  remesaReferencia: 'MAN-2027-0001',
  medioCobro: null,
  fechaCobro: null,
  motivo: 'AM04',
};

describe('Plataforma: cobro a las entidades (S39)', () => {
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
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
    vi.restoreAllMocks();
  });

  async function estable<T>(fixture: ComponentFixture<T>) {
    await new Promise((r) => setTimeout(r));
    await fixture.whenStable();
    fixture.detectChanges();
  }

  const texto = (f: ComponentFixture<unknown>) =>
    (f.nativeElement as HTMLElement).textContent ?? '';

  it('formatea meses y fechas en español', () => {
    expect(nombreMes('2027-01')).toBe('enero de 2027');
    expect(fechaCorta('2027-01-05')).toBe('05/01/2027');
    expect(fechaCorta(null)).toBe('');
  });

  describe('NuevaRemesaCobroPagina', () => {
    async function abrir() {
      const fixture = TestBed.createComponent(NuevaRemesaCobroPagina);
      fixture.detectChanges();
      backend.expectOne('/api/plataforma/cobros/configuracion').flush({
        mesSugerido: '2027-01',
        mesMaximo: '2027-01',
        fechaMinima: '2026-12-30',
        fechaSugerida: '2027-01-05',
        acreedorCompleto: true,
      });
      await estable(fixture);
      return fixture;
    }

    it('propone mes y fecha, muestra los cargos y las entidades que no entran', async () => {
      const fixture = await abrir();
      const pagina = fixture.componentInstance as unknown as { verVistaPrevia(): Promise<void> };
      void pagina.verVistaPrevia();
      const peticion = backend.expectOne(`${REMESAS}/vista-previa`);
      expect(peticion.request.body).toEqual({ mes: '2027-01', fechaCobro: '2027-01-05' });
      peticion.flush(VISTA);
      await estable(fixture);
      expect(texto(fixture)).toContain('Corporación A');
      expect(texto(fixture)).toContain('plataforma.cobros.terminada_en');
      expect(texto(fixture)).toContain('plataforma.cobros.exclusion.ANTES_DEL_PRIMER_MES');
      expect(texto(fixture)).not.toContain('ES79');
    });

    it('al desmarcar una entidad la excluye y manda el total de lo marcado', async () => {
      const fixture = await abrir();
      const pagina = fixture.componentInstance as unknown as {
        verVistaPrevia(): Promise<void>;
        alternar(entidad: string, incluida: boolean): void;
        generar(): Promise<void>;
      };
      void pagina.verVistaPrevia();
      backend.expectOne(`${REMESAS}/vista-previa`).flush(VISTA);
      await estable(fixture);
      const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      pagina.alternar('a', false);
      void pagina.generar();
      const peticion = backend.expectOne((r) => r.method === 'POST' && r.url === REMESAS);
      expect(peticion.request.body).toEqual({
        mes: '2027-01',
        fechaCobro: '2027-01-05',
        entidadesExcluidas: ['a'],
        totalEsperado: 60.3,
      });
      peticion.flush(DETALLE);
      await estable(fixture);
      expect(navegar).toHaveBeenCalledWith(['/plataforma/cobros/remesas', 'r1'], {
        state: { generada: true },
      });
    });

    it('si las cuotas cambiaron, avisa y pide ver otra vez la vista previa', async () => {
      const fixture = await abrir();
      const pagina = fixture.componentInstance as unknown as {
        verVistaPrevia(): Promise<void>;
        generar(): Promise<void>;
        vista(): VistaPreviaCobro | null;
        error(): string | null;
      };
      void pagina.verVistaPrevia();
      backend.expectOne(`${REMESAS}/vista-previa`).flush(VISTA);
      await estable(fixture);
      void pagina.generar();
      backend
        .expectOne((r) => r.method === 'POST' && r.url === REMESAS)
        .flush({ error: 'cuotas_cambiadas', status: 409 }, { status: 409, statusText: 'Conflict' });
      await estable(fixture);
      expect(pagina.error()).toBe('errores.cuotas_cambiadas');
      expect(pagina.vista()).toBeNull();
    });
  });

  describe('RemesaCobroPagina', () => {
    const GENERADA = {
      ...DETALLE,
      remesa: { ...DETALLE.remesa, estado: 'GENERADA' },
      cargada: null,
    };

    it('cargar y anular una descargada se confirman en la página, sin aviso del navegador (E9)', async () => {
      const nativo = vi.spyOn(window, 'confirm');
      const fixture = TestBed.createComponent(RemesaCobroPagina);
      fixture.componentRef.setInput('id', 'r1');
      fixture.detectChanges();
      backend.expectOne(`${REMESAS}/r1`).flush(GENERADA);
      await estable(fixture);
      const pagina = fixture.componentInstance as unknown as {
        pedirCarga(): void;
        cancelarCarga(): void;
        abrirAnulacion(): void;
        anular(): Promise<void>;
        anularDescargada(): Promise<void>;
        anulacion: { setValue(v: { motivo: string }): void };
      };

      pagina.pedirCarga();
      await estable(fixture);
      expect(texto(fixture)).toContain('plataforma.cobros.remesa.confirmar_cargar_si');
      pagina.cancelarCarga();
      await estable(fixture);
      expect(texto(fixture)).not.toContain('plataforma.cobros.remesa.confirmar_cargar_si');
      backend.expectNone(`${REMESAS}/r1/carga`);

      pagina.abrirAnulacion();
      pagina.anulacion.setValue({ motivo: 'Error' });
      void pagina.anular();
      const primera = backend.expectOne(`${REMESAS}/r1/anulacion`);
      expect(primera.request.body).toEqual({ motivo: 'Error', confirmado: false });
      primera.flush(
        { error: 'remesa_descargada', status: 409 },
        { status: 409, statusText: 'Conflict' },
      );
      await estable(fixture);
      expect(texto(fixture)).toContain('plataforma.cobros.remesa.confirmar_anular_descargada_si');

      void pagina.anularDescargada();
      const segunda = backend.expectOne(`${REMESAS}/r1/anulacion`);
      expect(segunda.request.body).toEqual({ motivo: 'Error', confirmado: true });
      segunda.flush({ ...GENERADA, remesa: { ...GENERADA.remesa, estado: 'ANULADA' } });
      await estable(fixture);
      expect(texto(fixture)).toContain('plataforma.cobros.remesa.anulada_ok');
      expect(nativo).not.toHaveBeenCalled();
    });

    it('marca un cargo como devuelto con motivo y fecha', async () => {
      const fixture = TestBed.createComponent(RemesaCobroPagina);
      fixture.componentRef.setInput('id', 'r1');
      fixture.detectChanges();
      backend.expectOne(`${REMESAS}/r1`).flush(DETALLE);
      await estable(fixture);
      expect(texto(fixture)).toContain('plataforma.cobros.terminada_en');
      expect(texto(fixture)).toContain('plataforma.cobros.remesa.marcar_devuelto');

      const pagina = fixture.componentInstance as unknown as {
        abrirDevolucion(a: unknown): void;
        devolver(a: unknown): Promise<void>;
        devolucion: { patchValue(v: object): void };
      };
      pagina.abrirDevolucion(DETALLE.adeudos[0]);
      pagina.devolucion.patchValue({ motivo: 'AM04', fecha: '2027-01-09' });
      void pagina.devolver(DETALLE.adeudos[0]);
      const peticion = backend.expectOne(`${REMESAS}/r1/adeudos/ad1/devolucion`);
      expect(peticion.request.body).toEqual({ motivo: 'AM04', fecha: '2027-01-09' });
      peticion.flush({
        ...DETALLE,
        remesa: { ...DETALLE.remesa, devueltos: 1, importeDevuelto: 25 },
        adeudos: [{ ...DETALLE.adeudos[0], devueltoFecha: '2027-01-09', devueltoMotivo: 'AM04' }],
      });
      await estable(fixture);
      expect(texto(fixture)).toContain('plataforma.cobros.remesa.devuelto_ok');
    });
  });

  describe('DomiciliacionEntidadBloque', () => {
    const SIN_MANDATO: MandatosEntidad = {
      vigente: null,
      historial: [],
      referenciaSugerida: 'MNT-CORP-A-01',
      titularSugerido: 'Corporacion A',
    };

    it('propone referencia y titular y registra el mandato', async () => {
      const fixture = TestBed.createComponent(DomiciliacionEntidadBloque);
      fixture.componentRef.setInput('entidad', 'a');
      fixture.detectChanges();
      backend.expectOne('/api/plataforma/entidades/a/mandatos').flush(SIN_MANDATO);
      backend
        .expectOne(
          (r) => r.url === '/api/plataforma/cobros/cuotas' && r.params.get('entidad') === 'a',
        )
        .flush({ elementos: [], total: 0, pagina: 0, tamano: 50 });
      await estable(fixture);

      const bloque = fixture.componentInstance as unknown as {
        alta: {
          getRawValue(): { titular: string; referencia: string };
          patchValue(v: object): void;
        };
        registrar(): Promise<void>;
      };
      expect(bloque.alta.getRawValue().referencia).toBe('MNT-CORP-A-01');
      expect(bloque.alta.getRawValue().titular).toBe('Corporacion A');
      bloque.alta.patchValue({ iban: ' ES7921000813610123456789 ', fechaFirma: '2026-12-01' });
      void bloque.registrar();
      const peticion = backend.expectOne(
        (r) => r.method === 'POST' && r.url === '/api/plataforma/entidades/a/mandatos',
      );
      expect(peticion.request.body).toEqual({
        titular: 'Corporacion A',
        iban: 'ES7921000813610123456789',
        referencia: 'MNT-CORP-A-01',
        fechaFirma: '2026-12-01',
      });
      peticion.flush({});
      await estable(fixture);
      const vigente = {
        id: 'm1',
        referencia: 'MNT-CORP-A-01',
        titular: 'Corporacion A',
        ibanFinal: '6789',
        fechaFirma: '2026-12-01',
        estado: 'VIGENTE',
        fechaUltimoCobro: null,
        caducado: false,
        motivoCancelacion: null,
        creado: '2026-12-21T10:00:00Z',
      };
      backend
        .expectOne((r) => r.method === 'GET' && r.url === '/api/plataforma/entidades/a/mandatos')
        .flush({ ...SIN_MANDATO, vigente, historial: [vigente] });
      await estable(fixture);
      expect(texto(fixture)).toContain('plataforma.cobros.cuenta_terminada');
      expect(texto(fixture)).toContain('plataforma.cobros.mandato.registrado');
    });
  });

  describe('CuotasLista', () => {
    it('una cuota devuelta se vuelve a cobrar tras confirmar', async () => {
      const fixture = TestBed.createComponent(CuotasLista);
      fixture.detectChanges();
      backend
        .expectOne((r) => r.url === '/api/plataforma/cobros/cuotas' && !r.params.has('entidad'))
        .flush({ elementos: [CUOTA], total: 1, pagina: 0, tamano: 50 });
      await estable(fixture);
      expect(texto(fixture)).toContain('tesoreria.devoluciones.motivos.AM04');

      const lista = fixture.componentInstance as unknown as {
        reintentar(c: CuotaEntidad): Promise<void>;
      };
      void lista.reintentar(CUOTA);
      backend
        .expectOne('/api/plataforma/cobros/cuotas/q1/reintento')
        .flush({ ...CUOTA, estado: 'PENDIENTE', motivo: null });
      await estable(fixture);
      expect(texto(fixture)).toContain('plataforma.cobros.cuotas.estados.PENDIENTE');
    });

    it('anular sin motivo no llama al servidor', async () => {
      const fixture = TestBed.createComponent(CuotasLista);
      fixture.detectChanges();
      backend
        .expectOne((r) => r.url === '/api/plataforma/cobros/cuotas')
        .flush({ elementos: [CUOTA], total: 1, pagina: 0, tamano: 50 });
      await estable(fixture);
      const lista = fixture.componentInstance as unknown as {
        abrir(c: CuotaEntidad, accion: string): void;
        confirmar(c: CuotaEntidad): Promise<void>;
        formulario: { controls: { motivo: { hasError(e: string): boolean; touched: boolean } } };
      };
      lista.abrir(CUOTA, 'anular');
      await lista.confirmar(CUOTA);
      // El error va en el propio campo (E9), no en un aviso general.
      expect(lista.formulario.controls.motivo.hasError('required')).toBe(true);
      expect(lista.formulario.controls.motivo.touched).toBe(true);
      backend.expectNone('/api/plataforma/cobros/cuotas/q1/anulacion');
    });

    it('volver a cobrar pide confirmación en la página y no en el navegador', async () => {
      const fixture = TestBed.createComponent(CuotasLista);
      fixture.detectChanges();
      backend
        .expectOne((r) => r.url === '/api/plataforma/cobros/cuotas')
        .flush({ elementos: [CUOTA], total: 1, pagina: 0, tamano: 50 });
      await estable(fixture);
      const nativo = vi.spyOn(window, 'confirm');
      const lista = fixture.componentInstance as unknown as {
        abrir(c: CuotaEntidad, accion: string): void;
        confirmar(c: CuotaEntidad): Promise<void>;
      };
      lista.abrir(CUOTA, 'reintentar');
      await estable(fixture);
      expect(texto(fixture)).toContain('plataforma.cobros.cuotas.pregunta_reintentar');
      expect(texto(fixture)).toContain('plataforma.cobros.cuotas.si_reintentar');
      void lista.confirmar(CUOTA);
      backend
        .expectOne('/api/plataforma/cobros/cuotas/q1/reintento')
        .flush({ ...CUOTA, estado: 'PENDIENTE', motivo: null });
      await estable(fixture);
      expect(nativo).not.toHaveBeenCalled();
    });
  });

  describe('ImpagosLista (S40)', () => {
    const IMPAGO: ImpagoEntidad = {
      id: 'i1',
      entidadId: 'a',
      entidad: 'Corporación A',
      estadoEntidad: 'ACTIVA',
      inicio: '2027-01-08',
      dias: 5,
      cuotas: 1,
      importe: 25,
      limite: '2027-02-07',
      soloLectura: null,
      suspendida: null,
      avisos: 1,
      ultimoAviso: '2027-01-08',
    };

    async function crear(): Promise<ComponentFixture<ImpagosLista>> {
      const fixture = TestBed.createComponent(ImpagosLista);
      fixture.detectChanges();
      backend
        .expectOne('/api/plataforma/impagos/configuracion')
        .flush({ diasGracia: 30, diasAviso: 7 });
      backend.expectOne('/api/plataforma/impagos').flush([IMPAGO]);
      await estable(fixture);
      return fixture;
    }

    it('muestra el impago con la fecha prevista de solo lectura y suspende tras confirmar', async () => {
      const fixture = await crear();
      expect(texto(fixture)).toContain('Corporación A');
      expect(texto(fixture)).toContain('plataforma.cobros.impagos.limite');
      const lista = fixture.componentInstance as unknown as {
        abrir(i: ImpagoEntidad): void;
        suspender(i: ImpagoEntidad): Promise<void>;
        suspension: { setValue(v: { motivo: string }): void };
      };
      lista.abrir(IMPAGO);
      lista.suspension.setValue({ motivo: 'Sin respuesta' });
      void lista.suspender(IMPAGO);
      const peticion = backend.expectOne('/api/plataforma/impagos/i1/suspension');
      expect(peticion.request.body).toEqual({ motivo: 'Sin respuesta' });
      peticion.flush({
        ...IMPAGO,
        estadoEntidad: 'SUSPENDIDA',
        suspendida: '2027-01-13T10:00:00Z',
      });
      await estable(fixture);
      expect(texto(fixture)).toContain('plataforma.cobros.impagos.estados.SUSPENDIDA');
      expect(texto(fixture)).toContain('plataforma.cobros.impagos.suspendida_ok');
    });

    it('sin motivo no suspende y el error va en el campo', async () => {
      const fixture = await crear();
      const lista = fixture.componentInstance as unknown as {
        abrir(i: ImpagoEntidad): void;
        suspender(i: ImpagoEntidad): Promise<void>;
        suspension: { controls: { motivo: { hasError(e: string): boolean } } };
      };
      lista.abrir(IMPAGO);
      await estable(fixture);
      // La pregunta con el nombre de la entidad está en el formulario: no hay un segundo aviso del navegador.
      expect(texto(fixture)).toContain('plataforma.cobros.impagos.confirmar_suspension');
      await lista.suspender(IMPAGO);
      expect(lista.suspension.controls.motivo.hasError('required')).toBe(true);
      backend.expectNone('/api/plataforma/impagos/i1/suspension');
    });

    it('guarda los días y rechaza valores fuera de rango sin llamar al servidor', async () => {
      const fixture = await crear();
      const lista = fixture.componentInstance as unknown as {
        configuracion: { setValue(v: { diasGracia: number; diasAviso: number }): void };
        guardarConfiguracion(): Promise<void>;
        error(): string | null;
      };
      lista.configuracion.setValue({ diasGracia: 0, diasAviso: 7 });
      await lista.guardarConfiguracion();
      expect(lista.error()).toBe('plataforma.cobros.impagos.dias_invalidos');

      lista.configuracion.setValue({ diasGracia: 45, diasAviso: 0 });
      void lista.guardarConfiguracion();
      const put = backend.expectOne(
        (r) => r.method === 'PUT' && r.url === '/api/plataforma/impagos/configuracion',
      );
      expect(put.request.body).toEqual({ diasGracia: 45, diasAviso: 0 });
      put.flush({ diasGracia: 45, diasAviso: 0 });
      await estable(fixture);
      backend.expectOne('/api/plataforma/impagos').flush([]);
      await estable(fixture);
      expect(texto(fixture)).toContain('plataforma.cobros.impagos.vacio');
    });
  });
});
