import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { FichaHermano, MandatoSepa } from './censo.service';
import { MandatoHermano, PATRON_REFERENCIA } from './mandato-hermano';

const HERMANOS = '/api/censo/hermanos';

// Datos inventados.
const FICHA = {
  id: 'h-ana',
  numero: 7,
  estado: 'ACTIVO',
  ibanFinal: '1332',
  mandato: null,
} as unknown as FichaHermano;

const VIGENTE: MandatoSepa = {
  id: 'm1',
  referencia: 'H000007-01',
  fechaFirma: '2024-01-10',
  tipo: 'CORE',
  estado: 'VIGENTE',
  fechaUltimoCobro: null,
  fechaCancelacion: null,
  motivoCancelacion: null,
  observacion: null,
  editable: true,
};

describe('MandatoHermano', () => {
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

  async function abrir(
    mandatos: MandatoSepa[],
    ficha: FichaHermano = FICHA,
    puedeEditar = true,
  ): Promise<ComponentFixture<MandatoHermano>> {
    const f = TestBed.createComponent(MandatoHermano);
    f.componentRef.setInput('ficha', ficha);
    f.componentRef.setInput('puedeEditar', puedeEditar);
    f.detectChanges();
    backend.expectOne(`${HERMANOS}/${ficha.id}/mandatos`).flush(mandatos);
    await estabilizar(f);
    return f;
  }

  async function estabilizar(f: ComponentFixture<MandatoHermano>): Promise<void> {
    await new Promise((r) => setTimeout(r));
    await f.whenStable();
    f.detectChanges();
  }

  const boton = (f: ComponentFixture<MandatoHermano>, texto: string) =>
    Array.from(f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>).find(
      (b) => b.textContent?.includes(texto),
    );

  it('registra un mandato con la referencia propuesta y avisa a la ficha', async () => {
    const f = await abrir([]);
    expect(f.nativeElement.textContent).toContain('censo.mandato.sin_mandato');
    const cambiado = vi.fn();
    f.componentInstance.cambiado.subscribe(cambiado);

    boton(f, 'censo.mandato.registrar')!.click();
    backend
      .expectOne(`${HERMANOS}/h-ana/mandatos/referencia-sugerida`)
      .flush({ referencia: 'H000007-01' });
    await estabilizar(f);
    const referencia = f.nativeElement.querySelector(
      '[formcontrolname="referencia"]',
    ) as HTMLInputElement;
    expect(referencia.value).toBe('H000007-01');

    boton(f, 'censo.mandato.guardar')!.click();
    const alta = backend.expectOne(`${HERMANOS}/h-ana/mandatos`);
    expect(alta.request.method).toBe('POST');
    expect(alta.request.body.referencia).toBe('H000007-01');
    alta.flush(VIGENTE);
    await estabilizar(f);
    backend.expectOne(`${HERMANOS}/h-ana/mandatos`).flush([VIGENTE]);
    await estabilizar(f);
    expect(cambiado).toHaveBeenCalled();
    expect(f.nativeElement.textContent).toContain('censo.mandato.registrado');
    expect(f.nativeElement.textContent).toContain('H000007-01');
  });

  it('sin cuenta no deja registrar y lo explica', async () => {
    const f = await abrir([], { ...FICHA, ibanFinal: null });
    expect(f.nativeElement.textContent).toContain('censo.mandato.sin_cuenta');
    expect(boton(f, 'censo.mandato.registrar')).toBeUndefined();
  });

  it('cancela el vigente con motivo y muestra el historial', async () => {
    const f = await abrir([VIGENTE]);
    boton(f, 'censo.mandato.cancelar')!.click();
    await estabilizar(f);
    boton(f, 'censo.mandato.confirmar_cancelar')!.click();
    // Sin motivo no se envía.
    backend.expectNone(`${HERMANOS}/h-ana/mandatos/m1/cancelacion`);

    const interna = f.componentInstance as unknown as {
      cancelacion: { patchValue: (v: object) => void };
    };
    interna.cancelacion.patchValue({ motivo: 'PETICION_DEUDOR' });
    boton(f, 'censo.mandato.confirmar_cancelar')!.click();
    const cancelar = backend.expectOne(`${HERMANOS}/h-ana/mandatos/m1/cancelacion`);
    expect(cancelar.request.body).toEqual({ motivo: 'PETICION_DEUDOR', observacion: null });
    const cancelado: MandatoSepa = {
      ...VIGENTE,
      estado: 'CANCELADO',
      fechaCancelacion: '2026-12-15',
      motivoCancelacion: 'PETICION_DEUDOR',
      editable: false,
    };
    cancelar.flush(cancelado);
    await estabilizar(f);
    backend.expectOne(`${HERMANOS}/h-ana/mandatos`).flush([cancelado]);
    await estabilizar(f);
    expect(f.nativeElement.textContent).toContain('censo.mandato.anteriores');
    expect(f.nativeElement.textContent).toContain('censo.mandato.motivo_PETICION_DEUDOR');
  });

  it('sin permiso de edición solo se consulta', async () => {
    const f = await abrir([VIGENTE], FICHA, false);
    expect(f.nativeElement.textContent).toContain('H000007-01');
    expect(f.nativeElement.querySelectorAll('button')).toHaveLength(0);
  });

  it('la referencia admite el juego de caracteres de los bancos y nada más', () => {
    expect(PATRON_REFERENCIA.test('H000007-01')).toBe(true);
    expect(PATRON_REFERENCIA.test("A/B?C:D(E).F,G'H+")).toBe(true);
    expect(PATRON_REFERENCIA.test('CON ESPACIO')).toBe(false);
    expect(PATRON_REFERENCIA.test('/EMPIEZA')).toBe(false);
    expect(PATRON_REFERENCIA.test('ACABA/')).toBe(false);
    expect(PATRON_REFERENCIA.test('DOBLE//BARRA')).toBe(false);
    expect(PATRON_REFERENCIA.test('ÑANDÚ')).toBe(false);
    expect(PATRON_REFERENCIA.test('X'.repeat(36))).toBe(false);
  });
});
