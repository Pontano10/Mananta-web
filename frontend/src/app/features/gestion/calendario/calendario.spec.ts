import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormGroup } from '@angular/forms';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { vi } from 'vitest';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Evento } from '../../../shared/calendario/calendario';
import { CalendarioGestionPagina } from './calendario';
import { EventoEditorPagina } from './evento-editor';

const API = '/api/calendario';
// Datos inventados.
const EVENTO: Evento = {
  id: 'e-1',
  titulo: 'Junta de gobierno',
  tipoActo: { id: 't-1', nombre: 'Junta ordinaria' },
  inicio: '2030-03-10T19:00:00Z',
  fin: '2030-03-10T19:00:00Z',
  todoElDia: false,
  fechaInicio: '2030-03-10',
  horaInicio: '20:00:00',
  fechaFin: '2030-03-10',
  horaFin: null,
  lugar: 'Cuartel',
  descripcion: null,
  visibilidad: 'SOLO_CARGOS',
  cancelado: false,
};
const TIPOS = [
  { id: 't-1', nombre: 'Junta ordinaria' },
  { id: 't-2', nombre: 'Culto' },
];

interface EditorInterno {
  formulario: FormGroup;
}

async function esperar(f: ComponentFixture<unknown>): Promise<void> {
  await new Promise((r) => setTimeout(r));
  await f.whenStable();
  f.detectChanges();
}

function boton(f: ComponentFixture<unknown>, clave: string): HTMLButtonElement | undefined {
  return Array.from(
    (f.nativeElement as HTMLElement).querySelectorAll('button') as NodeListOf<HTMLButtonElement>,
  ).find((b) => b.textContent?.includes(clave));
}

describe('Calendario (Gestión)', () => {
  let backend: HttpTestingController;
  let permisos: string[];

  beforeEach(() => {
    permisos = ['CALENDARIO:EDITAR'];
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
            entidadActiva: signal({ tipo: 'CORPORACION', nombreSede: null }),
            tienePermiso: (p: string) =>
              permisos.includes(p) ||
              (p.endsWith(':VER') && permisos.includes(p.replace('VER', 'EDITAR'))),
            recargar: () => Promise.resolve(),
          },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('pide el rango de la vista de la URL y solo vuelve a pedir si cambia', async () => {
    const f = TestBed.createComponent(CalendarioGestionPagina);
    f.componentRef.setInput('vista', 'mes');
    f.componentRef.setInput('fecha', '2030-03-10');
    f.detectChanges();
    const peticion = backend.expectOne((r) => r.url === `${API}/eventos`);
    expect(peticion.request.params.get('desde')).toBe('2030-02-25');
    expect(peticion.request.params.get('hasta')).toBe('2030-04-07');
    peticion.flush([EVENTO]);
    await esperar(f);
    expect(f.nativeElement.textContent).toContain('Junta de gobierno');
    expect(f.nativeElement.textContent).toContain('calendario.solo_cargos');
    expect(f.nativeElement.querySelector('a[href^="/gestion/calendario/nuevo"]')).not.toBeNull();

    // Otro día del mismo mes: mismo rango, sin petición nueva.
    f.componentRef.setInput('fecha', '2030-03-20');
    await esperar(f);
    backend.expectNone((r) => r.url === `${API}/eventos`);
    // Otra semana: rango nuevo.
    f.componentRef.setInput('vista', 'semana');
    await esperar(f);
    const semana = backend.expectOne((r) => r.url === `${API}/eventos`);
    expect(semana.request.params.get('desde')).toBe('2030-03-18');
    semana.flush([]);
    await esperar(f);
  });

  it('al navegar guarda la vista y el día en la URL', async () => {
    const f = TestBed.createComponent(CalendarioGestionPagina);
    f.componentRef.setInput('vista', 'lista');
    f.componentRef.setInput('fecha', '2030-03-10');
    f.detectChanges();
    backend.expectOne((r) => r.url === `${API}/eventos`).flush([]);
    await esperar(f);
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    boton(f, 'calendario.siguiente')!.click();
    expect(navegar).toHaveBeenCalledWith([], {
      queryParams: { vista: 'lista', fecha: '2030-04-01' },
      replaceUrl: true,
    });
    expect(f.nativeElement.textContent).toContain('calendario.sin_eventos_mes');
  });

  it('con solo VER no se ofrece crear', async () => {
    permisos = ['CALENDARIO:VER'];
    const f = TestBed.createComponent(CalendarioGestionPagina);
    f.componentRef.setInput('fecha', '2030-03-10');
    f.detectChanges();
    backend.expectOne((r) => r.url === `${API}/eventos`).flush([]);
    await esperar(f);
    expect(f.nativeElement.querySelector('a[href^="/gestion/calendario/nuevo"]')).toBeNull();
  });

  describe('Editor', () => {
    async function abrir(
      evento: Evento | null = EVENTO,
      fecha?: string,
    ): Promise<ComponentFixture<EventoEditorPagina>> {
      const f = TestBed.createComponent(EventoEditorPagina);
      if (evento) f.componentRef.setInput('id', evento.id);
      if (fecha) f.componentRef.setInput('fecha', fecha);
      f.detectChanges();
      if (evento) backend.expectOne(`${API}/eventos/${evento.id}`).flush(structuredClone(evento));
      backend.expectOne(`${API}/tipos-acto`).flush(TIPOS);
      await esperar(f);
      return f;
    }

    it('un evento nuevo empieza en el día de la URL, se guarda y lleva a su página', async () => {
      const f = await abrir(null, '2030-03-12');
      const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const form = (f.componentInstance as unknown as EditorInterno).formulario;
      expect(form.value.fechaInicio).toBe('2030-03-12');
      form.patchValue({
        titulo: '  Culto  ',
        tipoActoId: 't-2',
        horaInicio: '19:00',
        horaFin: '21:00',
      });
      boton(f, 'calendario.en_sede')!.click();
      f.detectChanges();
      boton(f, 'calendario.guardar')!.click();
      const peticion = backend.expectOne({ method: 'POST', url: `${API}/eventos` });
      expect(peticion.request.body).toEqual({
        titulo: 'Culto',
        tipoActoId: 't-2',
        fechaInicio: '2030-03-12',
        horaInicio: '19:00',
        fechaFin: null,
        horaFin: '21:00',
        todoElDia: false,
        lugar: 'Termino.sede.CORPORACION',
        descripcion: null,
        visibilidad: 'TODOS',
      });
      peticion.flush({ ...EVENTO, id: 'e-2' });
      await esperar(f);
      expect(navegar).toHaveBeenCalledWith(['/gestion/calendario', 'e-2'], {
        replaceUrl: true,
        state: { eventoGuardado: true },
      });
    });

    it('todo el día no manda horas y los errores del servidor se muestran', async () => {
      const f = await abrir();
      const form = (f.componentInstance as unknown as EditorInterno).formulario;
      expect(form.value.horaInicio).toBe('20:00');
      form.patchValue({ todoElDia: true, fechaFin: '2030-03-12' });
      f.detectChanges();
      expect(f.nativeElement.querySelector('input[type="time"]')).toBeNull();
      boton(f, 'calendario.guardar')!.click();
      const peticion = backend.expectOne({ method: 'PUT', url: `${API}/eventos/e-1` });
      expect(peticion.request.body).toMatchObject({
        todoElDia: true,
        horaInicio: null,
        horaFin: null,
        fechaFin: '2030-03-12',
        tipoActoId: 't-1',
        visibilidad: 'SOLO_CARGOS',
      });
      peticion.flush(
        {
          error: 'validacion',
          campos: [{ campo: 'fechaFin', mensaje: 'Un evento puede durar como mucho 31 días.' }],
        },
        { status: 422, statusText: 'Unprocessable' },
      );
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('Un evento puede durar como mucho 31 días.');
    });

    it('cancelar pide confirmación y después se puede reactivar', async () => {
      const f = await abrir();
      boton(f, 'calendario.cancelar_evento')!.click();
      f.detectChanges();
      expect(f.nativeElement.textContent).toContain('calendario.confirmar_cancelar');
      boton(f, 'calendario.si_cancelar')!.click();
      backend
        .expectOne({ method: 'POST', url: `${API}/eventos/e-1/cancelar` })
        .flush({ ...EVENTO, cancelado: true });
      await esperar(f);
      expect(f.nativeElement.textContent).toContain('calendario.cancelado_ok');
      expect(boton(f, 'calendario.reactivar')).toBeDefined();
    });

    it('borrar pide confirmación y vuelve al calendario en ese día', async () => {
      const f = await abrir();
      const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      boton(f, 'calendario.borrar')!.click();
      f.detectChanges();
      boton(f, 'calendario.si_borrar')!.click();
      backend.expectOne({ method: 'DELETE', url: `${API}/eventos/e-1` }).flush(null);
      await esperar(f);
      expect(navegar).toHaveBeenCalledWith(['/gestion/calendario'], {
        queryParams: { fecha: '2030-03-10' },
      });
    });

    it('un evento de una convocatoria no se edita aquí y enlaza a ella', async () => {
      const f = await abrir({ ...EVENTO, origen: 'CONVOCATORIA', origenId: 'c-1' });
      expect((f.componentInstance as unknown as EditorInterno).formulario.disabled).toBe(true);
      expect(boton(f, 'calendario.guardar')).toBeUndefined();
      expect(boton(f, 'calendario.borrar')).toBeUndefined();
      expect(f.nativeElement.textContent).toContain('calendario.de_convocatoria');
      const enlaces = Array.from(
        f.nativeElement.querySelectorAll('a') as NodeListOf<HTMLAnchorElement>,
      ).map((a) => a.getAttribute('href'));
      expect(enlaces).toContain('/gestion/secretaria/convocatorias/c-1');
    });

    it('con solo VER el formulario queda en lectura y no hay acciones', async () => {
      permisos = ['CALENDARIO:VER'];
      const f = await abrir();
      expect((f.componentInstance as unknown as EditorInterno).formulario.disabled).toBe(true);
      expect(boton(f, 'calendario.guardar')).toBeUndefined();
      expect(boton(f, 'calendario.borrar')).toBeUndefined();
    });
  });
});
