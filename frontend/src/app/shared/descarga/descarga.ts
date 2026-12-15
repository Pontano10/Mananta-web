import { HttpResponse } from '@angular/common/http';

/** Nombre del fichero que indica la cabecera `Content-Disposition`, o el propuesto si no hay. */
export function nombreDeDescarga(respuesta: HttpResponse<Blob>, porDefecto: string): string {
  const cabecera = respuesta.headers.get('Content-Disposition') ?? '';
  const codificado = /filename\*=UTF-8''([^;]+)/i.exec(cabecera);
  if (codificado) {
    try {
      return decodeURIComponent(codificado[1]);
    } catch {
      return porDefecto;
    }
  }
  const simple = /filename="?([^";]+)"?/i.exec(cabecera);
  return simple ? simple[1] : porDefecto;
}

/** Hace que el navegador guarde un fichero descargado con la API. */
export function guardarFichero(contenido: Blob, nombre: string): void {
  const url = URL.createObjectURL(contenido);
  const enlace = document.createElement('a');
  enlace.href = url;
  enlace.download = nombre;
  enlace.rel = 'noopener';
  document.body.appendChild(enlace);
  enlace.click();
  enlace.remove();
  setTimeout(() => URL.revokeObjectURL(url), 0);
}
