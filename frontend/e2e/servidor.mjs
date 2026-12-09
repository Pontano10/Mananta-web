// Servidor estático mínimo para las pruebas e2e: sirve la build de producción con la regla de una
// SPA (rutas desconocidas → index.html). La API no existe aquí: las pruebas la simulan.
import { createReadStream, existsSync, statSync } from 'node:fs';
import { createServer } from 'node:http';
import { extname, join, normalize } from 'node:path';
import { fileURLToPath } from 'node:url';

const RAIZ = fileURLToPath(new URL('../dist/mananta/browser/', import.meta.url));
const PUERTO = Number(process.env.PUERTO ?? 4300);
const TIPOS = {
    '.html': 'text/html; charset=utf-8',
    '.js': 'text/javascript',
    '.css': 'text/css',
    '.json': 'application/json',
    '.svg': 'image/svg+xml',
};

createServer((peticion, respuesta) => {
    const ruta = decodeURIComponent(new URL(peticion.url ?? '/', 'http://x').pathname);
    if (ruta.startsWith('/api/') || ruta.startsWith('/oauth2/')) {
        respuesta.writeHead(404).end();
        return;
    }
    const fichero = normalize(join(RAIZ, ruta));
    const existe = fichero.startsWith(RAIZ) && existsSync(fichero) && statSync(fichero).isFile();
    const servir = existe ? fichero : join(RAIZ, 'index.html');
    respuesta.writeHead(200, {
        'content-type': TIPOS[extname(servir)] ?? 'application/octet-stream',
    });
    createReadStream(servir).pipe(respuesta);
}).listen(PUERTO, '127.0.0.1', () => console.log(`e2e: http://127.0.0.1:${PUERTO}`));
