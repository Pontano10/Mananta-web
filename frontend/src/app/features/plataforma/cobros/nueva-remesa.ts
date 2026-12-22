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
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { NavegacionPlataforma } from '../navegacion-plataforma';
import {
  CobrosService,
  ConfiguracionCobros,
  VistaPreviaCobro,
  euros,
  fechaCorta,
  nombreMes,
} from './cobros.service';

/**
 * Nueva remesa de Mananta (S39): mes y fecha de cobro, vista previa con un cargo por entidad y las que no entran, y
 * generar. Se pueden desmarcar entidades; el servidor recalcula y exige el mismo total.
 */
import { errorDe } from '../../../shared/formulario/formulario';
@Component({
  selector: 'mn-nueva-remesa-cobro',
  imports: [
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    NavegacionPlataforma,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './nueva-remesa.html',
  styleUrls: ['../entidades/entidades.scss', '../planes/planes.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NuevaRemesaCobroPagina implements OnInit {
  protected readonly errorDe = errorDe;
  private readonly servicio = inject(CobrosService);
  private readonly router = inject(Router);

  protected readonly configuracion = signal<ConfiguracionCobros | null>(null);
  protected readonly vista = signal<VistaPreviaCobro | null>(null);
  protected readonly excluidas = signal<ReadonlySet<string>>(new Set());
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly formulario = new FormGroup({
    mes: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
    fechaCobro: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
  });
  protected readonly euros = euros;
  protected readonly nombreMes = nombreMes;
  protected readonly fechaCorta = fechaCorta;

  /** Total de lo marcado: es el que se manda como esperado al generar. */
  protected readonly total = computed(() => {
    const v = this.vista();
    if (!v) return 0;
    const fuera = this.excluidas();
    const centimos = v.cargos
      .filter((c) => !fuera.has(c.entidadId))
      .reduce((suma, c) => suma + Math.round(c.importe * 100), 0);
    return centimos / 100;
  });
  protected readonly marcados = computed(
    () => this.vista()?.cargos.filter((c) => !this.excluidas().has(c.entidadId)).length ?? 0,
  );

  ngOnInit(): void {
    void this.cargarConfiguracion();
  }

  protected async cargarConfiguracion(): Promise<void> {
    this.error.set(null);
    try {
      const c = await this.servicio.configuracion();
      this.configuracion.set(c);
      this.formulario.reset({ mes: c.mesSugerido, fechaCobro: c.fechaSugerida });
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    }
  }

  protected async verVistaPrevia(): Promise<void> {
    if (this.ocupado()) return;
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      return;
    }
    const v = this.formulario.getRawValue();
    this.ocupado.set(true);
    this.error.set(null);
    this.vista.set(null);
    try {
      this.vista.set(await this.servicio.vistaPrevia(v.mes, v.fechaCobro));
      this.excluidas.set(new Set());
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }

  protected alternar(entidad: string, incluida: boolean): void {
    const nuevo = new Set(this.excluidas());
    if (incluida) nuevo.delete(entidad);
    else nuevo.add(entidad);
    this.excluidas.set(nuevo);
  }

  protected async generar(): Promise<void> {
    const v = this.vista();
    if (!v || this.ocupado() || this.marcados() === 0) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const detalle = await this.servicio.generar(
        v.mes,
        v.fechaCobro,
        [...this.excluidas()],
        this.total(),
      );
      await this.router.navigate(['/plataforma/cobros/remesas', detalle.remesa.id], {
        state: { generada: true },
      });
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
      if (esErrorApi(e) && e.codigo === 'cuotas_cambiadas') this.vista.set(null);
    } finally {
      this.ocupado.set(false);
    }
  }
}
