import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Title } from '@angular/platform-browser';
import { Router, TitleStrategy, provideRouter } from '@angular/router';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { TituloTraducido } from '../../core/navegacion/titulo';
import { SesionService } from '../../core/sesion/sesion.service';
import { Yo } from '../../core/sesion/yo';
import { Shell } from './shell';

@Component({ template: '' })
class Vacia {}

const TEXTOS = {
  app: { nombre: 'Mananta' },
  layout: { saltar_al_contenido: 'Saltar al contenido', menu_principal: 'Menú principal' },
  menu: { inicio: 'Inicio', portal: 'Mi portal', gestion: 'Gestión', plataforma: 'Plataforma' },
  inicio: { titulo: 'Inicio' },
};

const YO: Yo = {
  usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
  superAdmin: false,
  entidadActiva: { id: 'e1', nombre: 'Cofradía del Silencio', tipo: 'COFRADIA' },
  permisos: [],
};

describe('Shell', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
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

  it('sin sesión muestra la marca de Mananta y solo el inicio', async () => {
    const fixture = TestBed.createComponent(Shell);
    await fixture.whenStable();
    const raiz: HTMLElement = fixture.nativeElement;
    expect(raiz.querySelector('.marca')?.textContent).toContain('Mananta');
    expect(enlacesMenu(raiz)).toEqual(['Inicio']);
    expect(raiz.querySelector('nav')?.getAttribute('aria-label')).toBe('Menú principal');
  });

  it('con sesión muestra la entidad activa y las áreas permitidas', async () => {
    const fixture = TestBed.createComponent(Shell);
    const carga = TestBed.inject(SesionService).asegurarCargada();
    TestBed.inject(HttpTestingController).expectOne('/api/yo').flush(YO);
    await carga;
    await fixture.whenStable();
    const raiz: HTMLElement = fixture.nativeElement;
    expect(raiz.querySelector('.marca')?.textContent).toContain('Cofradía del Silencio');
    expect(enlacesMenu(raiz)).toEqual(['Inicio', 'Mi portal', 'Gestión']);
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
