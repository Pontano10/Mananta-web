import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Confirmacion, EstadoConvocatoria } from '../gestion/secretaria/convocatorias.service';

/** Una de mis convocatorias. En la lista, `puntos` llega vacío. */
export interface ConvocatoriaPortal {
  id: string;
  titulo: string;
  tipoActo: string | null;
  fecha: string;
  horaPrimera: string;
  horaSegunda: string | null;
  primera: string;
  lugar: string | null;
  observaciones: string | null;
  puntos: string[];
  estado: EstadoConvocatoria;
  miConfirmacion: Confirmacion | null;
  puedeConfirmar: boolean;
}

export interface MisConvocatorias {
  proximas: ConvocatoriaPortal[];
  pasadas: ConvocatoriaPortal[];
}

const API = '/api/portal/convocatorias';

/** Mis convocatorias en el portal (S24): el servidor decide en cuáles estoy convocado. */
@Injectable({ providedIn: 'root' })
export class ConvocatoriasPortalService {
  private readonly http = inject(HttpClient);

  mias(): Promise<MisConvocatorias> {
    return firstValueFrom(this.http.get<MisConvocatorias>(API));
  }

  detalle(id: string): Promise<ConvocatoriaPortal> {
    return firstValueFrom(this.http.get<ConvocatoriaPortal>(`${API}/${encodeURIComponent(id)}`));
  }

  confirmar(id: string, confirmacion: Confirmacion): Promise<ConvocatoriaPortal> {
    return firstValueFrom(
      this.http.put<ConvocatoriaPortal>(`${API}/${encodeURIComponent(id)}/confirmacion`, {
        confirmacion,
      }),
    );
  }
}
