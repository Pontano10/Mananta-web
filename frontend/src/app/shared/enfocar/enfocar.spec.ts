import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Enfocar } from './enfocar';

@Component({
  imports: [Enfocar],
  template: `<button id="otro" type="button">Otro</button>
    @if (visible()) {
      <p id="aviso" tabindex="-1" mnEnfocar>Aviso</p>
    }`,
})
class Prueba {
  readonly visible = signal(false);
}

describe('Enfocar', () => {
  it('lleva el foco al elemento cuando aparece', async () => {
    const fixture = TestBed.createComponent(Prueba);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
    expect(document.activeElement?.id).not.toBe('aviso');
    fixture.componentInstance.visible.set(true);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement?.id).toBe('aviso');
    fixture.nativeElement.remove();
  });
});
