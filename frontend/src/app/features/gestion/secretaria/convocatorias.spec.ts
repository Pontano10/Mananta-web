import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormArray, FormGroup } from '@angular/forms';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { vi } from 'vitest';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { AsistenciaPagina } from './asistencia';
import { ConvocatoriaPagina } from './convocatoria';
import { ConvocatoriasPagina } from './convocatorias';
import { Convocado, ConvocatoriaDetalle, fechaLarga, hora } from './convocatorias.service';

const API = '/api/secretaria';
// Datos inventados.
const TIPOS = [
  { id: 't-1', nombre: 'Junta ordinaria' },
  { id: 't-2', nombre: 'Asamblea general' },
];
const PERFILES = [{ id: 'p-1', nombre: 'Tesorería', codigo: 'TESORERIA' }];

function detalle(cambios: Partial<ConvocatoriaDetalle> = {}): ConvocatoriaDetalle {
  return {
    id: 'c-1',
    titulo: 'Junta ordinaria',
    tipoActo: TIPOS[0],
    fecha: '2030-03-10',
    horaPrimera: '20:00:00',
    horaSegunda: '20:30:00',
    primera: '2030-03-10T19:00:00Z',
    segunda: '2030-03-10T19:30:00Z',
    lugar: 'Sede',
    observaciones: null,
    puntos: ['Lectura del acta', 'Ruegos y preguntas'],
    destino: 'TODOS',
    perfiles: [],
    hermanos: [],
    estado: 'BORRADOR',
    eventoId: null,
    quorum: {
      convocados: 0,
      presentes: 0,
      excusados: 0,
      quorumPrimera: null,
      quorumSegunda: 0,
      requeridosPrimera: 1,
      requeridosSegunda: 1,
      resultado: 'SIN_QUORUM',
    },
    asistenciaAbierta: false,
    avisosCambio: 0,
    convocadaEn: null,
    celebradaEn: null,
    canceladaEn: null,
    creado: '2026-12-16T10:00:00Z',
    actualizado: '2026-12-16T10:00:00Z',
    actaId: null,
    ...cambios,
  };
}

const ALCANCE = { convocados: 3, correos: 2, sinCorreo: 1, pendientes: 0 };

interface EditorInterno {
  formulario: FormGroup;
  puntos: FormArray;
  anadirPunto(): void;
  quitarPunto(i: number): void;
  moverPunto(i: number, delta: -1 | 1): void;
  guardar(): Promise<boolean>;
  pedir(accion: string): Promise<void>;
  convocar(): Promise<void>;
  reenviar(): Promise<void>;
  sinPuntos(): boolean;
  aviso(): { clave: string; n?: number } | null;
  error(): string | null;
}

interface AsistenciaInterna {
  marcar(c: Convocado, a: string): Promise<void>;
  todosPresentes(): Promise<void>;
  guardarQuorum(): Promise<void>;
  quorum: FormGroup;
  buscar: { setValue(v: string): void };
  visibles(): Convocado[];
  confirmados(): number;
  puedeMarcar(): boolean;
  error(): string | null;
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

describe('Convocatorias (Secretaría)', () => {
  let backend: HttpTestingController;
  let permisos: string[];

  beforeEach(() => {
    permisos = ['SECRETARIA:EDITAR'];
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

  it('formatea la fecha larga y la hora', () => {
    expect(fechaLarga('2030-03-10')).toContain('10 de marzo de 2030');
    expect(hora('20:30:00')).toBe('20:30');
    expect(hora(null)).toBe('');
  });

  describe('Lista', () => {
    it('pide la primera página, filtra por estado y enlaza a cada convocatoria', async () => {
      const f = TestBed.createComponent(ConvocatoriasPagina);
      f.detectChanges();
      const primera = backend.expectOne((r) => r.url === `${API}/convocatorias`);
      expect(primera.request.params.get('pagina')).toBe('0');
      expect(primera.request.params.has('estado')).toBe(false);
      primera.flush({
        elementos: [
          {
            id: 'c-1',
            titulo: 'Junta ordinaria',
            tipoActo: TIPOS[0],
            fecha: '2030-03-10',
            horaPrimera: '20:00:00',
            horaSegunda: null,
            primera: '2030-03-10T19:00:00Z',
            lugar: null,
            estado: 'CONVOCADA',
            destino: 'TODOS',
            convocados: 12,
            presentes: 0,
          },
        ],
        pagina: 0,
        tamano: 50,
        total: 1,
      });
      await esperar(f);
      const enlaces = Array.from(
        f.nativeElement.querySelectorAll('a') as NodeListOf<HTMLAnchorElement>,
      ).map((a) => a.getAttribute('href'));
      expect(enlaces).toContain('/gestion/secretaria/convocatorias/c-1');
      expect(enlaces).toContain('/gestion/secretaria/convocatorias/nueva');

      (f.componentInstance as unknown as { cambiarEstado(e: string): void }).cambiarEstado(
        'BORRADOR',
      );
      const filtrada = backend.expectOne((r) => r.url === `${API}/convocatorias`);
      expect(filtrada.request.params.get('estado')).toBe('BORRADOR');
      filtrada.flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
      await esperar(f);
    });

    it('con solo VER no ofrece crear', async () => {
      permisos = ['SECRETARIA:VER'];
      const f = TestBed.createComponent(ConvocatoriasPagina);
      f.detectChanges();
      backend
        .expectOne((r) => r.url === `${API}/convocatorias`)
        .flush({ elementos: [], pagina: 0, tamano: 50, total: 0 });
      await esperar(f);
      const enlaces = Array.from(
        f.nativeElement.querySelectorAll('a') as NodeListOf<HTMLAnchorElement>,
      ).map((a) => a.getAttribute('href'));
      expect(enlaces).not.toContain('/gestion/secretaria/convocatorias/nueva');
    });
  });

  describe('Editor', () => {
    async function abrir(
      c: ConvocatoriaDetalle | null,
    ): Promise<ComponentFixture<ConvocatoriaPagina>> {
      const f = TestBed.createComponent(ConvocatoriaPagina);
      if (c) f.componentRef.setInput('id', c.id);
      f.detectChanges();
      if (c) backend.expectOne(`${API}/convocatorias/${c.id}`).flush(structuredClone(c));
      backend.expectOne(`${API}/tipos-acto`).flush(TIPOS);
      if (permisos.includes('SECRETARIA:EDITAR')) {
        backend.expectOne(`${API}/destinatarios/perfiles`).flush(PERFILES);
      }
      await esperar(f);
      if (c && c.estado !== 'BORRADOR') {
        backend.expectOne(`${API}/convocatorias/${c.id}/alcance`).flush(ALCANCE);
        await esperar(f);
      }
      return f;
    }

    it('añade, reordena y quita puntos del orden del día', async () => {
      const f = await abrir(detalle());
      const editor = f.componentInstance as unknown as EditorInterno;
      expect(editor.puntos.value).toEqual(['Lectura del acta', 'Ruegos y preguntas']);
      editor.moverPunto(1, -1);
      expect(editor.puntos.value).toEqual(['Ruegos y preguntas', 'Lectura del acta']);
      expect(editor.aviso()).toEqual({ clave: 'secretaria.convocatoria.punto_movido', n: 1 });
      editor.moverPunto(0, -1); // ya es el primero: no hace nada
      expect(editor.puntos.value[0]).toBe('Ruegos y preguntas');
      editor.anadirPunto();
      expect(editor.puntos.length).toBe(3);
      editor.quitarPunto(0);
      expect(editor.puntos.value).toEqual(['Lectura del acta', '']);
    });

    it('una nueva sin puntos no se envía; con puntos se crea y lleva a su página', async () => {
      const f = await abrir(null);
      const editor = f.componentInstance as unknown as EditorInterno;
      const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      editor.formulario.patchValue({ tipoActoId: 't-1', fecha: '2030-03-10' });
      expect(await editor.guardar()).toBe(false);
      expect(editor.sinPuntos()).toBe(true);

      editor.puntos.at(0).setValue('  Lectura del acta ');
      editor.anadirPunto();
      const guardado = editor.guardar();
      const peticion = backend.expectOne(`${API}/convocatorias`);
      expect(peticion.request.method).toBe('POST');
      expect(peticion.request.body).toEqual({
        tipoActoId: 't-1',
        titulo: null,
        fecha: '2030-03-10',
        horaPrimera: '20:00',
        horaSegunda: null,
        lugar: null,
        observaciones: null,
        puntos: ['Lectura del acta'],
        destino: 'TODOS',
        perfiles: [],
        hermanos: [],
      });
      peticion.flush(detalle({ puntos: ['Lectura del acta'] }));
      expect(await guardado).toBe(true);
      expect(navegar).toHaveBeenCalledWith(
        ['/gestion/secretaria/convocatorias', 'c-1'],
        expect.objectContaining({ replaceUrl: true }),
      );
    });

    it('convocar pide confirmación con el alcance y luego avisa de los correos', async () => {
      const f = await abrir(detalle());
      const editor = f.componentInstance as unknown as EditorInterno;
      expect(boton(f, 'secretaria.convocatoria.si_convocar')).toBeUndefined();
      const pedir = editor.pedir('convocar');
      backend.expectOne(`${API}/convocatorias/c-1/alcance`).flush(ALCANCE);
      await pedir;
      await esperar(f);
      expect(boton(f, 'secretaria.convocatoria.si_convocar')).toBeDefined();

      const convocar = editor.convocar();
      backend.expectOne(`${API}/convocatorias/c-1/convocar`).flush({ correos: 2 });
      await new Promise((r) => setTimeout(r));
      backend
        .expectOne(`${API}/convocatorias/c-1`)
        .flush(detalle({ estado: 'CONVOCADA', convocadaEn: '2026-12-16T10:00:00Z' }));
      await new Promise((r) => setTimeout(r));
      backend.expectOne(`${API}/convocatorias/c-1/alcance`).flush(ALCANCE);
      await convocar;
      expect(editor.aviso()).toEqual({ clave: 'secretaria.convocatoria.convocada', n: 2 });
      // Convocada: el orden del día queda fijo y la cita se puede cambiar.
      expect(editor.puntos.disabled).toBe(true);
      expect(editor.formulario.controls['fecha'].enabled).toBe(true);
      expect(editor.formulario.controls['tipoActoId'].disabled).toBe(true);
    });

    it('si ya no está en un estado válido lo dice y recarga', async () => {
      const f = await abrir(detalle({ estado: 'CONVOCADA' }));
      const editor = f.componentInstance as unknown as EditorInterno;
      const reenviar = editor.reenviar();
      backend
        .expectOne(`${API}/convocatorias/c-1/reenviar`)
        .flush({ error: 'estado_no_valido', status: 409 }, { status: 409, statusText: 'Conflict' });
      await new Promise((r) => setTimeout(r));
      backend.expectOne(`${API}/convocatorias/c-1`).flush(detalle({ estado: 'CANCELADA' }));
      backend.expectOne(`${API}/tipos-acto`).flush(TIPOS);
      backend.expectOne(`${API}/destinatarios/perfiles`).flush(PERFILES);
      await new Promise((r) => setTimeout(r));
      backend.expectOne(`${API}/convocatorias/c-1/alcance`).flush(ALCANCE);
      await reenviar;
      expect(editor.error()).toBe('errores.estado_no_valido');
      expect(editor.formulario.disabled).toBe(true);
    });

    it('con solo VER queda en lectura y sin acciones', async () => {
      permisos = ['SECRETARIA:VER'];
      const f = await abrir(detalle({ estado: 'CONVOCADA' }));
      const editor = f.componentInstance as unknown as EditorInterno;
      expect(editor.formulario.disabled).toBe(true);
      expect(boton(f, 'secretaria.convocatoria.reenviar')).toBeUndefined();
      expect(boton(f, 'secretaria.convocatoria.cancelar')).toBeUndefined();
    });
  });

  describe('Asistencia', () => {
    const CONVOCADOS: Convocado[] = [
      {
        id: 'v-1',
        hermanoId: 'h-1',
        numero: 1,
        nombre: 'Ángel Ruiz',
        conCorreo: true,
        recibidaEn: null,
        confirmacion: 'SI',
        asistencia: 'AUSENTE',
      },
      {
        id: 'v-2',
        hermanoId: 'h-2',
        numero: 2,
        nombre: 'Beatriz López',
        conCorreo: false,
        recibidaEn: null,
        confirmacion: null,
        asistencia: 'AUSENTE',
      },
    ];
    const ABIERTA = detalle({ estado: 'CONVOCADA', asistenciaAbierta: true });

    async function abrir(c: ConvocatoriaDetalle = ABIERTA) {
      const f = TestBed.createComponent(AsistenciaPagina);
      f.componentRef.setInput('id', c.id);
      f.detectChanges();
      backend.expectOne(`${API}/convocatorias/${c.id}`).flush(structuredClone(c));
      backend
        .expectOne(`${API}/convocatorias/${c.id}/convocados`)
        .flush(structuredClone(CONVOCADOS));
      await esperar(f);
      return f;
    }

    it('busca sin tildes y por número, y cuenta los que confirmaron', async () => {
      const f = await abrir();
      const a = f.componentInstance as unknown as AsistenciaInterna;
      expect(a.confirmados()).toBe(1);
      a.buscar.setValue('angel');
      expect(a.visibles().map((c) => c.id)).toEqual(['v-1']);
      a.buscar.setValue('2');
      expect(a.visibles().map((c) => c.id)).toEqual(['v-2']);
    });

    it('marca presente y actualiza el quórum con lo que devuelve el servidor', async () => {
      const f = await abrir();
      const a = f.componentInstance as unknown as AsistenciaInterna;
      expect(a.puedeMarcar()).toBe(true);
      const marcar = a.marcar(CONVOCADOS[0], 'PRESENTE');
      const peticion = backend.expectOne(`${API}/convocatorias/c-1/asistencia`);
      expect(peticion.request.body).toEqual({
        cambios: [{ convocadoId: 'v-1', asistencia: 'PRESENTE' }],
      });
      peticion.flush(
        detalle({
          estado: 'CONVOCADA',
          asistenciaAbierta: true,
          quorum: { ...ABIERTA.quorum, convocados: 2, presentes: 1, resultado: 'SEGUNDA' },
        }),
      );
      await marcar;
      await esperar(f);
      expect(a.visibles()[0].asistencia).toBe('PRESENTE');
      expect(f.nativeElement.textContent).toContain('secretaria.quorum.SEGUNDA');
    });

    it('el quórum «mitad más uno» manda null y un porcentaje fuera de rango no se envía', async () => {
      const f = await abrir();
      const a = f.componentInstance as unknown as AsistenciaInterna;
      a.quorum.patchValue({ mitadMasUno: false, primera: 150 });
      await a.guardarQuorum();
      backend.expectNone(`${API}/convocatorias/c-1/quorum`);

      a.quorum.patchValue({ mitadMasUno: true, primera: 60, segunda: 10 });
      const guardar = a.guardarQuorum();
      const peticion = backend.expectOne(`${API}/convocatorias/c-1/quorum`);
      expect(peticion.request.body).toEqual({ quorumPrimera: null, quorumSegunda: 10 });
      peticion.flush(ABIERTA);
      await guardar;
    });

    it('antes del día de la reunión no se puede marcar', async () => {
      const f = await abrir(detalle({ estado: 'CONVOCADA', asistenciaAbierta: false }));
      const a = f.componentInstance as unknown as AsistenciaInterna;
      expect(a.puedeMarcar()).toBe(false);
    });
  });
});
