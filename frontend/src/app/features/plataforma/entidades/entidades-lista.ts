import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { NavegacionPlataforma } from '../navegacion-plataforma';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  ESTADOS_ENTIDAD,
  EntidadListada,
  EntidadesService,
  EstadoEntidad,
  TIPOS_ENTIDAD,
  TipoEntidad,
} from './entidades.service';

const TAMANO_PAGINA = 20;

/** Listado de entidades de la plataforma con búsqueda, filtros y páginas (S08). */
@Component({
  selector: 'mn-entidades-lista',
  imports: [
    EstadoContenido,
    FormsModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    NavegacionPlataforma,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './entidades-lista.html',
  styleUrl: './entidades.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EntidadesListaPagina {
  private readonly servicio = inject(EntidadesService);

  protected readonly tipos = TIPOS_ENTIDAD;
  protected readonly estados = ESTADOS_ENTIDAD;

  protected texto = '';
  protected tipo: TipoEntidad | null = null;
  protected estadoFiltro: EstadoEntidad | null = null;

  protected readonly estado = signal<Estado>('cargando');
  protected readonly entidades = signal<EntidadListada[]>([]);
  protected readonly pagina = signal(0);
  protected readonly total = signal(0);
  protected readonly ultimaPagina = signal(0);

  constructor() {
    void this.cargar(0);
  }

  protected buscar(): void {
    void this.cargar(0);
  }

  protected irA(pagina: number): void {
    void this.cargar(pagina);
  }

  protected async cargar(pagina: number = this.pagina()): Promise<void> {
    this.estado.set('cargando');
    try {
      const resultado = await this.servicio.listar({
        texto: this.texto,
        tipo: this.tipo,
        estado: this.estadoFiltro,
        pagina,
        tamano: TAMANO_PAGINA,
      });
      this.entidades.set(resultado.elementos);
      this.pagina.set(resultado.pagina);
      this.total.set(resultado.total);
      this.ultimaPagina.set(Math.max(0, Math.ceil(resultado.total / resultado.tamano) - 1));
      this.estado.set(resultado.elementos.length === 0 ? 'vacio' : 'listo');
    } catch {
      this.estado.set('error');
    }
  }
}
