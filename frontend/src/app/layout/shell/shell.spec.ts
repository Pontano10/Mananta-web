import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Title } from '@angular/platform-browser';
import { Router, TitleStrategy, provideRouter } from '@angular/router';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { Navegador } from '../../core/navegacion/navegador';
import { TituloTraducido } from '../../core/navegacion/titulo';
import { SesionService } from '../../core/sesion/sesion.service';
import { Yo } from '../../core/sesion/yo';
import { Shell } from './shell';

@Component({ template: '' })
class Vacia {}

const TEXTOS = {
  app: { nombre: 'Mananta' },
  layout: {
    saltar_al_contenido: 'Saltar al contenido',
    menu_principal: 'Menú principal',
    cambiar_entidad: 'Cambiar de entidad',
    iniciar_sesion: 'Iniciar sesión',
    menu_usuario: 'Menú de {{nombre}}',
    salir: 'Salir',
  },
  menu: { inicio: 'Inicio', portal: 'Mi portal', gestion: 'Gestión', plataforma: 'Plataforma' },
  inicio: { titulo: 'Inicio' },
};

const YO: Yo = {
  usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
  superAdmin: false,
  entidadActiva: { id: 'e1', nombre: 'Cofradía del Silencio', tipo: 'COFRADIA' },
  entidades: [
    { id: 'e1', nombre: 'Cofradía del Silencio', tipo: 'COFRADIA' },
    { id: 'e2', nombre: 'Corporación Los Romanos', tipo: 'CORPORACION' },
  ],
  permisos: [],
  modulos: [],
};

describe('Shell', () => {
  const navegador = { irALogin: vi.fn(), ir: vi.fn() };

  beforeEach(() => {
    navegador.ir.mockReset();
    TestBed.configureTestingModule({
      providers: [
        { provide: Navegador, useValue: navegador },
        provideRouter([{ path: '', component: Vacia, title: 'inicio.titulo' }]),
        { provide: TitleStrategy, useClass: TituloTraducido },
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTranslateService({ lang: 'es' }),
      ],
    });
    TestBed.inject(TranslateService).setTranslation('es', TEXTOS);
  });

  const enlacesMenu = (raiz: HTMLElement) =>
    [...raiz.querySelectorAll('nav a')].map((a) => a.textContent?.trim());
  const textoBarra = (raiz: HTMLElement) => raiz.querySelector('header')?.textContent ?? '';

  /** Responde a `GET /api/yo` con la sesión dada o con 401 (sin sesión). */
  async function cargarSesion(yo: Yo | null) {
    const carga = TestBed.inject(SesionService).asegurarCargada();
    const peticion = TestBed.inject(HttpTestingController).expectOne('/api/yo');
    if (yo) peticion.flush(yo);
    else peticion.flush({ error: 'no_autenticado' }, { status: 401, statusText: 'Unauthorized' });
    await carga;
  }

  it('sin sesión muestra la marca de Mananta y solo el inicio', async () => {
    const fixture = TestBed.createComponent(Shell);
    await fixture.whenStable();
    const raiz: HTMLElement = fixture.nativeElement;
    expect(raiz.querySelector('.marca img')?.getAttribute('alt')).toBe('Mananta');
    expect(enlacesMenu(raiz)).toEqual(['Inicio']);
    expect(raiz.querySelector('nav')?.getAttribute('aria-label')).toBe('Menú principal');
  });

  it('con sesión muestra la entidad activa y las áreas permitidas', async () => {
    const fixture = TestBed.createComponent(Shell);
    await cargarSesion(YO);
    await fixture.whenStable();
    const raiz: HTMLElement = fixture.nativeElement;
    expect(raiz.querySelector('.marca')?.textContent).toContain('Cofradía del Silencio');
    expect(raiz.querySelector('.logo-mananta')).toBeNull();
    expect(enlacesMenu(raiz)).toEqual(['Inicio', 'Mi portal', 'Gestión']);
  });

  it('avisa en todas las pantallas si la entidad activa está en solo lectura (E9)', async () => {
    const fixture = TestBed.createComponent(Shell);
    await cargarSesion({ ...YO, entidadActiva: { ...YO.entidadActiva!, estado: 'SOLO_LECTURA' } });
    await fixture.whenStable();
    const aviso = (fixture.nativeElement as HTMLElement).querySelector('.aviso-solo-lectura');
    expect(aviso?.getAttribute('role')).toBe('status');
    expect(aviso?.textContent).toBeTruthy();
  });

  it('sin solo lectura no hay aviso', async () => {
    const fixture = TestBed.createComponent(Shell);
    await cargarSesion({ ...YO, entidadActiva: { ...YO.entidadActiva!, estado: 'ACTIVA' } });
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).querySelector('.aviso-solo-lectura')).toBeNull();
  });

  it('con sesión la barra muestra el selector de entidad y el usuario, no «Iniciar sesión»', async () => {
    const fixture = TestBed.createComponent(Shell);
    await cargarSesion(YO);
    await fixture.whenStable();
    const barra = textoBarra(fixture.nativeElement);
    expect(barra).toContain('Cambiar de entidad');
    expect(barra).toContain('Ana');
    expect(barra).not.toContain('Iniciar sesión');
  });

  it('con una sola entidad no muestra el selector de entidad', async () => {
    const fixture = TestBed.createComponent(Shell);
    await cargarSesion({ ...YO, entidades: [YO.entidadActiva!] });
    await fixture.whenStable();
    expect(textoBarra(fixture.nativeElement)).not.toContain('Cambiar de entidad');
  });

  it('el selector lista las entidades, marca la actual y cambia a otra', async () => {
    const fixture = TestBed.createComponent(Shell);
    await cargarSesion(YO);
    await fixture.whenStable();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

    fixture.nativeElement.querySelector('header button.selector-entidad').click();
    await fixture.whenStable();
    const opciones = [
      ...document.querySelectorAll<HTMLButtonElement>('.mat-mdc-menu-panel button.opcion-entidad'),
    ];
    expect(opciones.map((o) => o.textContent?.trim())).toEqual([
      'Cofradía del Silencio',
      'Corporación Los Romanos',
    ]);
    expect(opciones[0].getAttribute('aria-current')).toBe('true');
    expect(opciones[1].getAttribute('aria-current')).toBeNull();

    opciones[1].click();
    const peticion = TestBed.inject(HttpTestingController).expectOne('/api/yo/entidad-activa');
    expect(peticion.request.method).toBe('PUT');
    expect(peticion.request.body).toEqual({ entidadId: 'e2' });
    peticion.flush({ ...YO, entidadActiva: YO.entidades[1] });
    await fixture.whenStable();

    expect(fixture.nativeElement.querySelector('.marca')?.textContent).toContain(
      'Corporación Los Romanos',
    );
    expect(navegar).toHaveBeenCalledWith('/');
  });

  it('si el cambio de entidad falla, recarga la sesión y lleva a elegir entidad', async () => {
    const fixture = TestBed.createComponent(Shell);
    await cargarSesion(YO);
    await fixture.whenStable();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const backend = TestBed.inject(HttpTestingController);

    fixture.nativeElement.querySelector('header button.selector-entidad').click();
    await fixture.whenStable();
    document
      .querySelectorAll<HTMLButtonElement>('.mat-mdc-menu-panel button.opcion-entidad')[1]
      .click();
    backend
      .expectOne('/api/yo/entidad-activa')
      .flush({ error: 'entidad_suspendida' }, { status: 403, statusText: 'Forbidden' });
    await fixture.whenStable();
    backend.expectOne('/api/yo').flush({ ...YO, entidades: [YO.entidadActiva!] });
    await fixture.whenStable();

    await vi.waitFor(() => expect(navegar).toHaveBeenCalledWith('/elegir-entidad'));
  });

  it('el menú de usuario ofrece «Salir», que cierra la sesión en el BFF', async () => {
    const fixture = TestBed.createComponent(Shell);
    await cargarSesion(YO);
    await fixture.whenStable();
    const usuario = fixture.nativeElement.querySelector(
      'header button.usuario',
    ) as HTMLButtonElement;
    expect(usuario.getAttribute('aria-label')).toBe('Menú de Ana');

    usuario.click();
    await fixture.whenStable();
    const salir = document.querySelector<HTMLButtonElement>('.mat-mdc-menu-panel button.salir');
    expect(salir?.textContent?.trim()).toBe('Salir');
    salir!.click();

    const peticion = TestBed.inject(HttpTestingController).expectOne('/api/salir');
    expect(peticion.request.method).toBe('POST');
    peticion.flush({ url: '/' });
    await fixture.whenStable();
    expect(navegador.ir).toHaveBeenCalledWith('/');
  });

  it('sin sesión la barra ofrece «Iniciar sesión» (al BFF) y no el selector de entidad', async () => {
    const fixture = TestBed.createComponent(Shell);
    await cargarSesion(null);
    await fixture.whenStable();
    const raiz: HTMLElement = fixture.nativeElement;
    expect(textoBarra(raiz)).not.toContain('Cambiar de entidad');
    const login = raiz.querySelector<HTMLAnchorElement>('header a.iniciar-sesion');
    expect(login?.textContent?.trim()).toBe('Iniciar sesión');
    expect(login?.getAttribute('href')).toBe('/oauth2/authorization/auth');
  });

  it('mientras se comprueba la sesión no muestra ni «Iniciar sesión» ni el selector', async () => {
    const fixture = TestBed.createComponent(Shell);
    void TestBed.inject(SesionService).asegurarCargada();
    await fixture.whenStable();
    const barra = textoBarra(fixture.nativeElement);
    expect(barra).not.toContain('Iniciar sesión');
    expect(barra).not.toContain('Cambiar de entidad');
    TestBed.inject(HttpTestingController).expectOne('/api/yo');
  });

  it('el enlace «Saltar al contenido» lleva el foco al contenido', async () => {
    const fixture = TestBed.createComponent(Shell);
    await fixture.whenStable();
    const raiz: HTMLElement = fixture.nativeElement;
    (raiz.querySelector('.saltar') as HTMLAnchorElement).click();
    expect(document.activeElement?.id).toBe('contenido');
  });

  it('el título del documento es el de la página traducido', async () => {
    TestBed.createComponent(Shell);
    await TestBed.inject(Router).navigateByUrl('/');
    expect(TestBed.inject(Title).getTitle()).toBe('Inicio · Mananta');
  });
});
