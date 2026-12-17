import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { CobroForm } from './cobro-form';
import { Cobro, DetalleRecibo, TesoreriaService, euros, fechaCorta } from './tesoreria.service';

type Accion = 'cobrar' | 'anular_recibo' | { cobro: Cobro } | null;

/** Detalle de un recibo con sus cobros; cobrar, anular cobros y anular el recibo (S29). */
@Component({
  selector: 'mn-recibo',
  imports: [
    CobroForm,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './recibo.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReciboPagina implements OnInit {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly traductor = inject(TranslateService);

  protected readonly euros = euros;
  protected readonly fechaCorta = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly detalle = signal<DetalleRecibo | null>(null);
  protected readonly accion = signal<Accion>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly motivo = new FormGroup({
    texto: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(300)],
    }),
  });

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });
  protected readonly cobrable = computed(() => {
    const e = this.detalle()?.recibo.estado;
    return e === 'PENDIENTE' || e === 'PARCIAL' || e === 'DEVUELTO';
  });
  protected readonly cobrando = computed(() => this.accion() === 'cobrar');
  protected readonly anulandoRecibo = computed(() => this.accion() === 'anular_recibo');
  protected readonly cobroAAnular = computed(() => {
    const a = this.accion();
    return a !== null && typeof a === 'object' ? a.cobro : null;
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  /**
   * `refrescar`: tras cobrar o anular se actualizan los datos sin pasar por «cargando», para no perder el
   * foco ni el aviso de lo hecho.
   */
  protected async cargar(refrescar = false): Promise<void> {
    const id = this.ruta.snapshot.paramMap.get('id');
    if (!id) {
      this.estado.set('error');
      return;
    }
    if (!refrescar) this.estado.set('cargando');
    try {
      this.detalle.set(await this.servicio.detalleRecibo(id));
      this.estado.set('listo');
    } catch (e) {
      this.estado.set(esErrorApi(e) && e.estado === 404 ? 'vacio' : 'error');
    }
  }

  protected abrir(accion: Accion): void {
    this.accion.set(accion);
    this.error.set(null);
    this.aviso.set(null);
    this.motivo.reset();
    if (accion === 'anular_recibo' || (accion !== null && typeof accion === 'object')) {
      // El formulario aparece lejos del botón: se lleva el foco a su título para que se vea qué se anula.
      setTimeout(() => document.getElementById('titulo-anular')?.focus());
    }
  }

  protected async cobrado(importe: number): Promise<void> {
    this.accion.set(null);
    this.aviso.set(
      this.traductor.instant('tesoreria.cobro.registrado', { importe: euros(importe) }),
    );
    await this.cargar(true);
  }

  protected async confirmarAnulacion(): Promise<void> {
    const d = this.detalle();
    const accion = this.accion();
    if (!d || !accion || this.ocupado() || this.motivo.invalid) return;
    const motivo = this.motivo.controls.texto.value.trim();
    if (!motivo) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      if (accion === 'anular_recibo') {
        await this.servicio.anularRecibo(d.recibo.id, motivo, d.recibo.version);
        this.aviso.set(this.traductor.instant('tesoreria.anular.recibo_anulado'));
      } else if (typeof accion === 'object') {
        await this.servicio.anularCobro(accion.cobro.id, motivo);
        this.aviso.set(this.traductor.instant('tesoreria.anular.cobro_anulado'));
      }
      this.accion.set(null);
      await this.cargar(true);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async descargar(): Promise<void> {
    const d = this.detalle();
    if (!d || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.servicio.pdfRecibo(d.recibo.id);
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}
