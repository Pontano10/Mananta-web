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
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Enfocar, enfocarPorId } from '../../../shared/enfocar/enfocar';
import { errorDe } from '../../../shared/formulario/formulario';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { euros } from '../tesoreria/tesoreria.service';
import { aniosRecientes } from './donativos';
import {
  ConfiguracionDonativos,
  DonativosService,
  REGIMENES,
  RegimenDonativos,
  ResumenCertificados,
} from './donativos.service';
import { NavegacionDonativos } from './navegacion';

/** Certificados anuales de donativos y su configuración (S41). */
@Component({
  selector: 'mn-certificados-donativos',
  imports: [
    Enfocar,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    NavegacionDonativos,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './certificados.html',
  styleUrls: ['../tablon/tablon.scss', '../tesoreria/tesoreria.scss', './donativos.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CertificadosDonativosPagina implements OnInit {
  private readonly servicio = inject(DonativosService);
  private readonly sesion = inject(SesionService);

  protected readonly euros = euros;
  protected readonly errorDe = errorDe;
  /** El ZIP puede tardar: se avisa mientras se prepara (E10). */
  protected readonly preparando = signal(false);
  protected readonly regimenes = REGIMENES;
  protected readonly anios = aniosRecientes();
  protected readonly anio = signal(this.anios[0]);
  protected readonly estado = signal<Estado>('cargando');
  protected readonly resumen = signal<ResumenCertificados | null>(null);
  protected readonly configuracion = signal<ConfiguracionDonativos | null>(null);
  protected readonly editandoConfiguracion = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('DONATIVOS:EDITAR');
  });

  protected readonly formulario = new FormGroup({
    regimen: new FormControl<RegimenDonativos | ''>('', {
      nonNullable: true,
      validators: [Validators.required],
    }),
    destino: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(300)],
    }),
    localidadFirma: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(100)],
    }),
    firmanteNombre: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(150)],
    }),
    firmanteCargo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(100)],
    }),
    contactoNombre: new FormControl('', {
      nonNullable: true,
      validators: [Validators.maxLength(40)],
    }),
    contactoTelefono: new FormControl('', {
      nonNullable: true,
      validators: [Validators.pattern(/^[0-9]{9}$/)],
    }),
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  private cargaActual = 0;

  protected async cargar(): Promise<void> {
    const carga = ++this.cargaActual;
    this.estado.set('cargando');
    try {
      const [configuracion, resumen] = await Promise.all([
        this.servicio.configuracion(),
        this.servicio.resumen(this.anio()),
      ]);
      if (carga !== this.cargaActual) return;
      this.configuracion.set(configuracion);
      this.resumen.set(resumen);
      this.estado.set(resumen.donantes.length ? 'listo' : 'vacio');
    } catch {
      if (carga === this.cargaActual) this.estado.set('error');
    }
  }

  protected elegirAnio(valor: string): void {
    this.anio.set(Number(valor));
    void this.cargar();
  }

  protected abrirConfiguracion(): void {
    const c = this.configuracion();
    this.error.set(null);
    this.aviso.set(null);
    this.formulario.reset({
      regimen: c?.regimen ?? '',
      destino: c?.destino ?? '',
      localidadFirma: c?.localidadFirma ?? '',
      firmanteNombre: c?.firmanteNombre ?? '',
      firmanteCargo: c?.firmanteCargo ?? '',
      contactoNombre: c?.contactoNombre ?? '',
      contactoTelefono: c?.contactoTelefono ?? '',
    });
    this.editandoConfiguracion.set(true);
  }

  protected cerrarConfiguracion(): void {
    this.editandoConfiguracion.set(false);
    enfocarPorId('cert-configurar');
  }

  /** Une los datos presentes con « · » (sin separadores sueltos si falta alguno). */
  protected unir(partes: (string | null | undefined)[]): string {
    return partes.filter((p) => !!p && p.trim()).join(' · ');
  }

  protected async guardarConfiguracion(): Promise<void> {
    if (this.ocupado()) return;
    const v = this.formulario.getRawValue();
    if (this.formulario.invalid || !v.regimen) {
      this.formulario.markAllAsTouched();
      this.error.set('tesoreria.comun.revisa');
      return;
    }
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const guardada = await this.servicio.guardarConfiguracion({
        regimen: v.regimen,
        destino: v.destino.trim(),
        localidadFirma: v.localidadFirma.trim(),
        firmanteNombre: v.firmanteNombre.trim(),
        firmanteCargo: v.firmanteCargo.trim(),
        contactoNombre: v.contactoNombre.trim() || null,
        contactoTelefono: v.contactoTelefono.trim() || null,
        version: this.configuracion()?.version ?? 0,
      });
      this.configuracion.set(guardada);
      this.editandoConfiguracion.set(false);
      this.aviso.set('donativos.certificados.configuracion_guardada');
      enfocarPorId('cert-aviso');
      await this.cargar();
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async descargar(donanteId: string | null): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      if (donanteId) {
        await this.servicio.descargarCertificado(this.anio(), donanteId);
      } else {
        this.preparando.set(true);
        await this.servicio.descargarZip(this.anio());
      }
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    } finally {
      this.preparando.set(false);
      this.ocupado.set(false);
    }
  }
}
