import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { Estado, EstadoContenido } from './estado-contenido';

@Component({
  imports: [EstadoContenido],
  template: `<mn-estado-contenido [estado]="estado()" mensaje="tesoreria.moroso.vacio" />`,
})
class Anfitrion {
  readonly estado = signal<Estado>('cargando');
}

describe('Estado del contenido', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideTranslateService({ lang: 'es' })] });
  });

  // Regresión (estabilización E6): con un fallo de red se leía «no hay morosos».
  it('el mensaje propio solo se usa cuando no hay nada; carga y error llevan el suyo', async () => {
    const f = TestBed.createComponent(Anfitrion);
    const texto = () => (f.nativeElement as HTMLElement).textContent ?? '';
    for (const [estado, clave, otra] of [
      ['cargando', 'estado.cargando', 'tesoreria.moroso.vacio'],
      ['error', 'estado.error', 'tesoreria.moroso.vacio'],
      ['vacio', 'tesoreria.moroso.vacio', 'estado.vacio'],
    ] as const) {
      f.componentInstance.estado.set(estado);
      f.detectChanges();
      await f.whenStable();
      expect(texto()).toContain(clave);
      expect(texto()).not.toContain(otra);
    }
    f.componentInstance.estado.set('error');
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[role="alert"]')).not.toBeNull();
  });
});
