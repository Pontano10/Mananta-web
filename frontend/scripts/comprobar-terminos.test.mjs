// Pruebas de scripts/comprobar-terminos.mjs (node --test). Obligatorio en S11: la CI tiene que
// detectar un término del tipo de entidad escrito a mano.
import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { buscarEnTexto, buscarEnTraducciones, revisarProyecto } from './comprobar-terminos.mjs';

test('detecta los términos sin importar mayúsculas, tildes ni espacios', () => {
    assert.deepEqual(
        buscarEnTexto(
            '<p>Bienvenido al Cuartel</p>\n<p>La CASA  HERMANDAD</p>\n<p>Cófrade Mayor</p>',
        ),
        [
            { linea: 1, termino: 'cuartel' },
            { linea: 2, termino: 'casa hermandad' },
            { linea: 3, termino: 'cofrade mayor' },
        ],
    );
});

test('acepta el pipe termino y textos sin términos del tipo', () => {
    assert.deepEqual(buscarEnTexto(`<p>{{ 'sede' | termino: { mayuscula: true } }}</p>`), []);
    assert.deepEqual(buscarEnTexto('<p>La sede de la entidad</p>'), []);
});

test('en las traducciones solo se permiten bajo termino.*', () => {
    const hallazgos = buscarEnTraducciones({
        termino: { sede: { CORPORACION: 'cuartel', COFRADIA: 'casa hermandad' } },
        portal: { bienvenida: 'Te esperamos en el cuartel' },
        terminos_varios: { x: 'Cofrade Mayor' },
    });
    assert.deepEqual(hallazgos, [
        { clave: 'portal.bienvenida', termino: 'cuartel' },
        { clave: 'terminos_varios.x', termino: 'cofrade mayor' },
    ]);
});

test('revisa un proyecto entero y falla con un término fijo de prueba', () => {
    const raiz = mkdtempSync(join(tmpdir(), 'terminos-'));
    try {
        mkdirSync(join(raiz, 'src', 'app', 'portal'), { recursive: true });
        mkdirSync(join(raiz, 'public', 'i18n'), { recursive: true });
        writeFileSync(
            join(raiz, 'src', 'app', 'portal', 'buena.html'),
            `<p>{{ 'sede' | termino }}</p>`,
        );
        writeFileSync(
            join(raiz, 'public', 'i18n', 'es.json'),
            JSON.stringify({ termino: { sede: { CORPORACION: 'cuartel' } } }),
        );
        assert.deepEqual(revisarProyecto(raiz), []);

        writeFileSync(
            join(raiz, 'src', 'app', 'portal', 'mala.html'),
            '<p>\n  Horario del cuartel\n</p>',
        );
        const problemas = revisarProyecto(raiz);
        assert.equal(problemas.length, 1);
        assert.match(problemas[0], /mala\.html:2: «cuartel» escrito a mano/);
    } finally {
        rmSync(raiz, { recursive: true, force: true });
    }
});
