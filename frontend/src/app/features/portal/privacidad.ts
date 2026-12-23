import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { Estado, EstadoContenido } from '../../shared/estado-contenido/estado-contenido';
import { ClausulaPrivacidad, PortalService } from './portal.service';

/**
 * Información de protección de datos de la entidad (RGPD art. 13, S44): quién trata mis datos, para qué, con qué
 * base, a quién se comunican, cuánto se guardan y cómo ejerzo mis derechos. Los textos son de los ficheros de
 * traducción; los datos de la entidad vienen del servidor.
 */
@Component({
  selector: 'mn-privacidad-portal',
  imports: [EstadoContenido, RouterLink, TranslatePipe],
  templateUrl: './privacidad.html',
  styleUrl: './portal.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PrivacidadPortalPagina implements OnInit {
  private readonly servicio = inject(PortalService);

  protected readonly estado = signal<Estado>('cargando');
  protected readonly clausula = signal<ClausulaPrivacidad | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      this.clausula.set(await this.servicio.clausula());
      this.estado.set('listo');
    } catch {
      this.estado.set('error');
    }
  }

  protected usa(c: ClausulaPrivacidad, modulo: string): boolean {
    return c.modulosOpcionales.includes(modulo);
  }
}
