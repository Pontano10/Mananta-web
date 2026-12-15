import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { provideTranslateService } from '@ngx-translate/core';
import { EditorTexto, normalizarEnlace } from './editor-texto';

@Component({
  imports: [EditorTexto, ReactiveFormsModule],
  template: `<mn-editor-texto
    idArea="cuerpo"
    etiqueta="tablon.campo.cuerpo"
    [formControl]="control"
  />`,
})
class Anfitrion {
  readonly control = new FormControl(
    '<p>Hola <strong>hermanos</strong><script>alert(1)</script></p>',
  );
}

describe('Editor de texto', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideTranslateService({ lang: 'es' })] });
  });

  it('pinta el valor saneado y avisa de lo que se escribe', async () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    await f.whenStable();
    const area = f.nativeElement.querySelector('#cuerpo') as HTMLDivElement;
    expect(area.getAttribute('role')).toBe('textbox');
    expect(area.getAttribute('contenteditable')).toBe('true');
    expect(area.innerHTML).toContain('<strong>hermanos</strong>');
    expect(area.innerHTML).not.toContain('script');

    area.innerHTML = '<p>Nuevo</p>';
    area.dispatchEvent(new Event('input'));
    expect(f.componentInstance.control.value).toBe('<p>Nuevo</p>');

    f.componentInstance.control.setValue('<p>Desde fuera</p>');
    expect(area.innerHTML).toBe('<p>Desde fuera</p>');
  });

  it('la barra tiene botones con nombre accesible y se desactiva con el control', async () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    await f.whenStable();
    const botones = Array.from(
      f.nativeElement.querySelectorAll('[role="toolbar"] button') as NodeListOf<HTMLButtonElement>,
    );
    expect(botones.map((b) => b.getAttribute('aria-label'))).toEqual([
      'editor.negrita',
      'editor.cursiva',
      'editor.subrayado',
      'editor.titulo',
      'editor.lista',
      'editor.lista_numerada',
      'editor.enlace',
    ]);
    f.componentInstance.control.disable();
    f.detectChanges();
    expect(botones.every((b) => b.disabled)).toBe(true);
    expect(f.nativeElement.querySelector('#cuerpo').getAttribute('contenteditable')).toBe('false');
  });

  it('el enlace se pide en un campo propio y rechaza direcciones no seguras', async () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    await f.whenStable();
    (f.nativeElement.querySelector('button.enlace') as HTMLButtonElement).click();
    f.detectChanges();
    const campo = f.nativeElement.querySelector('#cuerpo-enlace') as HTMLInputElement;
    expect(campo).not.toBeNull();
    campo.value = 'javascript:alert(1)';
    campo.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('editor.enlace_no_valido');
    campo.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    f.detectChanges();
    expect(f.nativeElement.querySelector('#cuerpo-enlace')).toBeNull();
  });

  it('normaliza las direcciones de los enlaces', () => {
    expect(normalizarEnlace('ejemplo.org/cabildo')).toBe('https://ejemplo.org/cabildo');
    expect(normalizarEnlace('https://ejemplo.org')).toBe('https://ejemplo.org/');
    expect(normalizarEnlace('secretaria@ejemplo.org')).toBe('mailto:secretaria@ejemplo.org');
    expect(normalizarEnlace('mailto:a@b.org')).toBe('mailto:a@b.org');
    expect(normalizarEnlace('http://ejemplo.org')).toBeNull();
    expect(normalizarEnlace('javascript:alert(1)')).toBeNull();
    expect(normalizarEnlace('data:text/html,x')).toBeNull();
    expect(normalizarEnlace('   ')).toBeNull();
    expect(normalizarEnlace('localhost')).toBeNull();
  });
});
