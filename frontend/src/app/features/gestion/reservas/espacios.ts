import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { TerminologiaService } from '../../../core/terminologia/terminologia';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { EspacioFormulario } from './espacio-formulario';
import { DatosEspacio, Espacio, ReservasService } from './reservas.service';

/** Espacios reservables de la entidad (S36): lista, alta y archivados. */
@Component({
  selector: 'mn-espacios',
  imports: [EspacioFormulario, EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './espacios.html',
  styleUrls: ['../tablon/tablon.scss', '../tesoreria/tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EspaciosPagina implements OnInit {
  private readonly servicio = inject(ReservasService);
  private readonly sesion = inject(SesionService);
  private readonly terminologia = inject(TerminologiaService);
  private readonly router = inject(Router);

  protected readonly estado = signal<Estado>('cargando');
  protected readonly espacios = signal<Espacio[]>([]);
  protected readonly archivados = signal(false);
  protected readonly creando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  /** Solicitudes de reserva pendientes (S37). */
  protected readonly pendientes = signal<number | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('RESERVAS:EDITAR');
  });
  /** Sin espacios todavía, se propone el nombre de la sede («Cuartel», «Casa hermandad» o el propio). */
  protected readonly nombrePropuesto = computed(() =>
    this.espacios().length ? '' : this.terminologia.texto('sede', { mayuscula: true }),
  );

  async ngOnInit(): Promise<void> {
    void this.servicio.pendientes().then(
      (n) => this.pendientes.set(n),
      () => this.pendientes.set(null),
    );
    await this.cargar();
  }

  private cargaActual = 0;

  protected async cargar(): Promise<void> {
    const carga = ++this.cargaActual;
    this.estado.set('cargando');
    try {
      const lista = await this.servicio.espacios(this.archivados());
      if (carga !== this.cargaActual) return;
      this.espacios.set(lista);
      this.estado.set(lista.length ? 'listo' : 'vacio');
    } catch {
      if (carga === this.cargaActual) this.estado.set('error');
    }
  }

  protected verArchivados(si: boolean): void {
    this.archivados.set(si);
    void this.cargar();
  }

  protected abrirAlta(): void {
    this.error.set(null);
    this.creando.set(true);
  }

  protected async crear(datos: DatosEspacio): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const nuevo = await this.servicio.crear(datos);
      this.creando.set(false);
      await this.router.navigate(['/gestion/reservas/espacios', nuevo.id], {
        state: { aviso: 'reservas.espacios.creado' },
      });
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
