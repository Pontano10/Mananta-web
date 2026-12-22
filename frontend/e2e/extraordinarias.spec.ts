import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Cuotas extraordinarias (S28), con la API simulada: Tesorería crea una cuota, mira cuántos recibos
 * saldrán, la emite y después puede retirarla. Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};

interface Cuota {
  id: string;
  concepto: string;
  importe: number;
  fechaCargo: string;
  plazos: number;
  frecuencia: string;
  ingreso: boolean;
  hermano: string | null;
  alcance: string;
  estado: 'BORRADOR' | 'EMITIDA';
  hermanos: number;
  recibos: number;
  total: number;
}

async function simularApi(page: Page, cuotas: Cuota[]) {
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
        importes: [{ categoriaId: 'c1', nombre: 'Adulto', activa: true, importeAnual: 120 }],
      },
    }),
  );
  const vista = (c: Cuota) => ({
    cuota: c,
    descripcion: null,
    categorias: [],
    hermanos: [],
    version: 1,
  });
  await page.route('**/api/tesoreria/extraordinarias**', async (ruta) => {
    const peticion = ruta.request();
    const url = new URL(peticion.url());
    const partes = url.pathname.split('/').filter(Boolean); // api, tesoreria, extraordinarias, id?, accion?
    const cuota = cuotas.find((c) => c.id === partes[3]);
    if (peticion.method() === 'POST' && partes.length === 3) {
      const datos = peticion.postDataJSON();
      const nueva: Cuota = {
        id: 'x1',
        concepto: datos.concepto,
        importe: datos.importe,
        fechaCargo: datos.fechaCargo,
        plazos: datos.plazos,
        frecuencia: datos.frecuencia,
        ingreso: false,
        hermano: null,
        alcance: datos.alcance,
        estado: 'BORRADOR',
        hermanos: 0,
        recibos: 0,
        total: 0,
      };
      cuotas.push(nueva);
      return ruta.fulfill({ status: 201, json: vista(nueva) });
    }
    if (cuota && partes[4] === 'vista-previa') {
      return ruta.fulfill({
        json: { hermanos: 3, recibos: 3, total: cuota.importe * 3, yaExistian: 0 },
      });
    }
    if (cuota && partes[4] === 'emision' && peticion.method() === 'POST') {
      Object.assign(cuota, {
        estado: 'EMITIDA',
        hermanos: 3,
        recibos: 3,
        total: cuota.importe * 3,
      });
      return ruta.fulfill({ json: { hermanos: 3, recibos: 3, total: cuota.total, yaExistian: 0 } });
    }
    if (cuota && partes[4] === 'emision' && peticion.method() === 'DELETE') {
      Object.assign(cuota, { estado: 'BORRADOR', hermanos: 0, recibos: 0, total: 0 });
      return ruta.fulfill({ status: 204 });
    }
    if (cuota) return ruta.fulfill({ json: vista(cuota) });
    return ruta.fulfill({
      json: { elementos: cuotas, pagina: 0, tamano: 25, total: cuotas.length },
    });
  });
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations).toEqual([]);
}

test.describe('Cuotas extraordinarias', () => {
  test('crea una cuota, mira la vista previa, la emite y la retira', async ({ page }) => {
    const cuotas: Cuota[] = [];
    await simularApi(page, cuotas);

    await page.goto('/gestion/tesoreria/extraordinarias');
    await expect(
      page.getByRole('heading', { name: 'Cuotas extraordinarias', level: 1 }),
    ).toBeVisible();
    await expect(page.getByText('Aún no hay cuotas extraordinarias.')).toBeVisible();
    await page.getByRole('link', { name: 'Nueva cuota extraordinaria' }).click();

    await page.getByLabel('Concepto (aparece en el recibo)').fill('Túnicas nuevas');
    await page.getByLabel('Importe por hermano').fill('25');
    await page.getByLabel('Cuántos plazos').selectOption('3');
    await expect(page.getByText('Cada plazo es de 8,33 €; el último, 8,34 €.')).toBeVisible();
    await sinErroresAccesibilidad(page);
    await page.getByRole('button', { name: 'Guardar' }).click();
    await expect(page.getByText('Cuota guardada.')).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Túnicas nuevas', level: 1 })).toBeVisible();

    await expect(page.getByRole('button', { name: 'Emitir recibos' })).toBeDisabled();
    await page.getByRole('button', { name: 'Ver cuántos recibos saldrán' }).click();
    await expect(
      page.getByText('Se emitirán 3 recibos por 75,00 €', { exact: false }),
    ).toBeVisible();
    await page.getByRole('button', { name: 'Emitir recibos' }).click();
    await expect(page.getByText('Cuota emitida: se han creado 3 recibos.')).toBeVisible();
    await expect(page.getByLabel('Importe por hermano')).toBeDisabled();
    await sinErroresAccesibilidad(page);

    page.once('dialog', (d) => d.accept());
    await page.getByRole('button', { name: 'Retirar la emisión' }).click();
    await expect(page.getByText('Emisión retirada')).toBeVisible();
    expect(cuotas[0].estado).toBe('BORRADOR');
  });
});
