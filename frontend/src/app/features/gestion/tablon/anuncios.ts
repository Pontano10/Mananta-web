import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatSelectModule } from '@angular/material/select';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { fechaCorta, fechaHora } from '../../portal/portal.service';
import {
  AnuncioResumen,
  FILTROS_ANUNCIOS,
  FiltroAnuncios,
  TablonService,
  claveEstado,
} from './tablon.service';

/** Anuncios del tablón en Gestión (S21): vigentes primero, con filtro por estado. */
@Component({
  selector: 'mn-anuncios',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatSelectModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './anuncios.html',
  styleUrl: './tablon.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AnunciosPagina implements OnInit {
  private readonly servicio = inject(TablonService);
  private readonly sesion = inject(SesionService);

  protected readonly filtros = FILTROS_ANUNCIOS;
  protected readonly fechaHora = fechaHora;
  protected readonly fechaCorta = fechaCorta;
  protected readonly claveEstado = claveEstado;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly filtro = signal<FiltroAnuncios | 'TODOS'>('VIGENTES');
  protected readonly anuncios = signal<AnuncioResumen[]>([]);
  protected readonly pagina = signal(0);
  protected readonly total = signal(0);
  protected readonly tamano = signal(50);
  protected readonly hayAnterior = computed(() => this.pagina() > 0);
  protected readonly haySiguiente = computed(
    () => (this.pagina() + 1) * this.tamano() < this.total(),
  );
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TABLON:EDITAR');
  });

  ngOnInit(): void {
    void this.cargar();
  }

  protected cambiarFiltro(valor: FiltroAnuncios | 'TODOS'): void {
    this.filtro.set(valor);
    this.pagina.set(0);
    void this.cargar();
  }

  protected irA(delta: number): void {
    this.pagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const filtro = this.filtro();
      const r = await this.servicio.listar(filtro === 'TODOS' ? null : filtro, this.pagina());
      this.anuncios.set(r.elementos);
      this.total.set(r.total);
      this.tamano.set(r.tamano);
      this.estado.set(r.elementos.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }
}
