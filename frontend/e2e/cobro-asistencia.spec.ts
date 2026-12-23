import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Cobro por asistencia (S49), con la API simulada: desde una convocatoria celebrada, Tesorería crea una
 * cuota con los presentes, la emite y después añade a un presente que faltaba. Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};

async function simularApi(page: Page) {
  let estado: 'NADA' | 'BORRADOR' | 'EMITIDA' | 'COMPLETA' = 'NADA';
  let concepto = '';
  let cobrados: string[] = [];
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Tesorera', correo: 'x@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: ['TESORERIA:EDITAR'],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/tesoreria/cuotas**', (ruta) =>
    ruta.fulfill({
      json: {
        ejercicio: 2030,
        etiqueta: '2030',
        ejercicioActual: 2030,
        inicio: '2030-01-01',
        fin: '2030-12-31',
        fraccionamiento: 'ANUAL',
        prorrateoAltas: false,
        conRecibos: false,
        ingreso: {
          activa: false,
          concepto: 'Cuota de ingreso',
          importe: null,
          frecuencia: 'MENSUAL',
          plazos: 1,
          duracionMaxima: 12,
        },
        importes: [
          { categoriaId: 'c1', nombre: 'Adulto', activa: true, importeAnual: 120 },
          { categoriaId: 'c2', nombre: 'A prueba', activa: true, importeAnual: 0 },
        ],
      },
    }),
  );
  const vista = () => ({
    cuota: {
      id: 'x1',
      concepto,
      importe: 20,
      fechaCargo: '2030-06-15',
      plazos: 1,
      frecuencia: 'MENSUAL',
      ingreso: false,
      hermano: null,
      alcance: 'ASISTENTES',
      estado: estado === 'BORRADOR' ? 'BORRADOR' : 'EMITIDA',
      hermanos: estado === 'COMPLETA' ? 3 : estado === 'EMITIDA' ? 2 : 0,
      recibos: estado === 'COMPLETA' ? 3 : estado === 'EMITIDA' ? 2 : 0,
      total: estado === 'COMPLETA' ? 60 : estado === 'EMITIDA' ? 40 : 0,
    },
    descripcion: null,
    categorias: ['c2'],
    hermanos:
      estado === 'BORRADOR'
        ? []
        : [
            { id: 'h1', numero: 11, nombre: 'Hermano Primero' },
            { id: 'h2', numero: 21, nombre: 'Hermano Segundo' },
          ],
    version: 1,
    asistencia: {
      convocatoriaId: 'cv1',
      titulo: 'Comida de convivencia',
      fecha: '2030-03-10',
      celebrada: true,
      presentes: 5,
      sinFicha: 1,
      deBaja: 0,
      otraCategoria: 2,
      faltantes: estado === 'EMITIDA' ? [{ id: 'h3', numero: 31, nombre: 'Hermano Tercero' }] : [],
      cobrados,
      enRemesa: [],
    },
  });
  await page.route('**/api/tesoreria/extraordinarias**', async (ruta) => {
    const peticion = ruta.request();
    const partes = new URL(peticion.url()).pathname.split('/').filter(Boolean);
    if (partes[3] === 'convocatorias') {
      return ruta.fulfill({
        json: {
          elementos: [
            {
              id: 'cv1',
              titulo: 'Comida de convivencia',
              fecha: '2030-03-10',
              presentes: 5,
              cuotas: 0,
            },
          ],
          pagina: 0,
          tamano: 50,
          total: 1,
        },
      });
    }
    if (peticion.method() === 'POST' && partes.length === 3) {
      const datos = peticion.postDataJSON();
      expect(datos).toMatchObject({
        alcance: 'ASISTENTES',
        convocatoriaId: 'cv1',
        categorias: ['c2'],
      });
      concepto = datos.concepto;
      estado = 'BORRADOR';
      return ruta.fulfill({ status: 201, json: vista() });
    }
    if (partes[4] === 'vista-previa') {
      return ruta.fulfill({ json: { hermanos: 2, recibos: 2, total: 40, yaExistian: 0 } });
    }
    if (partes[4] === 'emision') {
      estado = 'EMITIDA';
      return ruta.fulfill({ json: { hermanos: 2, recibos: 2, total: 40, yaExistian: 0 } });
    }
    if (partes[4] === 'cobros') {
      cobrados = peticion.postDataJSON().hermanos;
      return ruta.fulfill({ json: { recibos: cobrados.length, importe: 20 * cobrados.length } });
    }
    if (partes[4] === 'asistentes') {
      estado = 'COMPLETA';
      return ruta.fulfill({ json: { hermanos: 1, recibos: 1, total: 20, yaExistian: 0 } });
    }
    return ruta.fulfill({ json: vista() });
  });
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations).toEqual([]);
}

test.describe('Cobro por asistencia', () => {
  test('cobra a los presentes de una convocatoria y añade a quien faltaba', async ({ page }) => {
    await simularApi(page);
    await page.goto('/gestion/tesoreria/extraordinarias/nueva?convocatoria=cv1');

    await expect(page.getByLabel('Convocatoria celebrada')).toHaveValue('cv1');
    await expect(page.getByLabel('Concepto (aparece en el recibo)')).toHaveValue(
      'Asistencia: Comida de convivencia',
    );
    await page.getByLabel('A prueba').check();
    await page.getByLabel('Importe por hermano').fill('20');
    await sinErroresAccesibilidad(page);
    await page.getByRole('button', { name: 'Guardar' }).click();
    await expect(page.getByText('Cuota guardada.')).toBeVisible();
    await expect(page.getByText('5 presentes con ficha')).toBeVisible();
    await expect(page.getByText(/No se cobra a: 1 presentes sin ficha/)).toBeVisible();

    await page.getByRole('button', { name: 'Ver cuántos recibos saldrán' }).click();
    await page.getByRole('button', { name: 'Emitir recibos' }).click();
    await expect(page.getByText('Cuota emitida: se han creado 2 recibos.')).toBeVisible();
    await expect(page.getByText(/31 Hermano Tercero/)).toBeVisible();
    await sinErroresAccesibilidad(page);

    page.once('dialog', (d) => d.accept());
    await page.getByRole('button', { name: 'Añadir los que faltan y emitir sus recibos' }).click();
    await expect(page.getByText('Hermano añadido. Se han creado 1 recibos.')).toBeVisible();
    await expect(
      page.getByRole('button', { name: 'Añadir los que faltan y emitir sus recibos' }),
    ).toHaveCount(0);

    await page.getByLabel(/11 Hermano Primero/).check();
    await sinErroresAccesibilidad(page);
    page.once('dialog', (d) => d.accept());
    await page.getByRole('button', { name: 'Apuntar el cobro (1)' }).click();
    await expect(page.getByText('Cobro apuntado en 1 recibos.')).toBeVisible();
    await expect(page.getByLabel(/11 Hermano Primero/)).toBeDisabled();
  });
});
