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
import { NgTemplateOutlet } from '@angular/common';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Enfocar, enfocarPorId } from '../../../shared/enfocar/enfocar';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { euros, importeEditable, textoAImporte } from '../tesoreria/tesoreria.service';
import { EspacioFormulario } from './espacio-formulario';
import {
  DIAS_SEMANA,
  DatosEspacio,
  DatosFranja,
  Espacio,
  Franja,
  ReservasService,
  TIPOS_FRANJA,
  TipoFranja,
  hora,
} from './reservas.service';

/** Coste escrito a mano: vacío = gratis; `undefined` si no se puede leer o está fuera de 0,01–99.999,99. */
export function leerCoste(texto: string): number | null | undefined {
  if (texto.trim() === '') return null;
  const valor = textoAImporte(texto);
  return valor !== null && valor >= 0.01 && valor <= 99999.99 ? valor : undefined;
}

/** Detalle de un espacio reservable (S36): datos, normas y franjas con su horario, días y coste. */
@Component({
  selector: 'mn-espacio',
  imports: [
    Enfocar,
    EspacioFormulario,
    EstadoContenido,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    NgTemplateOutlet,
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './espacio.html',
  styleUrls: ['../tablon/tablon.scss', '../tesoreria/tesoreria.scss', './reservas.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EspacioPagina implements OnInit {
  private readonly servicio = inject(ReservasService);
  private readonly sesion = inject(SesionService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly traductor = inject(TranslateService);

  protected readonly tipos = TIPOS_FRANJA;
  protected readonly diasSemana = DIAS_SEMANA;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly espacio = signal<Espacio | null>(null);
  protected readonly editandoDatos = signal(false);
  /** `'nueva'` para el alta o la franja en edición. */
  protected readonly editandoFranja = signal<Franja | 'nueva' | null>(null);
  protected readonly borrandoFranja = signal<Franja | null>(null);
  protected readonly confirmando = signal<'archivar' | 'borrar' | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('RESERVAS:EDITAR');
  });

  protected readonly formFranja = new FormGroup({
    nombre: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(60)],
    }),
    tipo: new FormControl<TipoFranja>('MEDIO_DIA', { nonNullable: true }),
    horaInicio: new FormControl('', { nonNullable: true }),
    horaFin: new FormControl('', { nonNullable: true }),
    duracionMinHoras: new FormControl('1', { nonNullable: true }),
    duracionMaxHoras: new FormControl('', { nonNullable: true }),
    coste: new FormControl('', { nonNullable: true }),
    d1: new FormControl(true, { nonNullable: true }),
    d2: new FormControl(true, { nonNullable: true }),
    d3: new FormControl(true, { nonNullable: true }),
    d4: new FormControl(true, { nonNullable: true }),
    d5: new FormControl(true, { nonNullable: true }),
    d6: new FormControl(true, { nonNullable: true }),
    d7: new FormControl(true, { nonNullable: true }),
  });
  protected readonly tipoElegido = signal<TipoFranja>('MEDIO_DIA');

  private id = '';

  async ngOnInit(): Promise<void> {
    this.id = this.ruta.snapshot.paramMap.get('id') ?? '';
    const estadoHistoria = history.state as Record<string, unknown> | null;
    if (typeof estadoHistoria?.['aviso'] === 'string') this.aviso.set(estadoHistoria['aviso']);
    this.formFranja.controls.tipo.valueChanges.subscribe((t) => this.tipoElegido.set(t));
    await this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.espacio.set(await this.servicio.espacio(this.id));
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  // --- Datos del espacio -------------------------------------------------------------------------

  protected abrirDatos(): void {
    this.limpiar();
    this.editandoDatos.set(true);
  }

  protected async guardarDatos(datos: DatosEspacio): Promise<void> {
    await this.hacer(async () => {
      this.espacio.set(await this.servicio.modificar(this.id, datos));
      this.editandoDatos.set(false);
      this.aviso.set('reservas.espacios.guardado');
    });
  }

  protected async archivar(): Promise<void> {
    const e = this.espacio();
    if (!e) return;
    await this.hacer(async () => {
      this.espacio.set(await this.servicio.archivar(e.id, !e.archivado));
      this.confirmando.set(null);
      this.aviso.set(e.archivado ? 'reservas.espacios.recuperado' : 'reservas.espacios.archivado');
    });
  }

  protected async borrar(): Promise<void> {
    await this.hacer(async () => {
      await this.servicio.borrar(this.id);
      this.confirmando.set(null);
      await this.router.navigate(['/gestion/reservas']);
    });
  }

  // --- Franjas -----------------------------------------------------------------------------------

  protected abrirFranja(f: Franja | 'nueva'): void {
    this.limpiar();
    if (f === 'nueva') {
      this.formFranja.reset();
      this.formFranja.controls.horaInicio.setValue('09:00');
      this.formFranja.controls.horaFin.setValue('14:00');
    } else {
      const dias = Object.fromEntries(DIAS_SEMANA.map((d) => [`d${d}`, f.dias.includes(d)]));
      this.formFranja.reset({
        nombre: f.nombre,
        tipo: f.tipo,
        horaInicio: hora(f.horaInicio),
        horaFin: hora(f.horaFin),
        duracionMinHoras: f.duracionMinHoras === null ? '1' : String(f.duracionMinHoras),
        duracionMaxHoras: f.duracionMaxHoras === null ? '' : String(f.duracionMaxHoras),
        coste: f.coste === null ? '' : importeEditable(f.coste),
        ...dias,
      });
    }
    this.tipoElegido.set(this.formFranja.controls.tipo.value);
    this.editandoFranja.set(f);
  }

  protected async guardarFranja(): Promise<void> {
    const f = this.editandoFranja();
    if (!f) return;
    const v = this.formFranja.getRawValue();
    const dias = DIAS_SEMANA.filter((d) => v[`d${d}` as 'd1']);
    const coste = leerCoste(v.coste);
    const errorHoras = v.tipo === 'DIA_COMPLETO' ? null : errorDeHoras(v.horaInicio, v.horaFin);
    if (this.formFranja.invalid || !dias.length || coste === undefined || errorHoras) {
      this.formFranja.markAllAsTouched();
      this.error.set(
        errorHoras ??
          (!dias.length
            ? 'reservas.franjas.sin_dias'
            : coste === undefined
              ? 'reservas.franjas.coste_invalido'
              : 'reservas.comun.revisa'),
      );
      return;
    }
    const conHoras = v.tipo !== 'DIA_COMPLETO';
    const porHoras = v.tipo === 'HORAS';
    const datos: DatosFranja = {
      nombre: v.nombre.trim(),
      tipo: v.tipo,
      horaInicio: conHoras ? v.horaInicio || null : null,
      horaFin: conHoras ? v.horaFin || null : null,
      duracionMinHoras: porHoras && v.duracionMinHoras ? Number(v.duracionMinHoras) : null,
      duracionMaxHoras: porHoras && v.duracionMaxHoras ? Number(v.duracionMaxHoras) : null,
      dias,
      coste,
      ...(f === 'nueva' ? {} : { version: f.version }),
    };
    await this.hacer(async () => {
      if (f === 'nueva') {
        await this.servicio.crearFranja(this.id, datos);
        this.aviso.set('reservas.franjas.creada');
      } else {
        await this.servicio.modificarFranja(this.id, f.id, datos);
        this.aviso.set('reservas.franjas.guardada');
      }
      this.editandoFranja.set(null);
      this.espacio.set(await this.servicio.espacio(this.id));
    });
  }

  protected async borrarFranja(): Promise<void> {
    const f = this.borrandoFranja();
    if (!f) return;
    await this.hacer(async () => {
      await this.servicio.borrarFranja(this.id, f.id);
      this.borrandoFranja.set(null);
      this.aviso.set('reservas.franjas.borrada');
      this.espacio.set(await this.servicio.espacio(this.id));
    });
  }

  /** Cierra la confirmación y devuelve el foco al botón que la abrió (E8). */
  protected noConfirmar(): void {
    const accion = this.confirmando();
    this.confirmando.set(null);
    if (accion) enfocarPorId(`boton-${accion}`);
  }

  protected noBorrarFranja(): void {
    const f = this.borrandoFranja();
    this.borrandoFranja.set(null);
    if (f) enfocarPorId(`borrar-franja-${f.id}`);
  }

  protected limpiarYBorrar(f: Franja): void {
    this.limpiar();
    this.borrandoFranja.set(f);
  }

  // --- Presentación ------------------------------------------------------------------------------

  /** «Día completo», «De 09:00 a 14:00» o «Por horas, de 10:00 a 22:00 (de 1 a 4 horas)». */
  protected horario(f: Franja): string {
    const t = (clave: string, p?: Record<string, unknown>) =>
      this.traductor.instant(clave, p) as string;
    if (f.tipo === 'DIA_COMPLETO') return t('reservas.franjas.horario_dia');
    const p = { inicio: hora(f.horaInicio), fin: hora(f.horaFin) };
    if (f.tipo === 'MEDIO_DIA') return t('reservas.franjas.horario_medio', p);
    return t('reservas.franjas.horario_horas', {
      ...p,
      min: f.duracionMinHoras,
      max: f.duracionMaxHoras,
    });
  }

  /** «Todos los días» o «lun, mar, sáb». */
  protected dias(f: Franja): string {
    if (f.dias.length === 7)
      return this.traductor.instant('reservas.franjas.todos_los_dias') as string;
    return f.dias
      .map((d) => this.traductor.instant(`reservas.dias_cortos.${d}`) as string)
      .join(', ');
  }

  /** «Gratis», «20,00 €» o «5,00 € por hora». */
  protected coste(f: Franja): string {
    if (f.coste === null) return this.traductor.instant('reservas.franjas.gratis') as string;
    return f.tipo === 'HORAS'
      ? (this.traductor.instant('reservas.franjas.por_hora', { importe: euros(f.coste) }) as string)
      : euros(f.coste);
  }

  private limpiar(): void {
    this.error.set(null);
    this.aviso.set(null);
    this.editandoDatos.set(false);
    this.editandoFranja.set(null);
    this.borrandoFranja.set(null);
    this.confirmando.set(null);
  }

  private async hacer(accion: () => Promise<void>): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await accion();
    } catch (err) {
      this.error.set(esErrorApi(err) ? err.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(false);
    }
  }
}

/**
 * Horas de una franja comprobadas antes de enviar (E8): en tramos de 15 minutos y el fin después del inicio. Sin
 * hora, decide el servidor (que la pide). Devuelve la clave del error o `null`.
 */
export function errorDeHoras(inicio: string, fin: string): string | null {
  const cuarto = (h: string) => !h || /^\d{2}:(00|15|30|45)$/.test(h.slice(0, 5));
  if (!cuarto(inicio) || !cuarto(fin)) return 'reservas.franjas.hora_cuarto';
  if (inicio && fin && fin.slice(0, 5) <= inicio.slice(0, 5)) return 'reservas.franjas.fin_antes';
  return null;
}
