import { BreakpointObserver } from '@angular/cdk/layout';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  inject,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatListModule } from '@angular/material/list';
import { MatMenuModule } from '@angular/material/menu';
import { MatSidenav, MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { filter, map, skip } from 'rxjs';
import { URL_LOGIN } from '../../core/navegacion/navegador';
import { SesionService } from '../../core/sesion/sesion.service';
import { MENU, entradasVisibles } from '../menu';

/** Por debajo de este ancho el menú es un cajón que se abre con el botón de la barra. */
export const CONSULTA_MOVIL = '(max-width: 959.98px)';

@Component({
  selector: 'mn-shell',
  imports: [
    MatButtonModule,
    MatListModule,
    MatMenuModule,
    MatSidenavModule,
    MatToolbarModule,
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    TranslatePipe,
  ],
  templateUrl: './shell.html',
  styleUrl: './shell.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Shell {
  protected readonly sesion = inject(SesionService);
  private readonly router = inject(Router);
  protected readonly urlLogin = URL_LOGIN;
  private readonly menu = viewChild.required<MatSidenav>('menu');
  private readonly contenido = viewChild.required<ElementRef<HTMLElement>>('contenido');

  protected readonly esMovil = toSignal(
    inject(BreakpointObserver)
      .observe(CONSULTA_MOVIL)
      .pipe(map((r) => r.matches)),
    { initialValue: false },
  );

  protected readonly entradas = computed(() =>
    entradasVisibles(MENU, {
      autenticado: this.sesion.autenticado(),
      superAdmin: this.sesion.superAdmin(),
      tienePermiso: (p) => this.sesion.tienePermiso(p),
      moduloActivo: (m) => this.sesion.moduloActivo(m),
    }),
  );

  /** Las páginas públicas (enlace de un envío, S26) no llevan menú ni acceso de la persona. */
  private readonly urlActual = toSignal(
    this.router.events.pipe(
      filter((e) => e instanceof NavigationEnd),
      map((e) => (e as NavigationEnd).urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );
  protected readonly paginaPublica = computed(() => /^\/enlace(\/|\?|#|$)/.test(this.urlActual()));

  protected readonly nombreEntidad = computed(() => this.sesion.entidadActiva()?.nombre ?? null);
  protected readonly logoEntidad = computed(() => this.sesion.entidadActiva()?.logoUrl ?? null);

  constructor() {
    // Tras cada navegación (no en la carga inicial), el foco va al contenido nuevo: así un lector
    // de pantalla anuncia la página y el teclado no se queda en el menú.
    this.router.events
      .pipe(
        filter((e) => e instanceof NavigationEnd),
        skip(1),
        takeUntilDestroyed(inject(DestroyRef)),
      )
      .subscribe(() => this.contenido().nativeElement.focus());
  }

  /**
   * Cambia de entidad y vuelve al inicio, para no dejar en pantalla datos de la anterior. Si falla
   * (p. ej. la entidad se ha suspendido), lleva a elegir entidad, que muestra la lista al día.
   */
  protected cambiarEntidad(entidadId: string): void {
    if (entidadId === this.sesion.entidadActiva()?.id) return;
    this.sesion
      .cambiarEntidad(entidadId)
      .then(() => this.router.navigateByUrl('/'))
      .catch(() => this.sesion.recargar().then(() => this.router.navigateByUrl('/elegir-entidad')));
  }

  /** Cierra la sesión; si falla (p. ej. sin conexión), la persona sigue dentro y lo puede repetir. */
  protected salir(): void {
    this.sesion.salir().catch(() => undefined);
  }

  protected alternarMenu(): void {
    void this.menu().toggle();
  }

  /** En móvil, elegir una opción cierra el cajón. */
  protected alElegir(): void {
    if (this.esMovil()) void this.menu().close();
  }

  protected saltarAlContenido(evento: Event): void {
    evento.preventDefault();
    this.contenido().nativeElement.focus();
  }
}
