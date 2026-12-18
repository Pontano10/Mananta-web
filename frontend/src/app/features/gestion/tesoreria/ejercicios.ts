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
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { Ejercicio, LibroService } from './libro.service';
import { euros, fechaCorta } from './tesoreria.service';
import { Enfocar } from '../../../shared/enfocar/enfocar';

/** Ejercicios contables con su resultado y saldos, y cierre con confirmación escrita (S33). */
@Component({
  selector: 'mn-ejercicios',
  imports: [Enfocar, EstadoContenido, MatButtonModule, RouterLink, TranslatePipe],
  templateUrl: './ejercicios.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EjerciciosPagina implements OnInit {
  private readonly servicio = inject(LibroService);
  private readonly sesion = inject(SesionService);

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly ejercicios = signal<Ejercicio[]>([]);
  protected readonly cerrando = signal<Ejercicio | null>(null);
  protected readonly confirmacion = signal('');
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly confirmacionCorrecta = computed(() => {
    const e = this.cerrando();
    return (
      !!e &&
      this.confirmacion().trim().replace(/\s+/g, ' ').toUpperCase() === e.confirmacion.toUpperCase()
    );
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const lista = await this.servicio.ejercicios();
      this.ejercicios.set(lista);
      this.estado.set(lista.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected abrirCierre(e: Ejercicio): void {
    this.error.set(null);
    this.aviso.set(null);
    this.confirmacion.set('');
    this.cerrando.set(e);
  }

  protected async cerrar(): Promise<void> {
    const e = this.cerrando();
    if (!e || this.ocupado() || !this.confirmacionCorrecta()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.cerrar(e.ejercicio, this.confirmacion().trim());
      this.cerrando.set(null);
      this.aviso.set('tesoreria.ejercicios.cerrado_ok');
      await this.cargar();
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
