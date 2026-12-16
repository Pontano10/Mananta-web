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
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { fechaLarga } from './convocatorias.service';
import { fechaHora } from '../../portal/portal.service';
import { EnvioResumen, EnviosService } from './envios.service';

/** Registro de envíos con enlace seguro (S26): del más reciente al más antiguo. */
@Component({
  selector: 'mn-envios',
  imports: [EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './envios.html',
  styleUrls: ['../tablon/tablon.scss', './secretaria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EnviosPagina implements OnInit {
  private readonly servicio = inject(EnviosService);
  private readonly sesion = inject(SesionService);

  protected readonly fechaLarga = fechaLarga;
  protected readonly fechaHora = fechaHora;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly envios = signal<EnvioResumen[]>([]);
  protected readonly pagina = signal(0);
  protected readonly total = signal(0);
  protected readonly tamano = signal(50);
  protected readonly hayAnterior = computed(() => this.pagina() > 0);
  protected readonly haySiguiente = computed(
    () => (this.pagina() + 1) * this.tamano() < this.total(),
  );
  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('SECRETARIA:EDITAR');
  });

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
      const pagina = await this.servicio.listar(this.pagina());
      this.envios.set(pagina.elementos);
      this.total.set(pagina.total);
      this.tamano.set(pagina.tamano);
      this.estado.set(pagina.elementos.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }
}
