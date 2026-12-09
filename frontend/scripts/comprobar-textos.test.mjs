// Pruebas de scripts/comprobar-textos.mjs (node --test). La comprobación es obligatoria en S02:
// una plantilla con texto visible sin traducir tiene que hacer fallar el lint.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { clavesDeTraduccion, clavesEnCodigo, revisarPlantilla } from './comprobar-textos.mjs';

const revisar = (html) => revisarPlantilla(html, 'prueba.html').map((p) => p.mensaje);

test('acepta textos traducidos, interpolaciones y alt vacío', () => {
    const claves = new Set();
    const problemas = revisarPlantilla(
        `<h1>{{ 'inicio.titulo' | translate }}</h1>
     <p>{{ nombre }}</p>
     <img src="logo.png" alt="" />
     <button [attr.aria-label]="'layout.menu' | translate" type="button">{{ 'x.y' | translate: { n: 1 } }}</button>
     @if (a) { <span>{{ 'a.b' | translate }}</span> } @else { <span>{{ 'a.c' | translate }}</span> }
     <mn-estado-contenido estado="vacio" mensaje="portal.proximamente" />`,
        'buena.html',
        claves,
    );
    assert.deepEqual(problemas, []);
    assert.deepEqual([...claves].sort(), [
        'a.b',
        'a.c',
        'inicio.titulo',
        'layout.menu',
        'portal.proximamente',
        'x.y',
    ]);
});

test('detecta texto fijo en un elemento', () => {
    assert.match(revisar('<p>Hola mundo</p>')[0], /texto sin traducir: «Hola mundo»/);
});

test('detecta texto fijo dentro de bloques de control', () => {
    assert.equal(
        revisar('@if (a) { <p>Visible</p> } @for (x of xs; track x) { Elemento }').length,
        2,
    );
});

test('detecta texto fijo junto a una interpolación', () => {
    assert.match(revisar('<p>Total: {{ total }}</p>')[0], /junto a \{\{ \}\}: «Total:»/);
});

test('detecta atributos visibles o leídos con texto fijo', () => {
    const problemas = revisar(
        '<img src="a.png" alt="Foto" /><button type="button" aria-label="Cerrar"></button><input placeholder="Nombre" title="Ayuda" />',
    );
    assert.equal(problemas.length, 4);
});

test('prohíbe [innerHTML]', () => {
    assert.match(revisar('<div [innerHTML]="html"></div>')[0], /innerHTML/);
});

test('acepta signos y números sin letras', () => {
    assert.deepEqual(revisar('<p>{{ a }} · {{ b }} — 2026</p>'), []);
});

test('extrae claves del código y aplana el fichero de traducciones', () => {
    const codigo = `{ path: 'x', title: 'inicio.titulo' }, { clave: 'menu.inicio' }, t.instant('app.nombre'), title: 'Sin punto'`;
    assert.deepEqual([...clavesEnCodigo(codigo)].sort(), [
        'app.nombre',
        'inicio.titulo',
        'menu.inicio',
    ]);
    assert.deepEqual(
        [...clavesDeTraduccion({ a: { b: 'x', c: { d: 'y' } }, e: 'z' })],
        ['a.b', 'a.c.d', 'e'],
    );
});
