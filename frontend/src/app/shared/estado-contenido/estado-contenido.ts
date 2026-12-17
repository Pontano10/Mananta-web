import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { TranslatePipe } from '@ngx-translate/core';

export type Estado = 'cargando' | 'vacio' | 'error' | 'listo';

/**
 * Estados comunes de una zona de contenido: cargando, vacía, error (con reintento) o lista. Los
 * cambios se anuncian a los lectores de pantalla (`role="status"` / `role="alert"`).
 */
@Component({
  selector: 'mn-estado-contenido',
  imports: [MatButtonModule, MatProgressSpinnerModule, TranslatePipe],
  templateUrl: './estado-contenido.html',
  styleUrl: './estado-contenido.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EstadoContenido {
  readonly estado = input.required<Estado>();
  /**
   * Clave de traducción del mensaje del estado vacío. Cargando y error llevan siempre su texto por defecto:
   * un fallo de red nunca debe leerse como «no hay recibos» o «no hay morosos».
   */
  readonly mensaje = input<string | null>(null);
  readonly reintentar = output<void>();
}
