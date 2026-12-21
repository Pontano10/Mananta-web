import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { TramoPlan } from '../../../shared/tramos-plan/tramos-plan';
import { EstadoEntidad, TipoEntidad } from '../entidades/entidades.service';

export { euros } from '../../../shared/tramos-plan/tramos-plan';
export type { TramoPlan } from '../../../shared/tramos-plan/tramos-plan';

export interface Plan {
  id: string;
  nombre: string;
  descripcion: string | null;
  tramos: TramoPlan[];
  entidades: number;
  porDefecto: boolean;
}

export interface FormularioPlan {
  nombre: string;
  descripcion: string | null;
  tramos: TramoPlan[];
}

export interface ConfiguracionSuscripcion {
  diasPrueba: number;
  planPorDefectoId: string | null;
}

/** Cuota de hoy: sin plan, `planId`, `tramo` e `importe` son `null`. */
export interface CuotaMensual {
  planId: string | null;
  planNombre: string | null;
  hermanosActivos: number;
  tramo: number | null;
  importe: number | null;
}

export interface SuscripcionEntidad {
  entidadId: string;
  estado: EstadoEntidad;
  finPrueba: string | null;
  activaDesde: string | null;
  tramos: TramoPlan[];
  cuota: CuotaMensual;
}

export interface FilaResumen {
  id: string;
  nombre: string;
  tipo: TipoEntidad;
  estado: EstadoEntidad;
  cuota: CuotaMensual;
}

export interface ResumenSuscripciones {
  entidades: FilaResumen[];
  totalMensual: number;
  totalEnPrueba: number;
}

const PLANES = '/api/plataforma/planes';
const CONFIGURACION = '/api/plataforma/suscripcion/configuracion';

/** «12,5» o «12.50» → 12.5; `null` si no es un importe de 0 o más con dos decimales como mucho. */
export function importeDeTexto(texto: string): number | null {
  const limpio = texto.trim().replace(/\s|€/g, '');
  if (!/^\d{1,5}([.,]\d{1,2})?$/.test(limpio)) return null;
  return Number(limpio.replace(',', '.'));
}

/** Planes, periodo de prueba y suscripción de las entidades (S38; solo SuperAdmin, lo comprueba el backend). */
@Injectable({ providedIn: 'root' })
export class PlanesService {
  private readonly http = inject(HttpClient);

  listar(): Promise<Plan[]> {
    return firstValueFrom(this.http.get<Plan[]>(PLANES));
  }

  crear(plan: FormularioPlan): Promise<Plan> {
    return firstValueFrom(this.http.post<Plan>(PLANES, plan));
  }

  modificar(id: string, plan: FormularioPlan): Promise<Plan> {
    return firstValueFrom(this.http.put<Plan>(`${PLANES}/${encodeURIComponent(id)}`, plan));
  }

  borrar(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${PLANES}/${encodeURIComponent(id)}`));
  }

  configuracion(): Promise<ConfiguracionSuscripcion> {
    return firstValueFrom(this.http.get<ConfiguracionSuscripcion>(CONFIGURACION));
  }

  configurar(configuracion: ConfiguracionSuscripcion): Promise<ConfiguracionSuscripcion> {
    return firstValueFrom(this.http.put<ConfiguracionSuscripcion>(CONFIGURACION, configuracion));
  }

  resumen(): Promise<ResumenSuscripciones> {
    return firstValueFrom(this.http.get<ResumenSuscripciones>('/api/plataforma/suscripciones'));
  }

  suscripcion(entidad: string): Promise<SuscripcionEntidad> {
    return firstValueFrom(
      this.http.get<SuscripcionEntidad>(
        `/api/plataforma/entidades/${encodeURIComponent(entidad)}/suscripcion`,
      ),
    );
  }

  cambiarPlan(entidad: string, planId: string | null): Promise<SuscripcionEntidad> {
    return firstValueFrom(
      this.http.put<SuscripcionEntidad>(
        `/api/plataforma/entidades/${encodeURIComponent(entidad)}/suscripcion`,
        { planId },
      ),
    );
  }
}
