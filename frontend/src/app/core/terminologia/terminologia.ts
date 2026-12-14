import { Injectable, Pipe, PipeTransform, inject } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { SesionService } from '../sesion/sesion.service';
import { TipoEntidad } from '../sesion/yo';

/**
 * Términos que cambian con el tipo de entidad (S11). Su texto vive en los ficheros de traducción con
 * una clave por tipo (`termino.sede.CORPORACION`) y nunca se escribe fijo en una plantilla: una
 * comprobación de la CI (`scripts/comprobar-terminos.mjs`) lo impide.
 */
export type Termino = 'sede' | 'presidencia';

export interface OpcionesTermino {
  /** Primera letra en mayúscula, para el comienzo de una frase o un título. */
  mayuscula?: boolean;
  /** El nombre del tipo aunque la entidad tenga uno propio (p. ej., para decir cuál es el de serie). */
  delTipo?: boolean;
}

/** Resuelve los términos de la entidad activa: su nombre propio si lo tiene; si no, el de su tipo. */
@Injectable({ providedIn: 'root' })
export class TerminologiaService {
  private readonly sesion = inject(SesionService);
  private readonly traductor = inject(TranslateService);

  texto(termino: Termino, opciones: OpcionesTermino = {}): string {
    const entidad = this.sesion.entidadActiva();
    const propio = termino === 'sede' && !opciones.delTipo ? entidad?.nombreSede?.trim() : null;
    const texto = propio || this.delTipo(termino, entidad?.tipo ?? null);
    return opciones.mayuscula ? mayuscula(texto) : texto;
  }

  /** Sin entidad activa (SuperAdmin, portada), el término genérico. */
  delTipo(termino: Termino, tipo: TipoEntidad | null): string {
    return this.traductor.instant(`termino.${termino}.${tipo ?? 'GENERICO'}`) as string;
  }
}

function mayuscula(texto: string): string {
  return texto ? texto.charAt(0).toLocaleUpperCase('es') + texto.slice(1) : texto;
}

/**
 * `{{ 'sede' | termino }}` → «cuartel», «casa hermandad» o el nombre propio de la entidad.
 * `{{ 'sede' | termino: { mayuscula: true } }}` → «Cuartel». Es impuro porque depende de la sesión y
 * del idioma, que cambian sin que cambie el argumento.
 */
@Pipe({ name: 'termino', pure: false })
export class TerminoPipe implements PipeTransform {
  private readonly terminologia = inject(TerminologiaService);

  transform(termino: Termino, opciones?: OpcionesTermino): string {
    return this.terminologia.texto(termino, opciones);
  }
}
