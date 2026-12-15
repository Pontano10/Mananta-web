import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { fechaCorta, fechaHora } from './portal.service';
import { AnuncioPortalResumen, TablonPortalService } from './tablon-portal.service';

/** Tablón de anuncios de mi portal (S21): los vigentes dirigidos a mí, del más reciente al más antiguo. */
@Component({
  selector: 'mn-tablon-portal',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './tablon.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TablonPortalPagina implements OnInit {
  private readonly servicio = inject(TablonPortalService);

  protected readonly fechaHora = fechaHora;
  protected readonly fechaCorta = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly anuncios = signal<AnuncioPortalResumen[]>([]);
  protected readonly pagina = signal(0);
  protected readonly total = signal(0);
  protected readonly tamano = signal(20);
  protected readonly hayAnterior = computed(() => this.pagina() > 0);
  protected readonly haySiguiente = computed(
    () => (this.pagina() + 1) * this.tamano() < this.total(),
  );

  ngOnInit(): void {
    void this.cargar();
  }

  protected irA(delta: number): void {
    this.pagina.update((p) => Math.max(0, p + delta));
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const r = await this.servicio.listar(this.pagina());
      this.anuncios.set(r.elementos);
      this.total.set(r.total);
      this.tamano.set(r.tamano);
      this.estado.set(r.elementos.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }
}
