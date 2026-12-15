import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../core/api/error-api';
import { aplicarErroresServidor, textoONulo } from '../../shared/formulario/formulario';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { correoValido } from '../plataforma/entidades/invitaciones-entidad';
import {
  CAMPOS_SOLICITUD,
  DatosSolicitud,
  MisDatos,
  PortalService,
  SolicitudPortal,
  claveCampo,
  fechaHora,
} from './portal.service';

/**
 * Solicitud de cambio de mis datos a Secretaría (S20). Con una pendiente, se muestra y se puede anular;
 * si no, un formulario con mis datos actuales que solo envía lo que cambio. El IBAN y el resto van en el
 * comentario.
 */
@Component({
  selector: 'mn-solicitud-cambio',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './solicitud-cambio.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SolicitudCambioPagina implements OnInit {
  private readonly servicio = inject(PortalService);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly claveCampo = claveCampo;
  protected readonly fechaHora = fechaHora;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly mensaje = signal<string | null>(null);
  protected readonly solicitud = signal<SolicitudPortal | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly confirmandoAnular = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly ok = signal<string | null>(null);
  private actuales: MisDatos | null = null;

  protected readonly formulario = this.fb.group({
    email: ['', [correoValido, Validators.maxLength(254)]],
    telefono: ['', [Validators.pattern(/^[0-9 +().-]*$/), Validators.maxLength(30)]],
    direccion: ['', [Validators.maxLength(200)]],
    codigoPostal: ['', [Validators.pattern(/^[0-9A-Za-z -]*$/), Validators.maxLength(10)]],
    localidad: ['', [Validators.maxLength(100)]],
    provincia: ['', [Validators.maxLength(100)]],
    comentario: ['', [Validators.maxLength(1000)]],
  });

  ngOnInit(): void {
    void this.cargar();
  }

  protected get pendiente(): boolean {
    return this.solicitud()?.estado === 'PENDIENTE';
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    this.mensaje.set(null);
    try {
      const [datos, solicitud] = await Promise.all([
        this.servicio.misDatos(),
        this.servicio.solicitud(),
      ]);
      this.actuales = datos;
      this.solicitud.set(solicitud);
      this.formulario.reset({
        email: datos.email ?? '',
        telefono: datos.telefono ?? '',
        direccion: datos.direccion ?? '',
        codigoPostal: datos.codigoPostal ?? '',
        localidad: datos.localidad ?? '',
        provincia: datos.provincia ?? '',
        comentario: '',
      });
      this.estado.set('listo');
    } catch (e) {
      if (esErrorApi(e) && e.codigo === 'sin_ficha') {
        this.mensaje.set('portal.sin_ficha');
        this.estado.set('vacio');
      } else {
        this.estado.set('error');
      }
    }
  }

  /** Solo los campos que cambian; vacío = quitar el dato. */
  protected cambios(): DatosSolicitud {
    const valores = this.formulario.getRawValue();
    const datos: DatosSolicitud = {};
    for (const campo of CAMPOS_SOLICITUD) {
      const nuevo = textoONulo(valores[campo]);
      const actual = textoONulo(this.actuales?.[campo]);
      if (nuevo !== actual) datos[campo] = nuevo ?? '';
    }
    const comentario = textoONulo(valores.comentario);
    if (comentario) datos.comentario = comentario;
    return datos;
  }

  protected async enviar(): Promise<void> {
    this.error.set(null);
    this.ok.set(null);
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      return;
    }
    const datos = this.cambios();
    if (Object.keys(datos).length === 0) {
      this.error.set('portal.solicitud.sin_cambios');
      return;
    }
    this.ocupado.set(true);
    try {
      this.solicitud.set(await this.servicio.pedir(datos));
      this.ok.set('portal.solicitud.enviada');
    } catch (e) {
      if (esErrorApi(e)) {
        const sueltos = aplicarErroresServidor(e.campos, (n) => this.formulario.get(n));
        this.error.set(sueltos.length ? sueltos[0].mensaje : e.clave);
        if (e.codigo === 'solicitud_pendiente') this.solicitud.set(await this.servicio.solicitud());
      } else {
        this.error.set('errores.desconocido');
      }
    } finally {
      this.ocupado.set(false);
    }
  }

  protected pedirAnular(): void {
    this.error.set(null);
    this.ok.set(null);
    this.confirmandoAnular.set(true);
  }

  protected cancelarAnular(): void {
    this.confirmandoAnular.set(false);
  }

  protected async anular(): Promise<void> {
    const s = this.solicitud();
    if (!s || this.ocupado()) return;
    this.ocupado.set(true);
    try {
      await this.servicio.anular(s.id);
      this.confirmandoAnular.set(false);
      this.solicitud.set(await this.servicio.solicitud());
      this.ok.set('portal.solicitud.anulada');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      this.confirmandoAnular.set(false);
    } finally {
      this.ocupado.set(false);
    }
  }

  /** Mensaje de error de un campo. */
  protected errorDe(nombre: keyof typeof this.formulario.controls): string | null {
    const control = this.formulario.controls[nombre];
    if (!control.touched || !control.errors) return null;
    const e = control.errors;
    if (typeof e['servidor'] === 'string') return e['servidor'];
    if (e['email']) return 'plataforma.entidades.error.email';
    return 'plataforma.entidades.error.formato';
  }
}
