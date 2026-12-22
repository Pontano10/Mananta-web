import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { MOTIVOS_DEVOLUCION } from '../../gestion/tesoreria/tesoreria.service';
import { NavegacionPlataforma } from '../navegacion-plataforma';
import {
  AdeudoCobro,
  CobrosService,
  DetalleRemesaCobro,
  euros,
  fechaCorta,
  nombreMes,
} from './cobros.service';
import { hoyMadrid } from './cuotas-lista';

/**
 * Remesa de Mananta (S39): cargos por entidad, descargar el fichero, marcarla como cargada, anularla y marcar un cargo
 * como devuelto.
 */
import { errorDe } from '../../../shared/formulario/formulario';
import { Enfocar, enfocarPorId } from '../../../shared/enfocar/enfocar';
@Component({
  selector: 'mn-remesa-cobro',
  imports: [
    Enfocar,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    NavegacionPlataforma,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './remesa-cobro.html',
  styleUrls: ['../entidades/entidades.scss', '../planes/planes.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RemesaCobroPagina implements OnInit {
  protected readonly errorDe = errorDe;
  private readonly servicio = inject(CobrosService);

  /** Id de la remesa, de la ruta. */
  readonly id = input.required<string>();

  protected readonly estado = signal<Estado>('cargando');
  protected readonly detalle = signal<DetalleRemesaCobro | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly anulando = signal(false);
  /** Confirmación en la página (E9): cargar en el banco, o anular una remesa ya descargada (con su motivo). */
  protected readonly confirmandoCarga = signal(false);
  protected readonly anulacionDescargada = signal<string | null>(null);
  protected readonly devolviendo = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly anulacion = new FormGroup({
    motivo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(300)],
    }),
  });
  protected readonly devolucion = new FormGroup({
    motivo: new FormControl('MS02', { nonNullable: true, validators: [Validators.required] }),
    fecha: new FormControl('', { nonNullable: true }),
  });
  protected readonly motivos = MOTIVOS_DEVOLUCION;
  protected readonly euros = euros;
  protected readonly nombreMes = nombreMes;
  protected readonly fechaCorta = fechaCorta;

  ngOnInit(): void {
    if ((history.state as { generada?: boolean } | null)?.generada) {
      this.aviso.set('plataforma.cobros.remesa.generada_ok');
    }
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.detalle.set(await this.servicio.remesa(this.id()));
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected async descargar(): Promise<void> {
    const d = this.detalle();
    if (!d) return;
    await this.hacer(async () => {
      await this.servicio.fichero(d.remesa.id);
      if (!d.descargada) this.detalle.set(await this.servicio.remesa(d.remesa.id));
    });
  }

  protected pedirCarga(): void {
    this.anulando.set(false);
    this.confirmandoCarga.set(true);
  }

  protected cancelarCarga(): void {
    this.confirmandoCarga.set(false);
    enfocarPorId('boton-cargar');
  }

  protected async cargarEnBanco(): Promise<void> {
    const d = this.detalle();
    if (!d) return;
    await this.hacer(async () => {
      this.detalle.set(await this.servicio.cargar(d.remesa.id));
      this.confirmandoCarga.set(false);
      this.aviso.set('plataforma.cobros.remesa.cargada_ok');
      enfocarPorId('aviso-remesa');
    });
  }

  protected abrirAnulacion(): void {
    this.anulacion.reset();
    this.confirmandoCarga.set(false);
    this.anulacionDescargada.set(null);
    this.anulando.set(true);
  }

  protected cerrarAnulacion(): void {
    this.anulando.set(false);
    this.anulacionDescargada.set(null);
    enfocarPorId('boton-anular');
  }

  protected async anular(): Promise<void> {
    const d = this.detalle();
    if (!d) return;
    if (this.anulacion.invalid) {
      this.anulacion.markAllAsTouched();
      return;
    }
    const motivo = this.anulacion.getRawValue().motivo.trim();
    await this.hacer(async () => {
      try {
        this.detalle.set(await this.servicio.anular(d.remesa.id, motivo));
      } catch (e) {
        if (!esErrorApi(e) || e.codigo !== 'remesa_descargada') throw e;
        // Ya descargada o con la fecha pasada: se pide confirmación expresa en la página.
        this.anulacionDescargada.set(motivo);
        return;
      }
      this.anulada();
    });
  }

  protected async anularDescargada(): Promise<void> {
    const d = this.detalle();
    const motivo = this.anulacionDescargada();
    if (!d || !motivo) return;
    await this.hacer(async () => {
      this.detalle.set(await this.servicio.anular(d.remesa.id, motivo, true));
      this.anulada();
    });
  }

  private anulada(): void {
    this.anulando.set(false);
    this.anulacionDescargada.set(null);
    this.aviso.set('plataforma.cobros.remesa.anulada_ok');
    enfocarPorId('aviso-remesa');
  }

  protected abrirDevolucion(a: AdeudoCobro): void {
    this.devolucion.reset({ motivo: 'MS02', fecha: hoyMadrid() });
    this.devolviendo.set(a.id);
  }

  protected async devolver(a: AdeudoCobro): Promise<void> {
    const d = this.detalle();
    if (!d) return;
    const v = this.devolucion.getRawValue();
    await this.hacer(async () => {
      this.detalle.set(await this.servicio.devolver(d.remesa.id, a.id, v.motivo, v.fecha || null));
      this.devolviendo.set(null);
      this.aviso.set('plataforma.cobros.remesa.devuelto_ok');
    });
  }

  protected meses(a: AdeudoCobro): string {
    return a.meses.map((m) => nombreMes(m)).join(', ');
  }

  private async hacer(accion: () => Promise<void>): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      await accion();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
