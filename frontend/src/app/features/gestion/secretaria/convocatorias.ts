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
import {
  ConvocatoriaResumen,
  ConvocatoriasService,
  ESTADOS_CONVOCATORIA,
  EstadoConvocatoria,
  fechaLarga,
  hora,
} from './convocatorias.service';

/** Convocatorias de Secretaría (S24): de la más reciente a la más antigua, por estado y año. */
@Component({
  selector: 'mn-convocatorias',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatSelectModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './convocatorias.html',
  styleUrls: ['../tablon/tablon.scss', './secretaria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConvocatoriasPagina implements OnInit {
  private readonly servicio = inject(ConvocatoriasService);
  private readonly sesion = inject(SesionService);

  protected readonly estados = ESTADOS_CONVOCATORIA;
  protected readonly fechaLarga = fechaLarga;
  protected readonly hora = hora;
  protected readonly anios = (() => {
    const actual = new Date().getFullYear();
    return [actual + 1, actual, actual - 1, actual - 2, actual - 3];
  })();
  protected readonly estado = signal<Estado>('cargando');
  protected readonly filtroEstado = signal<EstadoConvocatoria | 'TODAS'>('TODAS');
  protected readonly filtroAnio = signal<number | 0>(0);
  protected readonly convocatorias = signal<ConvocatoriaResumen[]>([]);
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

  protected cambiarEstado(valor: EstadoConvocatoria | 'TODAS'): void {
    this.filtroEstado.set(valor);
    this.pagina.set(0);
    void this.cargar();
  }

  protected cambiarAnio(valor: number): void {
    this.filtroAnio.set(valor);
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
      const estado = this.filtroEstado();
      const r = await this.servicio.listar(
        estado === 'TODAS' ? null : estado,
        this.filtroAnio() || null,
        this.pagina(),
      );
      this.convocatorias.set(r.elementos);
      this.total.set(r.total);
      this.tamano.set(r.tamano);
      this.estado.set(r.elementos.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }
}
