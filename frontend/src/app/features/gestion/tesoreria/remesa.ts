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
import { DetalleRemesa, TesoreriaService, euros, fechaCorta } from './tesoreria.service';

/** Detalle de una remesa: cargos, descargas, marcar como cargada y anular (S30). */
@Component({
  selector: 'mn-remesa',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './remesa.html',
  styleUrls: ['../tablon/tablon.scss', './tesoreria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RemesaPagina implements OnInit {
  private readonly servicio = inject(TesoreriaService);
  private readonly sesion = inject(SesionService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly traductor = inject(TranslateService);

  protected readonly euros = euros;
  protected readonly fecha = fechaCorta;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly remesa = signal<DetalleRemesa | null>(null);
  protected readonly anulando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly formulario = new FormGroup({
    motivo: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(300)],
    }),
  });

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('TESORERIA:EDITAR');
  });

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    const id = this.ruta.snapshot.paramMap.get('id');
    if (!id) {
      this.estado.set('error');
      return;
    }
    this.estado.set('cargando');
    try {
      this.remesa.set(await this.servicio.remesa(id));
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected fechaHora(instante: string | null): string {
    return instante
      ? new Intl.DateTimeFormat('es-ES', {
          dateStyle: 'short',
          timeStyle: 'short',
          timeZone: 'Europe/Madrid',
        }).format(new Date(instante))
      : '';
  }

  protected async descargar(tipo: 'XML' | 'XLSX' | 'PDF'): Promise<void> {
    const r = this.remesa();
    if (!r || this.ocupado()) return;
    await this.hacer(async () => {
      if (tipo === 'XML') await this.servicio.ficheroRemesa(r.id);
      else await this.servicio.relacionRemesa(r.id, tipo);
    });
  }

  protected async cargarEnBanco(): Promise<void> {
    const r = this.remesa();
    if (!r || this.ocupado()) return;
    if (!window.confirm(this.traductor.instant('tesoreria.remesas.confirmar_cargar'))) return;
    await this.hacer(async () => {
      this.remesa.set(await this.servicio.cargarRemesa(r.id));
      this.aviso.set('tesoreria.remesas.cargada_ok');
    });
  }

  protected abrirAnulacion(): void {
    this.formulario.reset();
    this.error.set(null);
    this.anulando.set(true);
  }

  protected async anular(): Promise<void> {
    const r = this.remesa();
    if (!r || this.ocupado()) return;
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      return;
    }
    await this.hacer(async () => {
      this.remesa.set(await this.servicio.anularRemesa(r.id, this.formulario.getRawValue().motivo));
      this.anulando.set(false);
      this.aviso.set('tesoreria.remesas.anulada_ok');
    });
  }

  private async hacer(accion: () => Promise<void>): Promise<void> {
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
