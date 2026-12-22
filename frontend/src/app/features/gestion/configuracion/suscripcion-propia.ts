import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { TranslatePipe } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { TramoPlan, TramosPlan, euros } from '../../../shared/tramos-plan/tramos-plan';
import { fechaCorta, nombreMes } from '../../plataforma/cobros/cobros.service';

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
  /** Impago abierto de la entidad (S40), si tiene. */
  impago: {
    inicio: string;
    cuotas: number;
    importe: number;
    limite: string;
    soloLectura: string | null;
    suspendida: string | null;
  } | null;
}

/** Domiciliación y cuotas de la entidad activa, `GET /api/entidad/suscripcion/cobros` (S39). */
export interface CobrosPropios {
  mandato: {
    referencia: string;
    titular: string;
    ibanFinal: string;
    fechaFirma: string;
    estado: 'VIGENTE' | 'CANCELADO';
  } | null;
  acreedorNombre: string | null;
  acreedorIdentificador: string | null;
  cuotas: {
    id: string;
    mes: string;
    importe: number;
    estado: 'PENDIENTE' | 'REMESADA' | 'COBRADA' | 'DEVUELTA' | 'ANULADA';
    fechaCobro: string | null;
  }[];
}

/**
 * Bloque de solo lectura «Suscripción a Mananta» en la configuración de la entidad (S38): estado, fin de la prueba,
 * plan, hermanos activos y cuota mensual; y su domiciliación con Mananta y sus últimas cuotas (S39). Si falla, no
 * molesta al resto de la página: solo avisa aquí.
 */
@Component({
  selector: 'mn-suscripcion-propia',
  imports: [EstadoContenido, TramosPlan, TranslatePipe],
  templateUrl: './suscripcion-propia.html',
  styleUrl: './configuracion.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SuscripcionPropiaBloque implements OnInit {
  private readonly http = inject(HttpClient);

  protected readonly suscripcion = signal<SuscripcionPropia | null>(null);
  protected readonly estado = signal<Estado>('cargando');
  protected readonly cobros = signal<CobrosPropios | null>(null);
  protected readonly euros = euros;
  protected readonly nombreMes = nombreMes;
  protected readonly fechaCorta = fechaCorta;

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      // La domiciliación es un añadido: si falla, se sigue viendo la suscripción.
      const cobros = firstValueFrom(
        this.http.get<CobrosPropios>('/api/entidad/suscripcion/cobros'),
      ).catch(() => null);
      this.suscripcion.set(
        await firstValueFrom(this.http.get<SuscripcionPropia>('/api/entidad/suscripcion')),
      );
      this.cobros.set(await cobros);
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }
}
