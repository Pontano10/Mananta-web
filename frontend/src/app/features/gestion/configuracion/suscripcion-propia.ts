import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { TramoPlan, TramosPlan, euros } from '../../../shared/tramos-plan/tramos-plan';

/** Suscripción de la entidad activa tal como la devuelve `GET /api/entidad/suscripcion` (S38). */
export interface SuscripcionPropia {
  estado: 'PRUEBA' | 'ACTIVA' | 'SOLO_LECTURA' | 'SUSPENDIDA';
  finPrueba: string | null;
  activaDesde: string | null;
  tramos: TramoPlan[];
  cuota: {
    planNombre: string | null;
    hermanosActivos: number;
    tramo: number | null;
    importe: number | null;
  };
}

/**
 * Bloque de solo lectura «Suscripción a Mananta» en la configuración de la entidad (S38): estado, fin de la prueba,
 * plan, hermanos activos y cuota mensual. Si falla, no molesta al resto de la página: solo avisa aquí.
 */
@Component({
  selector: 'mn-suscripcion-propia',
  imports: [TramosPlan, TranslatePipe],
  templateUrl: './suscripcion-propia.html',
  styleUrl: './configuracion.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SuscripcionPropiaBloque implements OnInit {
  private readonly http = inject(HttpClient);

  protected readonly suscripcion = signal<SuscripcionPropia | null>(null);
  protected readonly error = signal(false);
  protected readonly euros = euros;

  ngOnInit(): void {
    void this.cargar();
  }

  private async cargar(): Promise<void> {
    try {
      this.suscripcion.set(
        await firstValueFrom(this.http.get<SuscripcionPropia>('/api/entidad/suscripcion')),
      );
    } catch {
      this.error.set(true);
    }
  }
}
