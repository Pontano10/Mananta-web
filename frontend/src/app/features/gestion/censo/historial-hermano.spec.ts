import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { FichaHermano } from './censo.service';
import { HistorialHermano, hoyMadrid } from './historial-hermano';

const HERMANOS = '/api/censo/hermanos';

// Datos inventados.
const ACTIVA: FichaHermano = {
  id: 'h-ana',
  numero: 7,
  nombre: 'Ana',
  apellido1: 'Pérez',
  apellido2: null,
  dni: null,
  fechaNacimiento: null,
  sexo: null,
  fechaAlta: '2020-01-01',
  estado: 'ACTIVO',
  email: null,
  telefono: null,
  direccion: null,
  codigoPostal: null,
  localidad: null,
  provincia: null,
  ibanFinal: null,
  observaciones: null,
  actualizado: '2026-12-15T10:00:00Z',
  acceso: {
    estado: 'SIN_ACCESO',
    membresiaId: null,
    invitacionId: null,
    email: null,
    perfiles: [],
    caduca: null,
  },
  fechaBaja: null,
  motivoBaja: null,
  antiguedad: { desde: '2020-01-01', anios: 6, meses: 11 },
  periodos: [
    {
      id: 'p1',
      fechaAlta: '2000-01-01',
      fechaBaja: '2010-01-01',
      motivoBaja: 'IMPAGO',
      observacionBaja: null,
    },
    { id: 'p2', fechaAlta: '2020-01-01', fechaBaja: null, motivoBaja: null, observacionBaja: null },
  ],
  categoria: null,
  pagador: null,
  dependientes: [],
  mandato: null,
  avisosCobro: [],
  supresion: null,
};

const DE_BAJA: FichaHermano = {
  ...ACTIVA,
  estado: 'BAJA',
  fechaBaja: '2024-01-01',
  motivoBaja: 'VOLUNTARIA',
  periodos: [
    {
      id: 'p2',
      fechaAlta: '2020-01-01',
      fechaBaja: '2024-01-01',
      motivoBaja: 'VOLUNTARIA',
      observacionBaja: null,
    },
  ],
};

interface Interna {
  empezar: (modo: object) => void;
  confirmar: () => Promise<void>;
  formulario: { patchValue: (v: object) => void };
  error: () => string | null;
}

describe('HistorialHermano', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideTranslateService({ lang: 'es' }),
        { provide: SesionService, useValue: { yo: signal(null), tienePermiso: () => true } },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  function abrir(ficha: FichaHermano, puedeEditar = true): ComponentFixture<HistorialHermano> {
    const f = TestBed.createComponent(HistorialHermano);
    f.componentRef.setInput('ficha', ficha);
    f.componentRef.setInput('puedeEditar', puedeEditar);
    f.detectChanges();
    return f;
  }

  const interna = (f: ComponentFixture<HistorialHermano>) =>
    f.componentInstance as unknown as Interna;
  const botones = (f: ComponentFixture<HistorialHermano>) =>
    Array.from(f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>).map(
      (b) => b.textContent?.trim(),
    );

  it('muestra la antigüedad y el historial, del periodo más reciente al más antiguo', () => {
    const f = abrir(ACTIVA);
    const texto: string = f.nativeElement.textContent;
    expect(texto).toContain('censo.historial.antiguedad');
    const periodos = f.nativeElement.querySelectorAll('.periodos li');
    expect(periodos).toHaveLength(2);
    expect(periodos[0].textContent).toContain('censo.historial.sigue');
    expect(periodos[1].textContent).toContain('censo.historial.baja_el');
  });

  it('al dar de baja a un pagador avisa de quiénes dependen de él y de su mandato', () => {
    const f = abrir({
      ...ACTIVA,
      dependientes: [
        {
          id: 'h-hijo',
          numero: 9,
          nombre: 'Hijo',
          apellido1: 'Pérez',
          apellido2: null,
          estado: 'ACTIVO',
        },
      ],
      mandato: {
        id: 'm1',
        referencia: 'H000007-01',
        fechaFirma: '2024-01-01',
        tipo: 'CORE',
        estado: 'VIGENTE',
        fechaUltimoCobro: null,
        fechaCancelacion: null,
        motivoCancelacion: null,
        observacion: null,
        editable: true,
      },
    });
    interna(f).empezar({ tipo: 'baja' });
    f.detectChanges();
    const texto: string = f.nativeElement.textContent;
    expect(texto).toContain('censo.historial.aviso_baja_pagador');
    expect(texto).toContain('Pérez, Hijo');
    expect(texto).toContain('censo.historial.aviso_baja_mandato');
  });

  it('dar de baja propone hoy, exige el motivo y envía la baja', async () => {
    const f = abrir(ACTIVA);
    const cambiada = vi.fn();
    f.componentInstance.cambiada.subscribe(cambiada);
    interna(f).empezar({ tipo: 'baja' });
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('censo.historial.aviso_baja');

    await interna(f).confirmar();
    expect(interna(f).error()).toBe('censo.historial.revisar');
    backend.expectNone(`${HERMANOS}/h-ana/baja`);

    interna(f).formulario.patchValue({ motivo: 'VOLUNTARIA', observacion: ' Se muda ' });
    const hecho = interna(f).confirmar();
    const peticion = backend.expectOne(`${HERMANOS}/h-ana/baja`);
    expect(peticion.request.body).toEqual({
      fecha: hoyMadrid(),
      motivo: 'VOLUNTARIA',
      observacion: 'Se muda',
    });
    peticion.flush(DE_BAJA);
    await hecho;
    expect(cambiada).toHaveBeenCalledWith(DE_BAJA);
  });

  it('de baja ofrece el reingreso, salvo tras un fallecimiento', () => {
    expect(botones(abrir(DE_BAJA))).toContain('censo.historial.reingresar');
    expect(botones(abrir({ ...DE_BAJA, motivoBaja: 'FALLECIMIENTO' }))).not.toContain(
      'censo.historial.reingresar',
    );
  });

  it('el reingreso envía la fecha elegida', async () => {
    const f = abrir(DE_BAJA);
    interna(f).empezar({ tipo: 'reingreso' });
    interna(f).formulario.patchValue({ fechaAlta: '2025-02-02' });
    const hecho = interna(f).confirmar();
    const peticion = backend.expectOne(`${HERMANOS}/h-ana/reingreso`);
    expect(peticion.request.body).toEqual({ fecha: '2025-02-02' });
    peticion.flush(ACTIVA);
    await hecho;
  });

  it('corregir un periodo cerrado envía sus fechas y su motivo', async () => {
    const f = abrir(ACTIVA);
    interna(f).empezar({ tipo: 'corregir', periodo: ACTIVA.periodos[0] });
    interna(f).formulario.patchValue({ fechaBaja: '2011-01-01' });
    const hecho = interna(f).confirmar();
    const peticion = backend.expectOne(`${HERMANOS}/h-ana/periodos/p1`);
    expect(peticion.request.method).toBe('PUT');
    expect(peticion.request.body).toEqual({
      fechaAlta: '2000-01-01',
      fechaBaja: '2011-01-01',
      motivoBaja: 'IMPAGO',
      observacionBaja: null,
    });
    peticion.flush(ACTIVA);
    await hecho;
  });

  it('un error del servidor se muestra y no cierra el panel', async () => {
    const f = abrir(ACTIVA);
    interna(f).empezar({ tipo: 'borrar', periodo: ACTIVA.periodos[0] });
    const hecho = interna(f).confirmar();
    backend
      .expectOne(`${HERMANOS}/h-ana/periodos/p1`)
      .flush(
        { error: 'validacion', campos: [{ campo: 'periodos', mensaje: 'Tiene que quedar uno.' }] },
        { status: 422, statusText: 'Unprocessable' },
      );
    await hecho;
    f.detectChanges();
    expect(f.nativeElement.querySelector('[role="alert"]').textContent).toContain(
      'Tiene que quedar uno.',
    );
    expect(f.nativeElement.querySelector('form.panel')).not.toBeNull();
  });

  it('sin permiso de edición solo se consulta', () => {
    const f = abrir(ACTIVA, false);
    expect(botones(f)).toEqual([]);
  });
});
