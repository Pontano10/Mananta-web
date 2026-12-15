import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/** Listas que edita la entidad: sus cargos y sus actos propios (S11) y sus perfiles personalizados (S12). */
export type Catalogo = 'cargos' | 'actos' | 'personalizados' | 'categorias';

export interface ElementoCatalogo {
  id: string;
  nombre: string;
  /** Solo en las categorías de cuota (S17). */
  activa?: boolean;
  porDefecto?: boolean;
  hermanos?: number;
}

const API: Record<Catalogo, string> = {
  cargos: '/api/entidad/cargos',
  actos: '/api/entidad/actos',
  personalizados: '/api/entidad/perfiles-personalizados',
  categorias: '/api/censo/categorias',
};

@Injectable({ providedIn: 'root' })
export class CatalogosService {
  private readonly http = inject(HttpClient);

  listar(catalogo: Catalogo): Promise<ElementoCatalogo[]> {
    return firstValueFrom(this.http.get<ElementoCatalogo[]>(API[catalogo]));
  }

  crear(catalogo: Catalogo, nombre: string): Promise<ElementoCatalogo> {
    return firstValueFrom(this.http.post<ElementoCatalogo>(API[catalogo], { nombre }));
  }

  renombrar(catalogo: Catalogo, id: string, nombre: string): Promise<ElementoCatalogo> {
    return firstValueFrom(
      this.http.put<ElementoCatalogo>(`${API[catalogo]}/${encodeURIComponent(id)}`, { nombre }),
    );
  }

  borrar(catalogo: Catalogo, id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${API[catalogo]}/${encodeURIComponent(id)}`));
  }

  /** Categorías de cuota (S17): activar o desactivar. */
  activar(catalogo: Catalogo, id: string, activa: boolean): Promise<ElementoCatalogo> {
    return firstValueFrom(
      this.http.put<ElementoCatalogo>(`${API[catalogo]}/${encodeURIComponent(id)}/activa`, {
        activa,
      }),
    );
  }

  /** Categorías de cuota (S17): la que se propone en las altas. Devuelve la lista completa. */
  marcarPorDefecto(catalogo: Catalogo, id: string): Promise<ElementoCatalogo[]> {
    return firstValueFrom(
      this.http.put<ElementoCatalogo[]>(
        `${API[catalogo]}/${encodeURIComponent(id)}/por-defecto`,
        {},
      ),
    );
  }

  ordenar(catalogo: Catalogo, ids: string[]): Promise<ElementoCatalogo[]> {
    return firstValueFrom(this.http.put<ElementoCatalogo[]>(`${API[catalogo]}/orden`, { ids }));
  }
}
