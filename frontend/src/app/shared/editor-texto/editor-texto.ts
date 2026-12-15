import {
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  ElementRef,
  SecurityContext,
  afterNextRender,
  forwardRef,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { DomSanitizer } from '@angular/platform-browser';
import { TranslatePipe } from '@ngx-translate/core';

/** Acciones de la barra: las mismas etiquetas que admite el servidor (S21). */
export type ComandoEditor =
  'bold' | 'italic' | 'underline' | 'insertUnorderedList' | 'insertOrderedList' | 'titulo';

interface Boton {
  comando: ComandoEditor;
  clave: string;
  texto: string;
}

const BOTONES: readonly Boton[] = [
  { comando: 'bold', clave: 'editor.negrita', texto: 'N' },
  { comando: 'italic', clave: 'editor.cursiva', texto: 'C' },
  { comando: 'underline', clave: 'editor.subrayado', texto: 'S' },
  { comando: 'titulo', clave: 'editor.titulo', texto: 'T' },
  { comando: 'insertUnorderedList', clave: 'editor.lista', texto: '•' },
  { comando: 'insertOrderedList', clave: 'editor.lista_numerada', texto: '' },
];

/**
 * Editor de texto con formato básico (S21, reutilizable para las actas): negrita, cursiva, subrayado,
 * título, listas y enlaces. Sin librerías externas. El HTML lo sanea siempre el servidor con lista
 * blanca; aquí además se pasa por el saneador de Angular antes de pintarlo. Los atajos de teclado
 * del navegador (Ctrl+B, Ctrl+I, Ctrl+U) funcionan dentro del área.
 */
@Component({
  selector: 'mn-editor-texto',
  imports: [MatButtonModule, TranslatePipe],
  templateUrl: './editor-texto.html',
  styleUrl: './editor-texto.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [
    { provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => EditorTexto), multi: true },
  ],
})
export class EditorTexto implements ControlValueAccessor {
  private readonly documento = inject(DOCUMENT);
  private readonly saneador = inject(DomSanitizer);

  /** Id del área editable (para enlazar la etiqueta y las ayudas). */
  readonly idArea = input.required<string>();
  /** Clave de traducción de la etiqueta visible. */
  readonly etiqueta = input.required<string>();
  /** Ids de los textos de ayuda o error que describen el área. */
  readonly describidoPor = input<string | null>(null);
  readonly invalido = input(false);

  protected readonly botones = BOTONES;
  protected readonly desactivado = signal(false);
  protected readonly pidiendoEnlace = signal(false);
  protected readonly enlaceNoValido = signal(false);

  private readonly areaRef = viewChild<ElementRef<HTMLDivElement>>('area');
  private readonly campoEnlace = viewChild<ElementRef<HTMLInputElement>>('campoEnlace');
  private valorPendiente: string | null = null;
  private seleccionGuardada: Range | null = null;
  private alCambiar: (valor: string) => void = () => undefined;
  private alTocar: () => void = () => undefined;

  constructor() {
    afterNextRender(() => {
      if (this.valorPendiente !== null) {
        this.pintar(this.valorPendiente);
        this.valorPendiente = null;
      }
    });
  }

  writeValue(valor: string | null): void {
    const html = valor ?? '';
    const area = this.areaRef();
    if (!area) {
      this.valorPendiente = html;
      return;
    }
    if (area.nativeElement.innerHTML !== html) this.pintar(html);
  }

  registerOnChange(fn: (valor: string) => void): void {
    this.alCambiar = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.alTocar = fn;
  }

  setDisabledState(desactivado: boolean): void {
    this.desactivado.set(desactivado);
  }

  protected alEscribir(): void {
    this.alCambiar(this.area().nativeElement.innerHTML);
  }

  protected alSalir(): void {
    this.alTocar();
  }

  protected aplicar(comando: ComandoEditor): void {
    if (this.desactivado()) return;
    this.area().nativeElement.focus();
    if (comando === 'titulo') {
      const actual = String(this.documento.queryCommandValue?.('formatBlock') ?? '').toLowerCase();
      this.ejecutar('formatBlock', actual === 'h3' ? 'p' : 'h3');
    } else {
      this.ejecutar(comando);
    }
    this.alEscribir();
  }

  /** Guarda la selección y muestra el campo de la dirección del enlace (sin diálogos del navegador). */
  protected pedirEnlace(): void {
    if (this.desactivado()) return;
    const seleccion = this.documento.getSelection();
    this.seleccionGuardada =
      seleccion && seleccion.rangeCount > 0 ? seleccion.getRangeAt(0).cloneRange() : null;
    this.enlaceNoValido.set(false);
    this.pidiendoEnlace.set(true);
    setTimeout(() => this.campoEnlace()?.nativeElement.focus());
  }

  protected ponerEnlace(direccion: string): void {
    const url = normalizarEnlace(direccion);
    if (!url) {
      this.enlaceNoValido.set(true);
      return;
    }
    this.restaurarSeleccion();
    const seleccion = this.documento.getSelection();
    if (!seleccion || seleccion.isCollapsed) {
      this.ejecutar(
        'insertHTML',
        `<a href="${escaparAtributo(url)}">${escaparTexto(direccion.trim())}</a>`,
      );
    } else {
      this.ejecutar('createLink', url);
    }
    this.cerrarEnlace();
    this.alEscribir();
  }

  protected quitarEnlace(): void {
    this.restaurarSeleccion();
    this.ejecutar('unlink');
    this.cerrarEnlace();
    this.alEscribir();
  }

  protected cerrarEnlace(): void {
    this.pidiendoEnlace.set(false);
    this.enlaceNoValido.set(false);
    this.seleccionGuardada = null;
    this.area().nativeElement.focus();
  }

  /** Área editable (existe desde el primer pintado). */
  private area(): ElementRef<HTMLDivElement> {
    const area = this.areaRef();
    if (!area) throw new Error('El editor aún no se ha pintado');
    return area;
  }

  private restaurarSeleccion(): void {
    const area = this.area().nativeElement;
    area.focus();
    if (!this.seleccionGuardada) return;
    const seleccion = this.documento.getSelection();
    seleccion?.removeAllRanges();
    seleccion?.addRange(this.seleccionGuardada);
  }

  private ejecutar(comando: string, valor?: string): void {
    // execCommand está en desuso, pero sigue siendo la forma compatible de editar con contenteditable
    // en todos los navegadores sin librerías externas.
    this.documento.execCommand?.(comando, false, valor);
  }

  private pintar(html: string): void {
    this.area().nativeElement.innerHTML = this.saneador.sanitize(SecurityContext.HTML, html) ?? '';
  }
}

/** Dirección `https://` o `mailto:` válida; añade `https://` si falta el esquema. `null` si no vale. */
export function normalizarEnlace(direccion: string): string | null {
  const limpia = direccion.trim();
  if (!limpia) return null;
  if (/^mailto:[^\s@]+@[^\s@]+$/i.test(limpia)) return limpia;
  if (/^[^\s@:/]+@[^\s@]+\.[^\s@]+$/.test(limpia)) return `mailto:${limpia}`;
  const conEsquema = /^[a-z][a-z0-9+.-]*:/i.test(limpia) ? limpia : `https://${limpia}`;
  try {
    const url = new URL(conEsquema);
    return url.protocol === 'https:' && url.hostname.includes('.') ? url.toString() : null;
  } catch {
    return null;
  }
}

function escaparAtributo(valor: string): string {
  return valor.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;');
}

function escaparTexto(valor: string): string {
  return valor.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}
