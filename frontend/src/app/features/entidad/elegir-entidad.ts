import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { ErrorApi } from '../../core/api/error-api';
import { SesionService } from '../../core/sesion/sesion.service';
import { EntidadResumen } from '../../core/sesion/yo';

/**
 * Elección de la entidad con la que trabajar (S05). Aparece tras entrar si la persona pertenece a
 * varias entidades, y siempre que la entidad activa deja de estar disponible.
 */
@Component({
  selector: 'mn-elegir-entidad',
  imports: [MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './elegir-entidad.html',
  styleUrl: './elegir-entidad.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ElegirEntidadPagina {
  protected readonly sesion = inject(SesionService);
  private readonly router = inject(Router);

  /** Entidad cuyo cambio está en curso (desactiva los botones para no pedirlo dos veces). */
  protected readonly cambiando = signal<string | null>(null);
  /** Clave de traducción del error del último intento. */
  protected readonly error = signal<string | null>(null);

  protected async elegir(entidad: EntidadResumen): Promise<void> {
    if (this.cambiando()) return;
    this.cambiando.set(entidad.id);
    this.error.set(null);
    try {
      await this.sesion.cambiarEntidad(entidad.id);
      await this.router.navigateByUrl('/');
    } catch (e) {
      this.error.set((e as Partial<ErrorApi>).clave ?? 'errores.desconocido');
      // La lista puede haber cambiado (p. ej. una entidad suspendida): se recarga.
      await this.sesion.recargar();
    } finally {
      this.cambiando.set(null);
    }
  }
}
