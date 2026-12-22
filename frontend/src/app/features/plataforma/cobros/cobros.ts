import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { NavegacionPlataforma } from '../navegacion-plataforma';
import {
  AcreedorMananta,
  CobrosService,
  RemesaCobro,
  euros,
  fechaCorta,
  nombreMes,
} from './cobros.service';
import { CuotasLista } from './cuotas-lista';
import { ImpagosLista } from './impagos-lista';

/**
 * Cobro mensual a las entidades (S39): datos de Mananta como acreedor, remesas generadas y cuotas por resolver.
 */
import { errorDe } from '../../../shared/formulario/formulario';
@Component({
  selector: 'mn-cobros',
  imports: [
    CuotasLista,
    EstadoContenido,
    ImpagosLista,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    NavegacionPlataforma,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './cobros.html',
  styleUrls: ['../entidades/entidades.scss', '../planes/planes.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CobrosPagina implements OnInit {
  protected readonly errorDe = errorDe;
  private readonly servicio = inject(CobrosService);

  protected readonly acreedor = signal<AcreedorMananta | null>(null);
  protected readonly estadoRemesas = signal<Estado>('cargando');
  protected readonly remesas = signal<RemesaCobro[]>([]);
  protected readonly guardando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly formulario = new FormGroup({
    nombre: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(70)],
    }),
    iban: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(50)] }),
    identificador: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(35)],
    }),
  });
  protected readonly euros = euros;
  protected readonly nombreMes = nombreMes;
  protected readonly fechaCorta = fechaCorta;

  ngOnInit(): void {
    void this.cargarAcreedor();
    void this.cargarRemesas();
  }

  protected async cargarAcreedor(): Promise<void> {
    try {
      this.mostrar(await this.servicio.acreedor());
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    }
  }

  protected async cargarRemesas(): Promise<void> {
    this.estadoRemesas.set('cargando');
    try {
      const pagina = await this.servicio.remesas();
      this.remesas.set(pagina.elementos);
      this.estadoRemesas.set(pagina.elementos.length === 0 ? 'vacio' : 'listo');
    } catch {
      this.estadoRemesas.set('error');
    }
  }

  protected async guardarAcreedor(): Promise<void> {
    if (this.guardando()) return;
    if (this.formulario.invalid) {
      this.formulario.markAllAsTouched();
      return;
    }
    const v = this.formulario.getRawValue();
    this.guardando.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      this.mostrar(
        await this.servicio.guardarAcreedor({
          nombre: v.nombre.trim(),
          iban: v.iban.trim() || null,
          identificador: v.identificador.trim(),
        }),
      );
      this.aviso.set('plataforma.cobros.acreedor.guardado');
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.guardando.set(false);
    }
  }

  private mostrar(a: AcreedorMananta): void {
    this.acreedor.set(a);
    this.formulario.reset({
      nombre: a.nombre ?? '',
      iban: '',
      identificador: a.identificador ?? '',
    });
  }
}
