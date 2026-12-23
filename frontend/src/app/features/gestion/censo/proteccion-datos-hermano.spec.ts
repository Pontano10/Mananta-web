import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { FichaHermano } from './censo.service';
import { ProteccionDatosHermano } from './proteccion-datos-hermano';

const HERMANOS = '/api/censo/hermanos';

// Datos inventados.
const DE_BAJA = {
  id: 'h-ana',
  numero: 7,
  estado: 'BAJA',
  supresion: null,
} as unknown as FichaHermano;

describe('ProteccionDatosHermano', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideTranslateService({ lang: 'es' }),
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  function abrir(
    ficha: FichaHermano = DE_BAJA,
    puedeEditar = true,
    puedeSuprimir = true,
  ): ComponentFixture<ProteccionDatosHermano> {
    const f = TestBed.createComponent(ProteccionDatosHermano);
    f.componentRef.setInput('ficha', ficha);
    f.componentRef.setInput('puedeEditar', puedeEditar);
    f.componentRef.setInput('puedeSuprimir', puedeSuprimir);
    f.detectChanges();
    return f;
  }

  async function estabilizar(f: ComponentFixture<ProteccionDatosHermano>): Promise<void> {
    await new Promise((r) => setTimeout(r));
    await f.whenStable();
    f.detectChanges();
  }

  const boton = (f: ComponentFixture<ProteccionDatosHermano>, texto: string) =>
    Array.from(f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>).find(
      (b) => b.textContent?.includes(texto),
    );

  it('solo ofrece suprimir a quien puede y si está de baja', () => {
    expect(boton(abrir(), 'censo.proteccion.suprimir')).toBeTruthy();
    const activo = { ...DE_BAJA, estado: 'ACTIVO' } as FichaHermano;
    expect(boton(abrir(activo), 'censo.proteccion.suprimir')).toBeUndefined();
    const sinPermiso = abrir(DE_BAJA, true, false);
    expect(boton(sinPermiso, 'censo.proteccion.suprimir')).toBeUndefined();
    expect(boton(sinPermiso, 'censo.proteccion.descargar')).toBeTruthy();
    expect(boton(abrir(DE_BAJA, false, false), 'censo.proteccion.descargar')).toBeUndefined();
  });

  it('explica qué lo impide sin dejar confirmar', async () => {
    const f = abrir();
    boton(f, 'censo.proteccion.suprimir')!.click();
    backend
      .expectOne(`${HERMANOS}/h-ana/supresion`)
      .flush({ posible: false, impedimentos: ['recibos_abiertos'], conservarHasta: '2032-12-31' });
    await estabilizar(f);

    expect(f.nativeElement.textContent).toContain('censo.proteccion.impedimento.recibos_abiertos');
    expect(boton(f, 'censo.proteccion.suprimir_definitivamente')).toBeUndefined();
  });

  it('exige escribir el número y avisa a la ficha al suprimir', async () => {
    const f = abrir();
    const suprimida = vi.fn();
    f.componentInstance.suprimida.subscribe(suprimida);
    boton(f, 'censo.proteccion.suprimir')!.click();
    backend
      .expectOne(`${HERMANOS}/h-ana/supresion`)
      .flush({ posible: true, impedimentos: [], conservarHasta: '2032-12-31' });
    await estabilizar(f);
    expect(f.nativeElement.textContent).toContain('censo.proteccion.se_conserva');

    const entrada = f.nativeElement.querySelector('input') as HTMLInputElement;
    entrada.value = '8';
    entrada.dispatchEvent(new Event('input'));
    boton(f, 'censo.proteccion.suprimir_definitivamente')!.click();
    await estabilizar(f);
    backend.expectNone(`${HERMANOS}/h-ana/supresion`);
    expect(f.nativeElement.textContent).toContain('censo.proteccion.numero_no_coincide');

    entrada.value = '7';
    entrada.dispatchEvent(new Event('input'));
    boton(f, 'censo.proteccion.suprimir_definitivamente')!.click();
    const peticion = backend.expectOne(
      (r) => r.method === 'POST' && r.url === `${HERMANOS}/h-ana/supresion`,
    );
    expect(peticion.request.body).toEqual({ numero: 7 });
    const ficha = {
      ...DE_BAJA,
      supresion: {
        suprimidoEl: '2026-12-23T10:00:00Z',
        conservarHasta: '2032-12-31',
        anonimizadoEl: null,
      },
    };
    peticion.flush(ficha);
    await estabilizar(f);
    expect(suprimida).toHaveBeenCalledWith(ficha);
  });

  it('en una ficha suprimida solo informa', () => {
    const f = abrir({
      ...DE_BAJA,
      supresion: {
        suprimidoEl: '2026-12-23T10:00:00Z',
        conservarHasta: '2032-12-31',
        anonimizadoEl: null,
      },
    } as FichaHermano);
    expect(f.nativeElement.textContent).toContain('censo.proteccion.bloqueado_hasta');
    expect(f.nativeElement.querySelectorAll('button').length).toBe(0);
  });
});
