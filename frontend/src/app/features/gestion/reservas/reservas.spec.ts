import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { TerminologiaService } from '../../../core/terminologia/terminologia';
import { EspacioPagina, errorDeHoras, leerCoste } from './espacio';
import { EspaciosPagina } from './espacios';
import { Espacio, Franja, hora } from './reservas.service';

const API = '/api/reservas/espacios';
const SOLICITUDES = '/api/reservas/solicitudes';

function franja(cambios: Partial<Franja> = {}): Franja {
  return {
    id: 'f1',
    nombre: 'Día completo',
    tipo: 'DIA_COMPLETO',
    horaInicio: null,
    horaFin: null,
    duracionMinHoras: null,
    duracionMaxHoras: null,
    dias: [1, 2, 3, 4, 5, 6, 7],
    coste: null,
    version: 0,
    ...cambios,
  };
}

function espacio(cambios: Partial<Espacio> = {}): Espacio {
  return {
    id: 'e1',
    nombre: 'Cuartel',
    descripcion: null,
    aforo: 80,
    normas: 'Sin fumar.\nDejarlo limpio.',
    antelacionMinDias: 2,
    antelacionMaxDias: 180,
    archivado: false,
    numFranjas: 1,
    franjas: [franja()],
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

describe('Ayudas de reservas (S36)', () => {
  it('comprueba las horas de la franja antes de enviar (E8)', () => {
    expect(errorDeHoras('09:00', '14:00')).toBeNull();
    expect(errorDeHoras('09:15:00', '14:45')).toBeNull();
    expect(errorDeHoras('', '')).toBeNull();
    expect(errorDeHoras('09:10', '14:00')).toBe('reservas.franjas.hora_cuarto');
    expect(errorDeHoras('14:00', '09:00')).toBe('reservas.franjas.fin_antes');
    expect(errorDeHoras('09:00', '09:00')).toBe('reservas.franjas.fin_antes');
  });

  it('lee el coste: vacío es gratis y lo que no es un importe válido se rechaza', () => {
    expect(leerCoste('')).toBeNull();
    expect(leerCoste('20')).toBe(20);
    expect(leerCoste('5,50')).toBe(5.5);
    expect(leerCoste('0')).toBeUndefined();
    expect(leerCoste('100.000')).toBeUndefined();
    expect(leerCoste('abc')).toBeUndefined();
  });

  it('recorta los segundos de las horas', () => {
    expect(hora('09:00:00')).toBe('09:00');
    expect(hora(null)).toBe('');
  });
});

describe('Espacios y franjas (S36)', () => {
  let backend: HttpTestingController;
  let permisos: string[];
  let router: Router;

  beforeEach(() => {
    permisos = ['RESERVAS:EDITAR'];
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([{ path: '**', children: [] }]),
        provideTranslateService({ lang: 'es' }),
        {
          provide: ActivatedRoute,
          useFactory: () => ({ snapshot: { paramMap: convertToParamMap({ id: 'e1' }) } }),
        },
        {
          provide: SesionService,
          useValue: {
            yo: signal(null),
            tienePermiso: (p: string) =>
              permisos.includes(p) ||
              (p.endsWith(':VER') && permisos.includes(p.replace('VER', 'EDITAR'))),
          },
        },
        { provide: TerminologiaService, useValue: { texto: () => 'Cuartel' } },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
  });

  afterEach(() => backend.verify());

  it('sin espacios propone el nombre de la sede y lleva al detalle tras el alta', async () => {
    const f = TestBed.createComponent(EspaciosPagina);
    f.detectChanges();
    backend.expectOne(`${SOLICITUDES}/pendientes`).flush({ pendientes: 0 });
    backend.expectOne((r) => r.url === API && r.params.get('archivados') === 'false').flush([]);
    await esperar(f);
    expect(texto(f)).toContain('reservas.espacios.vacio');
    boton(f, 'reservas.espacios.nuevo')!.click();
    await esperar(f);
    const nombre = (f.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[formcontrolname="nombre"]',
    )!;
    expect(nombre.value).toBe('Cuartel');
    escribir(f, 'textarea[formcontrolname="normas"]', 'Sin fumar.');
    escribir(f, 'input[formcontrolname="aforo"]', '80');
    await esperar(f);
    boton(f, 'reservas.comun.guardar')!.click();
    const post = backend.expectOne(API);
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({
      nombre: 'Cuartel',
      descripcion: null,
      aforo: 80,
      normas: 'Sin fumar.',
      antelacionMinDias: 2,
      antelacionMaxDias: 180,
    });
    post.flush(espacio());
    await esperar(f);
    expect(router.navigate).toHaveBeenCalledWith(['/gestion/reservas/espacios', 'e1'], {
      state: { aviso: 'reservas.espacios.creado' },
    });
  });

  it('no envía el alta si la antelación máxima es menor que la mínima, y muestra el nombre repetido', async () => {
    const f = TestBed.createComponent(EspaciosPagina);
    f.detectChanges();
    backend.expectOne(`${SOLICITUDES}/pendientes`).flush({ pendientes: 0 });
    backend.expectOne((r) => r.url === API).flush([espacio()]);
    await esperar(f);
    expect(texto(f)).toContain('Cuartel');
    boton(f, 'reservas.espacios.nuevo')!.click();
    await esperar(f);
    escribir(f, 'input[formcontrolname="nombre"]', 'Patio');
    escribir(f, 'input[formcontrolname="antelacionMinDias"]', '10');
    escribir(f, 'input[formcontrolname="antelacionMaxDias"]', '5');
    await esperar(f);
    boton(f, 'reservas.comun.guardar')!.click();
    await esperar(f);
    backend.expectNone(API, 'no se envía');
    expect(texto(f)).toContain('reservas.comun.revisa');

    escribir(f, 'input[formcontrolname="antelacionMaxDias"]', '30');
    await esperar(f);
    boton(f, 'reservas.comun.guardar')!.click();
    backend
      .expectOne(API)
      .flush({ error: 'nombre_repetido', status: 409 }, { status: 409, statusText: 'Conflict' });
    await esperar(f);
    expect(texto(f)).toContain('errores.nombre_repetido');
  });

  it('con solo VER no aparecen los botones de cambio', async () => {
    permisos = ['RESERVAS:VER'];
    const lista = TestBed.createComponent(EspaciosPagina);
    lista.detectChanges();
    backend.expectOne(`${SOLICITUDES}/pendientes`).flush({ pendientes: 0 });
    backend.expectOne((r) => r.url === API).flush([espacio()]);
    await esperar(lista);
    expect(boton(lista, 'reservas.espacios.nuevo')).toBeUndefined();

    const detalle = TestBed.createComponent(EspacioPagina);
    detalle.detectChanges();
    backend.expectOne(`${API}/e1`).flush(espacio());
    await esperar(detalle);
    expect(texto(detalle)).toContain('Sin fumar.');
    expect(texto(detalle)).toContain('reservas.franjas.gratis');
    expect(boton(detalle, 'reservas.espacios.editar')).toBeUndefined();
    expect(boton(detalle, 'reservas.franjas.nueva')).toBeUndefined();
    expect(boton(detalle, 'reservas.comun.borrar')).toBeUndefined();
  });

  it('el detalle muestra un error con reintento si no carga', async () => {
    const f = TestBed.createComponent(EspacioPagina);
    f.detectChanges();
    backend
      .expectOne(`${API}/e1`)
      .flush({ error: 'no_encontrado', status: 404 }, { status: 404, statusText: 'Not Found' });
    await esperar(f);
    expect(f.nativeElement.querySelector('[role="alert"]')).not.toBeNull();
  });

  it('añade una franja por horas con sus días y el coste por hora', async () => {
    const f = TestBed.createComponent(EspacioPagina);
    f.detectChanges();
    backend.expectOne(`${API}/e1`).flush(espacio());
    await esperar(f);
    boton(f, 'reservas.franjas.nueva')!.click();
    await esperar(f);
    escribir(f, 'input[formcontrolname="nombre"]', 'Por horas');
    escribir(f, '#franja-tipo', 'HORAS');
    await esperar(f);
    escribir(f, '#franja-inicio', '10:00');
    escribir(f, '#franja-fin', '22:00');
    escribir(f, 'input[formcontrolname="duracionMaxHoras"]', '4');
    escribir(f, 'input[formcontrolname="coste"]', '5,00');
    for (const d of [6, 7]) {
      const casilla = Array.from(
        (f.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
          'fieldset input[type="checkbox"]',
        ),
      )[d - 1]!;
      casilla.checked = false;
      casilla.dispatchEvent(new Event('change'));
    }
    await esperar(f);
    boton(f, 'reservas.comun.guardar')!.click();
    const post = backend.expectOne(`${API}/e1/franjas`);
    expect(post.request.body).toEqual({
      nombre: 'Por horas',
      tipo: 'HORAS',
      horaInicio: '10:00',
      horaFin: '22:00',
      duracionMinHoras: 1,
      duracionMaxHoras: 4,
      dias: [1, 2, 3, 4, 5],
      coste: 5,
    });
    const nueva = franja({
      id: 'f2',
      nombre: 'Por horas',
      tipo: 'HORAS',
      horaInicio: '10:00:00',
      horaFin: '22:00:00',
      duracionMinHoras: 1,
      duracionMaxHoras: 4,
      dias: [1, 2, 3, 4, 5],
      coste: 5,
    });
    post.flush(nueva);
    await esperar(f);
    backend.expectOne(`${API}/e1`).flush(espacio({ franjas: [franja(), nueva], numFranjas: 2 }));
    await esperar(f);
    expect(texto(f)).toContain('reservas.franjas.creada');
    expect(texto(f)).toContain('reservas.franjas.horario_horas');
    expect(texto(f)).toContain('reservas.franjas.por_hora');
    expect(texto(f)).toContain('reservas.dias_cortos.1');
  });

  it('no envía una franja sin días ni con un coste ilegible', async () => {
    const f = TestBed.createComponent(EspacioPagina);
    f.detectChanges();
    backend.expectOne(`${API}/e1`).flush(espacio());
    await esperar(f);
    boton(f, 'reservas.franjas.nueva')!.click();
    await esperar(f);
    escribir(f, 'input[formcontrolname="nombre"]', 'Tarde');
    escribir(f, 'input[formcontrolname="coste"]', 'veinte');
    await esperar(f);
    boton(f, 'reservas.comun.guardar')!.click();
    await esperar(f);
    expect(texto(f)).toContain('reservas.franjas.coste_invalido');
    escribir(f, 'input[formcontrolname="coste"]', '');
    for (const casilla of Array.from(
      (f.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'fieldset input[type="checkbox"]',
      ),
    )) {
      casilla.checked = false;
      casilla.dispatchEvent(new Event('change'));
    }
    await esperar(f);
    boton(f, 'reservas.comun.guardar')!.click();
    await esperar(f);
    expect(texto(f)).toContain('reservas.franjas.sin_dias');
    backend.expectNone(`${API}/e1/franjas`);
  });

  it('borra una franja tras confirmarlo y archiva el espacio', async () => {
    const f = TestBed.createComponent(EspacioPagina);
    f.detectChanges();
    backend.expectOne(`${API}/e1`).flush(espacio());
    await esperar(f);
    boton(f, 'reservas.comun.borrar')!.click();
    await esperar(f);
    expect(texto(f)).toContain('reservas.franjas.confirmar_borrar');
    boton(f, 'reservas.franjas.confirmar_borrar_si')!.click();
    const borrar = backend.expectOne(`${API}/e1/franjas/f1`);
    expect(borrar.request.method).toBe('DELETE');
    borrar.flush(null);
    await esperar(f);
    backend.expectOne(`${API}/e1`).flush(espacio({ franjas: [], numFranjas: 0 }));
    await esperar(f);
    expect(texto(f)).toContain('reservas.franjas.vacio');

    boton(f, 'reservas.espacios.archivar')!.click();
    await esperar(f);
    boton(f, 'reservas.espacios.confirmar_archivar_si')!.click();
    const archivar = backend.expectOne(`${API}/e1/archivar`);
    expect(archivar.request.method).toBe('POST');
    archivar.flush(espacio({ archivado: true, franjas: [] }));
    await esperar(f);
    expect(texto(f)).toContain('reservas.espacios.archivado');
    expect(boton(f, 'reservas.espacios.recuperar')).toBeDefined();
  });
});
