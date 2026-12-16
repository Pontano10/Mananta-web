import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatRadioModule } from '@angular/material/radio';
import { Router } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { CampoInvalido, esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { DocumentosService } from '../documentos/documentos.service';
import { HermanoDestinatario, PerfilDestinatario, nombreHermano } from '../tablon/tablon.service';
import { ActaResumen, ActasService, numeroActa } from './actas.service';
import { ConvocatoriasService } from './convocatorias.service';
import { DIAS_POR_DEFECTO, DatosEnvio, EnviosService, TipoElementoEnvio } from './envios.service';

const MAX_ELEMENTOS = 10;

interface Elegido {
  tipo: TipoElementoEnvio;
  id: string;
  titulo: string;
}

/**
 * Nuevo envío con enlace seguro (S26): elegir actas aprobadas y documentos, a quién, cuántos días vale y un
 * mensaje. El identificador del envío se genera aquí: si falla la red y se vuelve a pulsar, el servidor no
 * duplica el envío. Admite `?acta=` y `?documento=` para llegar con un elemento ya elegido.
 */
@Component({
  selector: 'mn-envio-nuevo',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    MatRadioModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './envio-nuevo.html',
  styleUrls: ['../tablon/tablon.scss', './secretaria.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EnvioNuevoPagina implements OnInit {
  private readonly servicio = inject(EnviosService);
  private readonly actasServicio = inject(ActasService);
  private readonly documentosServicio = inject(DocumentosService);
  private readonly convocatorias = inject(ConvocatoriasService);
  private readonly sesion = inject(SesionService);
  private readonly router = inject(Router);
  private readonly traductor = inject(TranslateService);
  private readonly fb = inject(FormBuilder).nonNullable;

  /** Parámetros de la dirección (`?acta=` / `?documento=`). */
  readonly acta = input<string>();
  readonly documento = input<string>();

  private readonly idEnvio = crypto.randomUUID();

  protected readonly maxElementos = MAX_ELEMENTOS;
  protected readonly nombreHermano = nombreHermano;
  protected readonly numeroActa = numeroActa;
  protected readonly estado = signal<Estado>('cargando');
  protected readonly actasAprobadas = signal<ActaResumen[]>([]);
  protected readonly elegidos = signal<Elegido[]>([]);
  protected readonly resultadosDocumentos = signal<{ id: string; titulo: string }[] | null>(null);
  protected readonly perfiles = signal<PerfilDestinatario[]>([]);
  protected readonly hermanos = signal<HermanoDestinatario[]>([]);
  protected readonly resultados = signal<HermanoDestinatario[] | null>(null);
  protected readonly buscando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly erroresCampos = signal<CampoInvalido[]>([]);

  protected readonly puedeVerDocumentos = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('DOCUMENTOS:VER');
  });
  protected readonly lleno = computed(() => this.elegidos().length >= MAX_ELEMENTOS);

  protected readonly formulario = this.fb.group({
    asunto: ['', [Validators.maxLength(150)]],
    mensaje: ['', [Validators.maxLength(2000)]],
    dias: [DIAS_POR_DEFECTO, [Validators.required, Validators.min(1), Validators.max(90)]],
    destino: ['SELECCION' as 'TODOS' | 'SELECCION'],
    perfiles: [[] as string[]],
  });
  protected readonly buscar = this.fb.control('');
  protected readonly buscarDocumento = this.fb.control('');

  async ngOnInit(): Promise<void> {
    try {
      const [actas, perfiles] = await Promise.all([
        this.actasServicio.listar(null, 'APROBADA', 0),
        this.convocatorias.perfiles(),
      ]);
      this.actasAprobadas.set(actas.elementos);
      this.perfiles.set(perfiles);
      await this.precargar();
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  /** Elemento que llega elegido desde el detalle de un acta o de un documento. */
  private async precargar(): Promise<void> {
    const acta = this.acta();
    if (acta) {
      const detalle = await this.actasServicio.detalle(acta);
      this.alternar({
        tipo: 'ACTA',
        id: detalle.id,
        titulo: `${numeroActa(detalle)} · ${detalle.titulo}`,
      });
    }
    const documento = this.documento();
    if (documento && this.puedeVerDocumentos()) {
      const detalle = await this.documentosServicio.detalle(documento);
      this.alternar({ tipo: 'DOCUMENTO', id: detalle.id, titulo: detalle.titulo });
    }
  }

  protected errorServidor(campo: string): string | null {
    return this.erroresCampos().find((c) => c.campo === campo)?.mensaje ?? null;
  }

  // --- Elementos -----------------------------------------------------------------------------

  protected actaElegida(id: string): boolean {
    return this.elegidos().some((e) => e.tipo === 'ACTA' && e.id === id);
  }

  protected alternarActa(a: ActaResumen, elegida: boolean): void {
    const titulo = `${numeroActa(a)} · ${a.titulo}`;
    if (elegida !== this.actaElegida(a.id)) this.alternar({ tipo: 'ACTA', id: a.id, titulo });
  }

  protected alternar(elemento: Elegido): void {
    this.elegidos.update((lista) => {
      const existe = lista.some((e) => e.tipo === elemento.tipo && e.id === elemento.id);
      if (existe) return lista.filter((e) => !(e.tipo === elemento.tipo && e.id === elemento.id));
      return lista.length >= MAX_ELEMENTOS ? lista : [...lista, elemento];
    });
  }

  protected quitar(elemento: Elegido): void {
    this.alternar(elemento);
  }

  protected async buscarDocumentos(): Promise<void> {
    const texto = this.buscarDocumento.value.trim();
    if (!texto) {
      this.resultadosDocumentos.set(null);
      return;
    }
    try {
      const pagina = await this.documentosServicio.listar(null, texto, 0);
      this.resultadosDocumentos.set(
        pagina.elementos
          .filter((d) => !this.elegidos().some((e) => e.tipo === 'DOCUMENTO' && e.id === d.id))
          .map((d) => ({ id: d.id, titulo: d.titulo })),
      );
    } catch (e) {
      this.mostrarError(e);
    }
  }

  protected anadirDocumento(d: { id: string; titulo: string }): void {
    this.alternar({ tipo: 'DOCUMENTO', id: d.id, titulo: d.titulo });
    this.resultadosDocumentos.update((lista) => (lista ?? []).filter((r) => r.id !== d.id));
  }

  // --- Destinatarios -------------------------------------------------------------------------

  protected perfilElegido(id: string): boolean {
    return this.formulario.controls.perfiles.value.includes(id);
  }

  protected cambiarPerfil(id: string, elegido: boolean): void {
    const actuales = this.formulario.controls.perfiles.value.filter((p) => p !== id);
    this.formulario.controls.perfiles.setValue(elegido ? [...actuales, id] : actuales);
  }

  protected async buscarHermanos(): Promise<void> {
    const texto = this.buscar.value.trim();
    if (!texto) {
      this.resultados.set(null);
      return;
    }
    this.buscando.set(true);
    try {
      const elegidos = new Set(this.hermanos().map((h) => h.id));
      const encontrados = await this.convocatorias.buscarHermanos(texto);
      this.resultados.set(encontrados.filter((h) => !elegidos.has(h.id)));
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.buscando.set(false);
    }
  }

  protected anadirHermano(hermano: HermanoDestinatario): void {
    this.hermanos.update((lista) => [...lista, hermano]);
    this.resultados.update((lista) => (lista ?? []).filter((h) => h.id !== hermano.id));
  }

  protected quitarHermano(hermano: HermanoDestinatario): void {
    this.hermanos.update((lista) => lista.filter((h) => h.id !== hermano.id));
  }

  // --- Enviar --------------------------------------------------------------------------------

  protected async enviar(): Promise<void> {
    if (this.ocupado()) return;
    this.formulario.markAllAsTouched();
    this.error.set(null);
    this.erroresCampos.set([]);
    if (this.formulario.invalid) return;
    if (!this.elegidos().length) {
      this.error.set('secretaria.envios.sin_elementos');
      return;
    }
    const v = this.formulario.getRawValue();
    const seleccion = v.destino === 'SELECCION';
    if (seleccion && !v.perfiles.length && !this.hermanos().length) {
      this.erroresCampos.set([
        { campo: 'destinatarios', mensaje: 'secretaria.envios.sin_destinatarios' },
      ]);
      return;
    }
    const destinatarios = {
      destino: v.destino,
      perfiles: seleccion ? v.perfiles : [],
      hermanos: seleccion ? this.hermanos().map((h) => h.id) : [],
    };
    this.ocupado.set(true);
    try {
      const alcance = await this.servicio.alcance(destinatarios);
      if (!alcance.conCorreo) {
        this.error.set('secretaria.envios.nadie_con_correo');
        return;
      }
      if (!window.confirm(this.textoConfirmacion(alcance.conCorreo, alcance.sinCorreo.length))) {
        return;
      }
      const datos: DatosEnvio = {
        id: this.idEnvio,
        asunto: v.asunto.trim(),
        mensaje: v.mensaje.trim(),
        dias: Number(v.dias),
        elementos: this.elegidos().map((e) => ({ tipo: e.tipo, id: e.id })),
        destinatarios,
      };
      const envio = await this.servicio.crear(datos);
      await this.router.navigate(['/gestion/secretaria/envios', envio.id], {
        state: { aviso: 'secretaria.envios.enviado' },
      });
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.ocupado.set(false);
    }
  }

  private textoConfirmacion(conCorreo: number, sinCorreo: number): string {
    return this.traductor.instant(
      sinCorreo ? 'secretaria.envios.confirmar_sin_correo' : 'secretaria.envios.confirmar',
      { conCorreo, sinCorreo },
    );
  }

  private mostrarError(e: unknown): void {
    if (esErrorApi(e)) {
      this.error.set(e.clave);
      this.erroresCampos.set(e.campos);
    } else {
      this.error.set('errores.desconocido');
    }
  }
}
