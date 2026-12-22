import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { CertificadosDonativosPagina } from './certificados';
import { DonantesPagina } from './donantes';
import { DonativosPagina, aniosRecientes } from './donativos';
import {
  ConfiguracionDonativos,
  Donante,
  Donativo,
  ResumenCertificados,
} from './donativos.service';

const API = '/api/donativos';

function donante(cambios: Partial<Donante> = {}): Donante {
  return {
    id: 'd1',
    hermanoId: null,
    naturaleza: 'FISICA',
    nombre: 'Luis',
    apellido1: 'Gómez',
    apellido2: null,
    nombreCompleto: 'Luis Gómez',
    nif: '*****321X',
    domicilio: null,
    codigoPostal: null,
    localidad: null,
    correo: null,
    nota: null,
    archivado: false,
    donativos: 0,
    version: 0,
    ...cambios,
  };
}

function donativo(cambios: Partial<Donativo> = {}): Donativo {
  return {
    id: 'x1',
    donanteId: 'd1',
    donante: 'Luis Gómez',
    fecha: '2026-03-01',
    tipo: 'DINERARIO',
    importe: 50,
    medio: 'EFECTIVO',
    enLibro: true,
    descripcion: null,
    documento: null,
    concepto: null,
    estado: 'VIGENTE',
    motivo: null,
    anulado: null,
    ...cambios,
  };
}

function configuracion(cambios: Partial<ConfiguracionDonativos> = {}): ConfiguracionDonativos {
  return {
    regimen: null,
    destino: 'sus fines propios',
    localidadFirma: null,
    firmanteNombre: null,
    firmanteCargo: null,
    contactoNombre: null,
    contactoTelefono: null,
    cifEntidad: true,
    completa: false,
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

describe('Ayudas de donativos (S41)', () => {
  it('ofrece el año actual y los cinco anteriores', () => {
    expect(aniosRecientes('2026-12-22')).toEqual([2026, 2025, 2024, 2023, 2022, 2021]);
  });
});

describe('Donativos (S41)', () => {
  let backend: HttpTestingController;
  let permisos: string[];
  const anio = aniosRecientes()[0];

  beforeEach(() => {
    permisos = ['DONATIVOS:EDITAR'];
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

  function pedirDonativos(elementos: Donativo[], importeVigente = 0): void {
    backend
      .expectOne((r) => r.url === `${API}/donativos` && r.params.get('anio') === String(anio))
      .flush({ elementos, pagina: 0, tamano: 50, total: elementos.length, importeVigente });
  }

  it('registra un donativo en dinero eligiendo el donante y avisa del apunte en el libro', async () => {
    const f = TestBed.createComponent(DonativosPagina);
    f.detectChanges();
    pedirDonativos([]);
    await esperar(f);
    expect(texto(f)).toContain('donativos.registro.vacio');

    boton(f, 'donativos.registro.nuevo')!.click();
    await esperar(f);
    // Sin donante no se envía.
    escribir(f, 'input[formcontrolname="importe"]', '50');
    await esperar(f);
    boton(f, 'donativos.registro.registrar')!.click();
    await esperar(f);
    backend.expectNone(`${API}/donativos`);
    expect(texto(f)).toContain('donativos.registro.falta_donante');

    escribir(f, '#don-buscar', 'Luis');
    await esperar(f);
    boton(f, 'donativos.registro.buscar')!.click();
    backend
      .expectOne((r) => r.url === `${API}/donantes` && r.params.get('texto') === 'Luis')
      .flush({ elementos: [donante()], pagina: 0, tamano: 50, total: 1 });
    await esperar(f);
    boton(f, 'donativos.registro.elegir')!.click();
    await esperar(f);
    escribir(f, 'input[formcontrolname="importe"]', '12,50');
    escribir(f, '#don-medio', 'TRANSFERENCIA');
    await esperar(f);
    boton(f, 'donativos.registro.registrar')!.click();
    const post = backend.expectOne((r) => r.url === `${API}/donativos` && r.method === 'POST');
    expect(post.request.body).toEqual(
      expect.objectContaining({
        donanteId: 'd1',
        tipo: 'DINERARIO',
        importe: '12.50',
        medio: 'TRANSFERENCIA',
        yaEnLibro: false,
        descripcion: null,
      }),
    );
    post.flush(donativo({ importe: 12.5, medio: 'TRANSFERENCIA' }));
    await esperar(f);
    pedirDonativos([donativo({ importe: 12.5, medio: 'TRANSFERENCIA' })], 12.5);
    await esperar(f);
    expect(texto(f)).toContain('donativos.registro.creado_libro');
  });

  it('un donativo en especie pide descripción y no lleva medio', async () => {
    const f = TestBed.createComponent(DonativosPagina);
    f.detectChanges();
    pedirDonativos([]);
    await esperar(f);
    boton(f, 'donativos.registro.nuevo')!.click();
    await esperar(f);
    escribir(f, '#don-buscar', 'Luis');
    boton(f, 'donativos.registro.buscar')!.click();
    backend
      .expectOne((r) => r.url === `${API}/donantes`)
      .flush({ elementos: [donante()], pagina: 0, tamano: 50, total: 1 });
    await esperar(f);
    boton(f, 'donativos.registro.elegir')!.click();
    await esperar(f);
    (f.nativeElement as HTMLElement)
      .querySelector<HTMLInputElement>('input[value="ESPECIE"]')!
      .click();
    await esperar(f);
    expect((f.nativeElement as HTMLElement).querySelector('#don-medio')).toBeNull();
    escribir(f, 'input[formcontrolname="importe"]', '300');
    await esperar(f);
    boton(f, 'donativos.registro.registrar')!.click();
    await esperar(f);
    // E10: error junto al campo, no solo el mensaje general.
    expect(texto(f)).toContain('tesoreria.comun.revisa');
    expect(texto(f)).toContain('formulario.error.obligatorio');
    escribir(f, 'textarea[formcontrolname="descripcion"]', 'Candelabros');
    await esperar(f);
    boton(f, 'donativos.registro.registrar')!.click();
    const post = backend.expectOne((r) => r.url === `${API}/donativos` && r.method === 'POST');
    expect(post.request.body).toEqual(
      expect.objectContaining({ tipo: 'ESPECIE', medio: null, descripcion: 'Candelabros' }),
    );
    post.flush(donativo({ tipo: 'ESPECIE', medio: null, enLibro: false }));
    await esperar(f);
    pedirDonativos([]);
    await esperar(f);
    expect(texto(f)).toContain('donativos.registro.creado');
  });

  it('anula con motivo y muestra el error del servidor', async () => {
    const f = TestBed.createComponent(DonativosPagina);
    f.detectChanges();
    pedirDonativos([donativo()], 50);
    await esperar(f);
    boton(f, 'donativos.registro.anular')!.click();
    await esperar(f);
    expect(texto(f)).toContain('donativos.registro.confirmar_anular_libro');
    boton(f, 'donativos.registro.anular_si')!.click();
    await esperar(f);
    backend.expectNone(`${API}/donativos/x1/anular`);
    expect(texto(f)).toContain('donativos.registro.falta_motivo');
    escribir(f, 'input[formcontrolname="motivo"]', 'Duplicado');
    await esperar(f);
    boton(f, 'donativos.registro.anular_si')!.click();
    const anular = backend.expectOne(`${API}/donativos/x1/anular`);
    expect(anular.request.body).toEqual({ motivo: 'Duplicado', confirmarDeclarado: false });
    anular.flush(
      { error: 'ejercicio_cerrado', status: 409 },
      { status: 409, statusText: 'Conflict' },
    );
    await esperar(f);
    expect(texto(f)).toContain('errores.ejercicio_cerrado');
  });

  it('con solo VER no aparecen los botones de cambio', async () => {
    permisos = ['DONATIVOS:VER'];
    const f = TestBed.createComponent(DonativosPagina);
    f.detectChanges();
    pedirDonativos([donativo(), donativo({ id: 'x2', estado: 'ANULADO', motivo: 'Error' })], 50);
    await esperar(f);
    expect(texto(f)).toContain('Luis Gómez');
    expect(texto(f)).toContain('donativos.registro.anulado');
    expect(boton(f, 'donativos.registro.nuevo')).toBeUndefined();
    expect(boton(f, 'donativos.registro.anular')).toBeUndefined();
  });

  it('da de alta un donante desde un hermano y avisa si ya lo era', async () => {
    permisos = ['DONATIVOS:EDITAR', 'CENSO:VER'];
    const f = TestBed.createComponent(DonantesPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === `${API}/donantes`)
      .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
    await esperar(f);
    expect(texto(f)).toContain('donativos.donantes.vacio');
    boton(f, 'donativos.donantes.desde_hermano')!.click();
    await esperar(f);
    escribir(f, '#don-hermano', 'Ana');
    await esperar(f);
    boton(f, 'donativos.registro.buscar')!.click();
    backend
      .expectOne((r) => r.url === `${API}/hermanos` && r.params.get('buscar') === 'Ana')
      .flush([{ id: 'h1', numero: 7, nombre: 'Ana', apellido1: 'Pérez', apellido2: null }]);
    await esperar(f);
    expect(texto(f)).toContain('7. Ana Pérez');
    boton(f, 'donativos.donantes.dar_de_alta')!.click();
    backend
      .expectOne(`${API}/donantes/desde-hermano/h1`)
      .flush({ error: 'ya_es_donante', status: 409 }, { status: 409, statusText: 'Conflict' });
    await esperar(f);
    expect(texto(f)).toContain('errores.ya_es_donante');
    boton(f, 'donativos.donantes.dar_de_alta')!.click();
    backend.expectOne(`${API}/donantes/desde-hermano/h1`).flush(donante({ hermanoId: 'h1' }));
    await esperar(f);
    backend
      .expectOne((r) => r.url === `${API}/donantes`)
      .flush({ elementos: [donante({ hermanoId: 'h1' })], pagina: 0, tamano: 50, total: 1 });
    await esperar(f);
    expect(texto(f)).toContain('donativos.donantes.creado_hermano');
    expect(texto(f)).toContain('donativos.donantes.es_hermano');
  });

  it('sin permiso de Censo no ofrece dar de alta a un hermano (E10)', async () => {
    const f = TestBed.createComponent(DonantesPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === `${API}/donantes`)
      .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
    await esperar(f);
    expect(boton(f, 'donativos.donantes.nuevo')).toBeDefined();
    expect(boton(f, 'donativos.donantes.desde_hermano')).toBeUndefined();
  });

  it('en un año ya declarado pide confirmar y repite con la confirmación (E10)', async () => {
    const f = TestBed.createComponent(DonativosPagina);
    f.detectChanges();
    pedirDonativos([donativo()], 50);
    await esperar(f);
    boton(f, 'donativos.registro.anular')!.click();
    await esperar(f);
    escribir(f, 'input[formcontrolname="motivo"]', 'Duplicado');
    await esperar(f);
    boton(f, 'donativos.registro.anular_si')!.click();
    backend
      .expectOne(`${API}/donativos/x1/anular`)
      .flush({ error: 'anio_declarado', status: 409 }, { status: 409, statusText: 'Conflict' });
    await esperar(f);
    expect(texto(f)).toContain('donativos.registro.anio_declarado');
    boton(f, 'donativos.registro.anular_igualmente')!.click();
    const segunda = backend.expectOne(`${API}/donativos/x1/anular`);
    expect(segunda.request.body).toEqual({ motivo: 'Duplicado', confirmarDeclarado: true });
    segunda.flush(donativo({ estado: 'ANULADO', motivo: 'Duplicado' }));
    await esperar(f);
    pedirDonativos([donativo({ estado: 'ANULADO', motivo: 'Duplicado' })], 0);
    await esperar(f);
    expect(texto(f)).toContain('donativos.registro.anulado_ok');
    expect(texto(f)).toContain('donativos.registro.resumen_uno');
  });

  it('el importe mal escrito se explica junto al campo (E10)', async () => {
    const f = TestBed.createComponent(DonativosPagina);
    f.detectChanges();
    pedirDonativos([]);
    await esperar(f);
    boton(f, 'donativos.registro.nuevo')!.click();
    await esperar(f);
    escribir(f, '#don-buscar', 'Luis');
    boton(f, 'donativos.registro.buscar')!.click();
    backend
      .expectOne((r) => r.url === `${API}/donantes`)
      .flush({ elementos: [donante()], pagina: 0, tamano: 50, total: 1 });
    await esperar(f);
    boton(f, 'donativos.registro.elegir')!.click();
    await esperar(f);
    escribir(f, 'input[formcontrolname="importe"]', '12,345');
    await esperar(f);
    boton(f, 'donativos.registro.registrar')!.click();
    await esperar(f);
    backend.expectNone((r) => r.method === 'POST');
    expect(texto(f)).toContain('formulario.error.importe');
  });

  it('con solo VER no se ofrece descargar certificados (E10)', async () => {
    permisos = ['DONATIVOS:VER'];
    const f = TestBed.createComponent(CertificadosDonativosPagina);
    f.detectChanges();
    backend.expectOne(`${API}/configuracion`).flush(configuracion());
    backend
      .expectOne((r) => r.url === `${API}/certificados`)
      .flush({
        anio,
        configurada: true,
        donantes: [
          { donanteId: 'd1', nombre: 'Luis Gómez', nif: '*****321X', donativos: 1, total: 20 },
        ],
        total: 20,
      });
    await esperar(f);
    expect(texto(f)).toContain('donativos.certificados.sin_permiso_descargar');
    expect(boton(f, 'donativos.certificados.descargar')).toBeUndefined();
    expect(texto(f)).toContain('donativos.donantes.num_donativos_uno');
  });

  it('una persona jurídica no envía apellidos y el NIF repetido se explica', async () => {
    const f = TestBed.createComponent(DonantesPagina);
    f.detectChanges();
    backend
      .expectOne((r) => r.url === `${API}/donantes`)
      .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
    await esperar(f);
    boton(f, 'donativos.donantes.nuevo')!.click();
    await esperar(f);
    (f.nativeElement as HTMLElement)
      .querySelector<HTMLInputElement>('input[value="JURIDICA"]')!
      .click();
    await esperar(f);
    expect(
      (f.nativeElement as HTMLElement).querySelector('[formcontrolname="apellido1"]'),
    ).toBeNull();
    escribir(f, 'input[formcontrolname="nombre"]', 'Flores SL');
    escribir(f, 'input[formcontrolname="nif"]', 'A58000001');
    await esperar(f);
    boton(f, 'tesoreria.libro.guardar')!.click();
    const post = backend.expectOne((r) => r.url === `${API}/donantes` && r.method === 'POST');
    expect(post.request.body).toEqual(
      expect.objectContaining({
        naturaleza: 'JURIDICA',
        nombre: 'Flores SL',
        apellido1: null,
        nif: 'A58000001',
      }),
    );
    post.flush({ error: 'nif_repetido', status: 409 }, { status: 409, statusText: 'Conflict' });
    await esperar(f);
    expect(texto(f)).toContain('donativos.donantes.nif_repetido');
  });

  it('certificados: sin configurar no se descargan; al configurar se ofrecen', async () => {
    const resumen: ResumenCertificados = {
      anio,
      configurada: false,
      donantes: [
        { donanteId: 'd1', nombre: 'Luis Gómez', nif: '*****321X', donativos: 2, total: 70 },
      ],
      total: 70,
    };
    const f = TestBed.createComponent(CertificadosDonativosPagina);
    f.detectChanges();
    backend.expectOne(`${API}/configuracion`).flush(configuracion());
    backend
      .expectOne((r) => r.url === `${API}/certificados` && r.params.get('anio') === String(anio))
      .flush(resumen);
    await esperar(f);
    expect(texto(f)).toContain('donativos.certificados.sin_configurar');
    expect(boton(f, 'donativos.certificados.descargar')).toBeUndefined();

    boton(f, 'donativos.certificados.configurar')!.click();
    await esperar(f);
    boton(f, 'tesoreria.libro.guardar')!.click();
    await esperar(f);
    backend.expectNone(`${API}/configuracion`);
    expect(texto(f)).toContain('tesoreria.comun.revisa');
    (f.nativeElement as HTMLElement)
      .querySelectorAll<HTMLInputElement>('input[formcontrolname="regimen"]')[0]
      .click();
    escribir(f, 'input[formcontrolname="firmanteNombre"]', 'Juan');
    escribir(f, 'input[formcontrolname="firmanteCargo"]', 'Secretario');
    escribir(f, 'input[formcontrolname="localidadFirma"]', 'Puente Genil');
    await esperar(f);
    boton(f, 'tesoreria.libro.guardar')!.click();
    const put = backend.expectOne((r) => r.url === `${API}/configuracion` && r.method === 'PUT');
    expect(put.request.body).toEqual({
      regimen: 'IGLESIA_CATOLICA',
      destino: 'sus fines propios',
      localidadFirma: 'Puente Genil',
      firmanteNombre: 'Juan',
      firmanteCargo: 'Secretario',
      contactoNombre: null,
      contactoTelefono: null,
      version: 0,
    });
    const guardada = configuracion({
      regimen: 'IGLESIA_CATOLICA',
      firmanteNombre: 'Juan',
      firmanteCargo: 'Secretario',
      localidadFirma: 'Puente Genil',
      completa: true,
    });
    put.flush(guardada);
    await esperar(f);
    backend.expectOne(`${API}/configuracion`).flush(guardada);
    backend
      .expectOne((r) => r.url === `${API}/certificados`)
      .flush({ ...resumen, configurada: true });
    await esperar(f);
    expect(texto(f)).toContain('donativos.certificados.configuracion_guardada');
    expect(boton(f, 'donativos.certificados.descargar_todos')).toBeDefined();
    expect(boton(f, 'donativos.certificados.descargar')).toBeDefined();
  });

  it('con solo VER se ven los certificados pero no se configura', async () => {
    permisos = ['DONATIVOS:VER'];
    const f = TestBed.createComponent(CertificadosDonativosPagina);
    f.detectChanges();
    backend.expectOne(`${API}/configuracion`).flush(configuracion({ cifEntidad: false }));
    backend
      .expectOne((r) => r.url === `${API}/certificados`)
      .flush({ anio, configurada: false, donantes: [], total: 0 });
    await esperar(f);
    expect(texto(f)).toContain('donativos.certificados.falta_cif');
    expect(texto(f)).toContain('donativos.certificados.vacio');
    expect(boton(f, 'donativos.certificados.configurar')).toBeUndefined();
  });
});
