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
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import {
  ActaResumen,
  ActasService,
  ESTADOS_ACTA,
  EstadoActa,
  PendienteActa,
  numeroActa,
} from './actas.service';
import { fechaLarga } from './convocatorias.service';

/**
 * Libro de actas (S25): convocatorias celebradas pendientes de acta, actas por año y estado, y descarga
 * del libro del año en PDF.
 */
@Component({
  selector: 'mn-actas',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatSelectModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './actas.html',
  styleUrls: ['../tablon/tablon.scss', './secretaria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ActasPagina implements OnInit {
  private readonly servicio = inject(ActasService);
  private readonly sesion = inject(SesionService);
  private readonly router = inject(Router);

  protected readonly estados = ESTADOS_ACTA;
  protected readonly fechaLarga = fechaLarga;
  protected readonly numeroActa = numeroActa;
  protected readonly anios = (() => {
    const actual = new Date().getFullYear();
    return [actual, actual - 1, actual - 2, actual - 3, actual - 4];
  })();
  protected readonly estado = signal<Estado>('cargando');
  protected readonly filtroEstado = signal<EstadoActa | 'TODAS'>('TODAS');
  protected readonly filtroAnio = signal<number>(new Date().getFullYear());
  protected readonly actas = signal<ActaResumen[]>([]);
  protected readonly pendientes = signal<PendienteActa[]>([]);
  protected readonly pagina = signal(0);
  protected readonly total = signal(0);
  protected readonly tamano = signal(50);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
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

  protected cambiarEstado(valor: EstadoActa | 'TODAS'): void {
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
      const [pagina, pendientes] = await Promise.all([
        this.servicio.listar(
          this.filtroAnio() || null,
          estado === 'TODAS' ? null : estado,
          this.pagina(),
        ),
        this.servicio.pendientes(),
      ]);
      this.actas.set(pagina.elementos);
      this.total.set(pagina.total);
      this.tamano.set(pagina.tamano);
      this.pendientes.set(pendientes);
      this.estado.set(pagina.elementos.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  /** Crea el acta de una convocatoria celebrada y abre el editor. */
  protected async redactar(p: PendienteActa): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const acta = await this.servicio.crear(p.convocatoriaId);
      await this.router.navigate(['/gestion/secretaria/actas', acta.id]);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async descargarLibro(): Promise<void> {
    const anio = this.filtroAnio();
    if (!anio || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.descargarLibro(anio);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
