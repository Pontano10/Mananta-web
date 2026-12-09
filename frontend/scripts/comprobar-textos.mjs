// Comprueba que ninguna plantilla muestra texto sin pasar por traducción (S02) y que cada clave
// usada existe en public/i18n/es.json. Usa el analizador de plantillas de Angular, no expresiones
// regulares, para no confundir texto con código.
//
//   node scripts/comprobar-textos.mjs          → sale con 1 si hay algún problema
//
// Reglas:
//  - Texto con letras fuera de {{ }} en una plantilla → error (usa `'clave' | translate`).
//  - Atributos que se leen o se oyen (alt, title, placeholder, aria-label…) con texto fijo → error.
//    Para traducirlos: [attr.aria-label]="'clave' | translate". alt="" (decorativa) se permite.
//  - [innerHTML] → error (XSS; S02, amenazas).
//  - Clave literal usada con el pipe translate, en `title:`/`clave:` de las rutas y el menú o en
//    los atributos `mensaje` que no está en es.json → error.
import {
    BindingPipe,
    Interpolation,
    LiteralPrimitive,
    RecursiveAstVisitor,
    TmplAstRecursiveVisitor,
    parseTemplate,
    tmplAstVisitAll,
} from '@angular/compiler';
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';

const LETRAS = /\p{L}/u;
const ATRIBUTOS_VISIBLES = new Set([
    'alt',
    'title',
    'placeholder',
    'label',
    'aria-label',
    'aria-description',
    'aria-placeholder',
    'aria-roledescription',
    'aria-valuetext',
]);
/** Atributos de componentes propios cuyo valor es una clave de traducción. */
const ATRIBUTOS_CLAVE = new Set(['mensaje']);

class ClavesDelPipe extends RecursiveAstVisitor {
    constructor(claves) {
        super();
        this.claves = claves;
    }
    visitPipe(ast, contexto) {
        if (
            ast instanceof BindingPipe &&
            ast.name === 'translate' &&
            ast.exp instanceof LiteralPrimitive
        ) {
            if (typeof ast.exp.value === 'string') this.claves.add(ast.exp.value);
        }
        return super.visitPipe(ast, contexto);
    }
}

class Revisor extends TmplAstRecursiveVisitor {
    constructor(problemas, claves) {
        super();
        this.problemas = problemas;
        this.claves = claves;
    }
    problema(nodo, mensaje) {
        const inicio = nodo.sourceSpan?.start;
        this.problemas.push({ linea: inicio ? inicio.line + 1 : 0, mensaje });
    }
    expresion(ast) {
        ast?.visit?.(new ClavesDelPipe(this.claves));
    }
    visitText(texto) {
        if (LETRAS.test(texto.value))
            this.problema(texto, `texto sin traducir: «${texto.value.trim()}»`);
    }
    visitBoundText(texto) {
        const ast = texto.value.ast;
        if (ast instanceof Interpolation) {
            const fijo = ast.strings.join(' ').trim();
            if (LETRAS.test(fijo))
                this.problema(texto, `texto sin traducir junto a {{ }}: «${fijo}»`);
        }
        this.expresion(ast);
    }
    visitTextAttribute(atributo) {
        if (ATRIBUTOS_VISIBLES.has(atributo.name) && LETRAS.test(atributo.value)) {
            this.problema(
                atributo,
                `atributo «${atributo.name}» con texto fijo: «${atributo.value}»`,
            );
        }
        if (ATRIBUTOS_CLAVE.has(atributo.name) && atributo.value) this.claves.add(atributo.value);
    }
    visitBoundAttribute(atributo) {
        if (atributo.name.toLowerCase() === 'innerhtml') {
            this.problema(atributo, '[innerHTML] está prohibido (riesgo de XSS)');
        }
        this.expresion(atributo.value?.ast ?? atributo.value);
    }
    visitBoundEvent(evento) {
        this.expresion(evento.handler?.ast ?? evento.handler);
    }
}

/** Revisa una plantilla. Devuelve los problemas y añade a `claves` las claves que usa. */
export function revisarPlantilla(contenido, nombre, claves = new Set()) {
    const problemas = [];
    const resultado = parseTemplate(contenido, nombre, { preserveWhitespaces: false });
    for (const error of resultado.errors ?? []) {
        problemas.push({
            linea: error.span.start.line + 1,
            mensaje: `plantilla no válida: ${error.msg}`,
        });
    }
    tmplAstVisitAll(new Revisor(problemas, claves), resultado.nodes);
    return problemas;
}

/** Claves literales en el código TypeScript: `title: 'x.y'`, `clave: 'x.y'`, `instant('x.y')`. */
export function clavesEnCodigo(contenido) {
    const claves = new Set();
    const patron =
        /(?:\btitle|\bclave)\s*:\s*'([a-z0-9_]+(?:\.[a-z0-9_]+)+)'|\binstant\(\s*'([a-z0-9_.]+)'/g;
    for (const m of contenido.matchAll(patron)) claves.add(m[1] ?? m[2]);
    return claves;
}

/** Aplana {"a": {"b": "x"}} en el conjunto {"a.b"}. */
export function clavesDeTraduccion(objeto, prefijo = '', salida = new Set()) {
    for (const [clave, valor] of Object.entries(objeto)) {
        const completa = prefijo ? `${prefijo}.${clave}` : clave;
        if (valor && typeof valor === 'object') clavesDeTraduccion(valor, completa, salida);
        else salida.add(completa);
    }
    return salida;
}

function ficheros(dir, extension) {
    return readdirSync(dir).flatMap((nombre) => {
        const ruta = join(dir, nombre);
        if (statSync(ruta).isDirectory()) return ficheros(ruta, extension);
        return ruta.endsWith(extension) && !ruta.endsWith('.spec.ts') ? [ruta] : [];
    });
}

function principal() {
    const raiz = fileURLToPath(new URL('..', import.meta.url));
    const app = join(raiz, 'src', 'app');
    const disponibles = clavesDeTraduccion(
        JSON.parse(readFileSync(join(raiz, 'public', 'i18n', 'es.json'), 'utf8')),
    );
    const usadas = new Map();
    let total = 0;
    const informar = (fichero, linea, mensaje) => {
        total++;
        console.error(`${relative(raiz, fichero)}:${linea}: ${mensaje}`);
    };

    for (const fichero of ficheros(app, '.html')) {
        const claves = new Set();
        for (const p of revisarPlantilla(readFileSync(fichero, 'utf8'), fichero, claves)) {
            informar(fichero, p.linea, p.mensaje);
        }
        for (const clave of claves) usadas.set(clave, fichero);
    }
    for (const fichero of ficheros(app, '.ts')) {
        for (const clave of clavesEnCodigo(readFileSync(fichero, 'utf8')))
            usadas.set(clave, fichero);
    }
    for (const [clave, fichero] of usadas) {
        if (!disponibles.has(clave))
            informar(fichero, 0, `la clave «${clave}» no está en public/i18n/es.json`);
    }

    if (total > 0) {
        console.error(`\n${total} problema(s) de textos. Usa claves de public/i18n/es.json.`);
        process.exit(1);
    }
    console.log(`Textos correctos: ${usadas.size} claves usadas, todas en es.json.`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) principal();
