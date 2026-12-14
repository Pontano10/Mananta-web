// Comprueba que ninguna pantalla lleva escrito un término que depende del tipo de entidad (S11):
// «cuartel», «casa hermandad» o «cofrade mayor». Esos textos solo pueden estar en las claves por
// tipo de los ficheros de traducción (`termino.<termino>.<TIPO>`) y se muestran con el pipe
// `termino`, que además respeta el nombre propio que la entidad le haya puesto a su sede.
//
//   node scripts/comprobar-terminos.mjs     → sale con 1 si encuentra alguno
//
// Revisa las plantillas (*.html) de src/app y todos los valores de public/i18n/*.json salvo los de
// la rama `termino`. Las pruebas (*.spec.ts) no cuentan.
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';

/** Términos prohibidos fuera de las claves por tipo. Sin distinguir mayúsculas ni tildes. */
export const TERMINOS = ['cuartel', 'casa hermandad', 'cofrade mayor'];

/** Rama de los ficheros de traducción donde sí pueden estar. */
export const RAMA_PERMITIDA = 'termino';

function normalizar(texto) {
    return texto.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/\s+/g, ' ');
}

/** Términos prohibidos que aparecen en un texto, con su línea (empezando en 1). */
export function buscarEnTexto(texto) {
    const hallazgos = [];
    texto.split('\n').forEach((linea, i) => {
        const normal = normalizar(linea);
        for (const termino of TERMINOS) {
            if (normal.includes(termino)) hallazgos.push({ linea: i + 1, termino });
        }
    });
    return hallazgos;
}

/** Claves de un fichero de traducción cuyo valor lleva un término prohibido fuera de `termino.*`. */
export function buscarEnTraducciones(objeto, prefijo = '') {
    const hallazgos = [];
    for (const [clave, valor] of Object.entries(objeto)) {
        const completa = prefijo ? `${prefijo}.${clave}` : clave;
        if (completa === RAMA_PERMITIDA) continue;
        if (valor && typeof valor === 'object') {
            hallazgos.push(...buscarEnTraducciones(valor, completa));
        } else if (typeof valor === 'string') {
            for (const { termino } of buscarEnTexto(valor))
                hallazgos.push({ clave: completa, termino });
        }
    }
    return hallazgos;
}

function ficheros(dir, extension) {
    return readdirSync(dir).flatMap((nombre) => {
        const ruta = join(dir, nombre);
        if (statSync(ruta).isDirectory()) return ficheros(ruta, extension);
        return ruta.endsWith(extension) ? [ruta] : [];
    });
}

/** Revisa un proyecto (carpeta con src/app y public/i18n) y devuelve los problemas como texto. */
export function revisarProyecto(raiz) {
    const problemas = [];
    for (const fichero of ficheros(join(raiz, 'src', 'app'), '.html')) {
        for (const { linea, termino } of buscarEnTexto(readFileSync(fichero, 'utf8'))) {
            problemas.push(`${relative(raiz, fichero)}:${linea}: «${termino}» escrito a mano`);
        }
    }
    for (const fichero of ficheros(join(raiz, 'public', 'i18n'), '.json')) {
        const traducciones = JSON.parse(readFileSync(fichero, 'utf8'));
        for (const { clave, termino } of buscarEnTraducciones(traducciones)) {
            problemas.push(`${relative(raiz, fichero)}: la clave «${clave}» lleva «${termino}»`);
        }
    }
    return problemas;
}

function principal() {
    const raiz = fileURLToPath(new URL('..', import.meta.url));
    const problemas = revisarProyecto(raiz);
    for (const problema of problemas) console.error(problema);
    if (problemas.length > 0) {
        console.error(
            `\n${problemas.length} término(s) fijo(s). Usa {{ 'sede' | termino }} o ` +
                `{{ 'presidencia' | termino }}; el texto va en las claves «${RAMA_PERMITIDA}.*» de es.json.`,
        );
        process.exit(1);
    }
    console.log('Terminología correcta: ninguna pantalla lleva términos del tipo escritos a mano.');
}

if (process.argv[1] === fileURLToPath(import.meta.url)) principal();
