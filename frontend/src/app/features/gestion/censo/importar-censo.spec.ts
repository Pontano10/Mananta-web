import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { ImportarCensoPagina, TAMANO_MAXIMO } from './importar-censo';
import { InformeImportacion } from './importacion.service';

const VALIDAR = '/api/censo/importacion/validacion';
const IMPORTAR = '/api/censo/importacion';

// Datos inventados.
const VALIDO: InformeImportacion = {
  huella: 'b'.repeat(64),
  filas: 3,
  nuevas: 2,
  omitidas: 1,
  conErrores: 0,
  errores: [],
  vistaPrevia: [
    { fila: 2, numero: 10, nombre: 'Ana Ruiz', resultado: 'NUEVA' },
    { fila: 3, numero: 1, nombre: 'Luis Pérez', resultado: 'YA_EN_CENSO' },
    { fila: 4, numero: 11, nombre: 'Eva Gil', resultado: 'NUEVA' },
  ],
};
const CON_ERRORES: InformeImportacion = {
  ...VALIDO,
  nuevas: 1,
  conErrores: 1,
  errores: [
    { fila: 4, columna: 'fechaNacimiento', codigo: 'formato_fecha' },
    { fila: 4, columna: null, codigo: 'repetida_en_fichero' },
  ],
};

interface Interna {
  elegir: (evento: Event) => Promise<void>;
  pedirConfirmacion: () => void;
  importar: () => Promise<void>;
}

describe('ImportarCensoPagina', () => {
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

  const interna = (f: ComponentFixture<ImportarCensoPagina>) =>
    f.componentInstance as unknown as Interna;

  function evento(fichero: File): Event {
    const input = document.createElement('input');
    Object.defineProperty(input, 'files', { value: [fichero] });
    return { target: input } as unknown as Event;
  }

  async function elegirYValidar(informe: InformeImportacion) {
    const f = TestBed.createComponent(ImportarCensoPagina);
    f.detectChanges();
    const fichero = new File(['Nombre;Primer apellido\nAna;Ruiz\n'], 'censo.csv', {
      type: 'text/csv',
    });
    const espera = interna(f).elegir(evento(fichero));
    const peticion = backend.expectOne(VALIDAR);
    expect(peticion.request.method).toBe('POST');
    expect((peticion.request.body as FormData).get('fichero')).toBeInstanceOf(File);
    peticion.flush(informe);
    await espera;
    f.detectChanges();
    return f;
  }

  it('valida al elegir el fichero y enseña las altas antes de importar', async () => {
    const f = await elegirYValidar(VALIDO);
    const texto: string = f.nativeElement.textContent;
    expect(texto).toContain('censo.importar.resumen');
    const filas = f.nativeElement.querySelectorAll('tbody tr');
    expect(filas).toHaveLength(2);
    expect(filas[0].textContent).toContain('Ana Ruiz');
    expect(f.nativeElement.querySelector('.acciones button').textContent).toContain(
      'censo.importar.boton',
    );
  });

  it('con errores no deja importar y explica fila, columna y motivo', async () => {
    const f = await elegirYValidar(CON_ERRORES);
    const filas = f.nativeElement.querySelectorAll('tbody tr');
    expect(filas).toHaveLength(2);
    expect(filas[0].textContent).toContain('4');
    expect(filas[0].textContent).toContain('censo.importar.columnas.fechaNacimiento');
    expect(filas[0].textContent).toContain('censo.importar.errores.formato_fecha');
    expect(filas[1].textContent).toContain('—');
    expect(f.nativeElement.querySelector('.acciones')).toBeNull();
  });

  it('importa tras confirmar, enviando la huella de la validación', async () => {
    const f = await elegirYValidar(VALIDO);
    interna(f).pedirConfirmacion();
    f.detectChanges();
    expect(f.nativeElement.querySelector('[role="group"]')).not.toBeNull();
    const espera = interna(f).importar();
    const peticion = backend.expectOne(IMPORTAR);
    expect((peticion.request.body as FormData).get('huella')).toBe(VALIDO.huella);
    peticion.flush({ creados: 2, omitidos: 1 });
    await espera;
    f.detectChanges();
    expect(f.nativeElement.querySelector('.ok').textContent).toContain('censo.importar.hecho');
    expect(f.nativeElement.querySelector('.informe')).toBeNull();
  });

  it('si al importar aparecen errores, enseña el informe nuevo', async () => {
    const f = await elegirYValidar(VALIDO);
    const espera = interna(f).importar();
    backend
      .expectOne(IMPORTAR)
      .flush(
        { error: 'importacion_con_errores', informe: CON_ERRORES },
        { status: 422, statusText: 'Unprocessable Content' },
      );
    await espera;
    f.detectChanges();
    expect(f.nativeElement.querySelector('[role="alert"]').textContent).toContain(
      'errores.importacion_con_errores',
    );
    expect(f.nativeElement.textContent).toContain('censo.importar.errores.formato_fecha');
  });

  it('un fichero ilegible enseña el motivo que da el servidor', async () => {
    const f = TestBed.createComponent(ImportarCensoPagina);
    f.detectChanges();
    const espera = interna(f).elegir(evento(new File(['x'], 'censo.xlsx')));
    backend
      .expectOne(VALIDAR)
      .flush(
        { error: 'fichero_no_valido', detail: 'No se reconoce la columna «Mote».' },
        { status: 400, statusText: 'Bad Request' },
      );
    await espera;
    f.detectChanges();
    const alerta = f.nativeElement.querySelector('[role="alert"]').textContent;
    expect(alerta).toContain('errores.fichero_no_valido');
    expect(alerta).toContain('Mote');
  });

  it('no sube un fichero de más de 5 MB', async () => {
    const f = TestBed.createComponent(ImportarCensoPagina);
    f.detectChanges();
    const grande = new File(['x'], 'censo.xlsx');
    Object.defineProperty(grande, 'size', { value: TAMANO_MAXIMO + 1 });
    await interna(f).elegir(evento(grande));
    f.detectChanges();
    backend.expectNone(VALIDAR);
    expect(f.nativeElement.querySelector('[role="alert"]').textContent).toContain(
      'errores.fichero_demasiado_grande',
    );
  });
});
