import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import {
  ImportacionService,
  InformeImportacion,
  ResultadoImportacion,
  informeDeError,
} from './importacion.service';

/** Tamaño máximo del fichero (lo comprueba también el servidor). */
export const TAMANO_MAXIMO = 5 * 1024 * 1024;
/** Errores que se enseñan en pantalla; el resto se resume. */
export const ERRORES_VISIBLES = 200;

/**
 * Importación del censo (S18) en tres pasos: descargar la plantilla, subir el fichero (se valida sin
 * guardar nada) e importar. Con un solo error no se importa nada y se explica cada uno por fila y columna.
 */
@Component({
  selector: 'mn-importar-censo',
  imports: [MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './importar-censo.html',
  styleUrl: './importar-censo.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ImportarCensoPagina {
  private readonly servicio = inject(ImportacionService);

  protected readonly fichero = signal<File | null>(null);
  protected readonly informe = signal<InformeImportacion | null>(null);
  protected readonly resultado = signal<ResultadoImportacion | null>(null);
  protected readonly ocupado = signal<'validando' | 'importando' | 'plantilla' | null>(null);
  protected readonly confirmando = signal(false);
  protected readonly error = signal<{ clave: string; detalle?: string } | null>(null);

  protected readonly erroresVisibles = computed(
    () => this.informe()?.errores.slice(0, ERRORES_VISIBLES) ?? [],
  );
  protected readonly erroresOcultos = computed(() => {
    const informe = this.informe();
    return informe ? Math.max(0, informe.errores.length - ERRORES_VISIBLES) : 0;
  });
  protected readonly nuevas = computed(
    () => this.informe()?.vistaPrevia.filter((f) => f.resultado === 'NUEVA') ?? [],
  );
  protected readonly puedeImportar = computed(() => {
    const informe = this.informe();
    return !!informe && informe.conErrores === 0 && informe.nuevas > 0 && !this.resultado();
  });

  protected async plantilla(): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set('plantilla');
    this.error.set(null);
    try {
      await this.servicio.descargarPlantilla();
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.ocupado.set(null);
    }
  }

  protected async elegir(evento: Event): Promise<void> {
    const entrada = evento.target as HTMLInputElement;
    const fichero = entrada.files?.[0] ?? null;
    this.reiniciar();
    if (!fichero) return;
    if (fichero.size > TAMANO_MAXIMO) {
      this.error.set({ clave: 'errores.fichero_demasiado_grande' });
      entrada.value = '';
      return;
    }
    this.fichero.set(fichero);
    await this.validar();
  }

  protected async validar(): Promise<void> {
    const fichero = this.fichero();
    if (!fichero || this.ocupado()) return;
    this.ocupado.set('validando');
    this.error.set(null);
    try {
      this.informe.set(await this.servicio.validar(fichero));
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.ocupado.set(null);
    }
  }

  protected pedirConfirmacion(): void {
    this.confirmando.set(true);
  }

  protected cancelar(): void {
    this.confirmando.set(false);
  }

  protected async importar(): Promise<void> {
    const fichero = this.fichero();
    const informe = this.informe();
    if (!fichero || !informe || this.ocupado()) return;
    this.ocupado.set('importando');
    this.error.set(null);
    try {
      this.resultado.set(await this.servicio.importar(fichero, informe.huella));
    } catch (e) {
      this.mostrarError(e);
      if (esErrorApi(e)) {
        const nuevo = informeDeError(e.cuerpo);
        if (nuevo) this.informe.set(nuevo);
        if (e.codigo === 'fichero_distinto') this.informe.set(null);
      }
    } finally {
      this.confirmando.set(false);
      this.ocupado.set(null);
    }
  }

  private reiniciar(): void {
    this.fichero.set(null);
    this.informe.set(null);
    this.resultado.set(null);
    this.confirmando.set(false);
    this.error.set(null);
  }

  private mostrarError(e: unknown): void {
    if (esErrorApi(e)) {
      const conDetalle = e.codigo === 'fichero_no_valido' && e.detalle !== undefined;
      this.error.set({ clave: e.clave, detalle: conDetalle ? e.detalle : undefined });
    } else {
      this.error.set({ clave: 'errores.desconocido' });
    }
  }
}
