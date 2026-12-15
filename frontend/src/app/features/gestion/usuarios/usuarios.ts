import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { TranslatePipe } from '@ngx-translate/core';
import { esErrorApi } from '../../../core/api/error-api';
import { SesionService } from '../../../core/sesion/sesion.service';
import { Estado, EstadoContenido } from '../../../shared/estado-contenido/estado-contenido';
import { textoONulo } from '../../../shared/formulario/formulario';
import { correoValido } from '../../plataforma/entidades/invitaciones-entidad';
import { fechaHora, Invitacion } from '../../plataforma/entidades/invitaciones.service';
import { FilaPermisos, PermisosService } from '../permisos/permisos.service';
import { UsuarioEntidad, UsuariosService } from './usuarios.service';

/** Perfil que se marca por defecto al invitar. */
const PERFIL_POR_DEFECTO = 'HERMANO';

/** Acción pendiente de confirmar sobre un usuario. */
type Confirmacion = { id: string; accion: 'bloquear' | 'retirar' };

/**
 * Usuarios de la entidad (S13): invitar a personas con uno o varios perfiles, cambiar sus perfiles,
 * bloquearlas, desbloquearlas y retirarles el acceso. Bloquear y retirar piden confirmación. Las
 * reglas (último Administrador, solo un Administrador da ese perfil…) las aplica el backend y aquí se
 * muestra su mensaje.
 */
@Component({
  selector: 'mn-usuarios',
  imports: [
    EstadoContenido,
    MatButtonModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    TranslatePipe,
  ],
  templateUrl: './usuarios.html',
  styleUrl: './usuarios.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class UsuariosPagina implements OnInit {
  private readonly servicio = inject(UsuariosService);
  private readonly permisos = inject(PermisosService);
  private readonly sesion = inject(SesionService);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly fechaHora = fechaHora;

  protected readonly puedeEditar = computed(() => {
    this.sesion.yo();
    return this.sesion.tienePermiso('ACCESOS:EDITAR');
  });

  /** Perfiles de la entidad, en el orden de la matriz. */
  protected readonly perfiles = signal<Pick<FilaPermisos, 'codigo' | 'nombre'>[]>([]);
  private readonly nombres = computed(
    () => new Map(this.perfiles().map((p) => [p.codigo, p.nombre] as const)),
  );

  // --- Usuarios
  protected readonly estado = signal<Estado>('cargando');
  protected readonly usuarios = signal<UsuarioEntidad[]>([]);
  protected readonly total = signal(0);
  protected readonly pagina = signal(0);
  protected readonly tamano = signal(50);
  protected readonly busqueda = this.fb.group({ texto: ['', [Validators.maxLength(100)]] });
  protected readonly hayAnterior = computed(() => this.pagina() > 0);
  protected readonly haySiguiente = computed(
    () => (this.pagina() + 1) * this.tamano() < this.total(),
  );
  /** Usuario con los perfiles abiertos para editar, y su selección. */
  protected readonly editando = signal<string | null>(null);
  protected readonly seleccion = signal<string[]>([]);
  protected readonly confirmando = signal<Confirmacion | null>(null);
  protected readonly motivo = this.fb.control('', [Validators.maxLength(500)]);
  protected readonly ocupado = signal<string | null>(null);

  // --- Invitaciones
  protected readonly estadoInvitaciones = signal<Estado>('cargando');
  protected readonly invitaciones = signal<Invitacion[]>([]);
  protected readonly formulario = this.fb.group({
    email: ['', [Validators.required, correoValido, Validators.maxLength(254)]],
    nombre: ['', [Validators.maxLength(200)]],
  });
  protected readonly perfilesInvitacion = signal<string[]>([PERFIL_POR_DEFECTO]);
  protected readonly enviando = signal(false);
  protected readonly anulando = signal<string | null>(null);

  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<{ clave: string; nombre?: string } | null>(null);

  ngOnInit(): void {
    void this.cargarPerfiles();
    void this.cargar();
    void this.cargarInvitaciones();
  }

  protected nombrePerfil(codigo: string): string {
    return this.nombres().get(codigo) ?? codigo;
  }

  protected nombreDe(u: UsuarioEntidad): string {
    return u.nombre ?? u.email ?? '';
  }

  // --- Usuarios ----------------------------------------------------------------------------------

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const pagina = await this.servicio.listar(this.busqueda.controls.texto.value, this.pagina());
      this.usuarios.set(pagina.elementos);
      this.total.set(pagina.total);
      this.tamano.set(pagina.tamano);
      this.estado.set(pagina.elementos.length ? 'listo' : 'vacio');
    } catch {
      this.estado.set('error');
    }
  }

  protected buscarUsuarios(): void {
    this.pagina.set(0);
    void this.cargar();
  }

  protected irA(desplazamiento: number): void {
    this.pagina.update((p) => Math.max(0, p + desplazamiento));
    void this.cargar();
  }

  protected editarPerfiles(u: UsuarioEntidad): void {
    this.limpiarMensajes();
    this.confirmando.set(null);
    this.editando.set(u.id);
    this.seleccion.set([...u.perfiles]);
  }

  protected cancelarEdicion(): void {
    this.editando.set(null);
  }

  protected alternar(lista: 'seleccion' | 'invitacion', codigo: string, marcado: boolean): void {
    const destino = lista === 'seleccion' ? this.seleccion : this.perfilesInvitacion;
    destino.update((actual) =>
      marcado ? [...new Set([...actual, codigo])] : actual.filter((c) => c !== codigo),
    );
  }

  protected async guardarPerfiles(u: UsuarioEntidad): Promise<void> {
    if (!this.seleccion().length) {
      this.error.set('usuarios.perfiles_obligatorios');
      return;
    }
    await this.accion(u.id, async () => {
      const guardado = await this.servicio.cambiarPerfiles(u.id, this.seleccion());
      this.editando.set(null);
      this.aviso.set({ clave: 'usuarios.perfiles_guardados', nombre: this.nombreDe(guardado) });
      // Si son los propios perfiles, cambian los permisos de la sesión.
      if (u.yo) void this.sesion.recargar();
    });
  }

  protected pedir(u: UsuarioEntidad, accion: Confirmacion['accion']): void {
    this.limpiarMensajes();
    this.editando.set(null);
    this.motivo.reset();
    this.confirmando.set({ id: u.id, accion });
  }

  protected cancelarConfirmacion(): void {
    this.confirmando.set(null);
  }

  protected async bloquear(u: UsuarioEntidad): Promise<void> {
    if (this.motivo.invalid) return;
    await this.accion(u.id, async () => {
      await this.servicio.bloquear(u.id, textoONulo(this.motivo.value));
      this.aviso.set({ clave: 'usuarios.bloqueado', nombre: this.nombreDe(u) });
    });
  }

  protected async desbloquear(u: UsuarioEntidad): Promise<void> {
    await this.accion(u.id, async () => {
      await this.servicio.desbloquear(u.id);
      this.aviso.set({ clave: 'usuarios.desbloqueado', nombre: this.nombreDe(u) });
    });
  }

  protected async retirar(u: UsuarioEntidad): Promise<void> {
    await this.accion(u.id, async () => {
      await this.servicio.retirar(u.id);
      this.aviso.set({ clave: 'usuarios.retirado', nombre: this.nombreDe(u) });
    });
  }

  // --- Invitaciones ------------------------------------------------------------------------------

  protected async cargarInvitaciones(): Promise<void> {
    this.estadoInvitaciones.set('cargando');
    try {
      // Las aceptadas ya aparecen como usuarios.
      const lista = (await this.servicio.invitaciones()).filter((i) => i.estado !== 'ACEPTADO');
      this.invitaciones.set(lista);
      this.estadoInvitaciones.set(lista.length ? 'listo' : 'vacio');
    } catch {
      this.estadoInvitaciones.set('error');
    }
  }

  protected async invitar(): Promise<void> {
    if (this.enviando()) return;
    this.limpiarMensajes();
    if (this.formulario.invalid || !this.perfilesInvitacion().length) {
      this.formulario.markAllAsTouched();
      this.error.set('usuarios.invitar.revisar');
      return;
    }
    const valor = this.formulario.getRawValue();
    this.enviando.set(true);
    try {
      const invitacion = await this.servicio.invitar({
        email: valor.email.trim(),
        nombre: textoONulo(valor.nombre),
        perfiles: this.perfilesInvitacion(),
      });
      this.formulario.reset();
      this.perfilesInvitacion.set([PERFIL_POR_DEFECTO]);
      this.aviso.set({ clave: this.avisoEnvio(invitacion) });
      await this.cargarInvitaciones();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.enviando.set(false);
    }
  }

  protected sePuedeReenviar(i: Invitacion): boolean {
    return i.estado === 'PENDIENTE' || i.estado === 'CADUCADO';
  }

  protected async reenviar(i: Invitacion): Promise<void> {
    await this.accionInvitacion(i, async () => {
      this.aviso.set({ clave: this.avisoEnvio(await this.servicio.reenviar(i.id)) });
    });
  }

  protected pedirAnular(i: Invitacion): void {
    this.limpiarMensajes();
    this.anulando.set(i.id);
  }

  protected cancelarAnular(): void {
    this.anulando.set(null);
  }

  protected async anular(i: Invitacion): Promise<void> {
    await this.accionInvitacion(i, async () => {
      await this.servicio.anular(i.id);
      this.aviso.set({ clave: 'plataforma.invitaciones.anulada' });
    });
  }

  // --- Utilidades --------------------------------------------------------------------------------

  private async cargarPerfiles(): Promise<void> {
    try {
      const matriz = await this.permisos.matriz();
      this.perfiles.set(matriz.perfiles.map(({ codigo, nombre }) => ({ codigo, nombre })));
    } catch {
      // Sin nombres se muestran los códigos; la lista de usuarios sigue funcionando.
    }
  }

  private async accion(id: string, hacer: () => Promise<void>): Promise<void> {
    if (this.ocupado()) return;
    this.limpiarMensajes();
    this.ocupado.set(id);
    try {
      await hacer();
      this.confirmando.set(null);
      await this.cargar();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.ocupado.set(null);
    }
  }

  private async accionInvitacion(i: Invitacion, hacer: () => Promise<void>): Promise<void> {
    if (this.ocupado()) return;
    this.limpiarMensajes();
    this.ocupado.set(i.id);
    try {
      await hacer();
      await this.cargarInvitaciones();
    } catch (e) {
      this.error.set(esErrorApi(e) ? e.clave : 'errores.desconocido');
    } finally {
      this.anulando.set(null);
      this.ocupado.set(null);
    }
  }

  private limpiarMensajes(): void {
    this.error.set(null);
    this.aviso.set(null);
  }

  private avisoEnvio(invitacion: Invitacion): string {
    switch (invitacion.envio) {
      case 'ENVIADA':
        return 'plataforma.invitaciones.enviada';
      case 'FALLIDA':
        return 'plataforma.invitaciones.fallida';
      default:
        return 'plataforma.invitaciones.en_cola';
    }
  }
}
