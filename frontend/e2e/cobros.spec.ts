import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Cobros manuales y morosidad (S29), con la API simulada: Tesorería cobra un recibo en parte, lo
 * completa y consulta la morosidad. Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};

interface Estado {
  importeCobrado: number;
  cobros: { id: string; fecha: string; importe: number; medio: string; nota: string | null }[];
  version: number;
}

const BASE = {
  id: 'r1',
  ejercicio: 2030,
  numero: '2030/000001',
  hermanoId: 'h1',
  hermanoNumero: 1,
  hermanoNombre: 'Ana Pérez',
  pagadorId: 'h1',
  pagadorNombre: 'Ana Pérez',
  concepto: 'Cuota ordinaria 2030',
  importe: 100,
  prorrateado: false,
  formaPago: 'VENTANILLA',
  fechaInicio: '2030-01-01',
  fechaFin: '2030-12-31',
  tipo: 'ORDINARIA',
};

function recibo(s: Estado) {
  const estado =
    s.importeCobrado === 0 ? 'PENDIENTE' : s.importeCobrado >= 100 ? 'COBRADO' : 'PARCIAL';
  return {
    ...BASE,
    estado,
    importeCobrado: s.importeCobrado,
    pendiente: 100 - s.importeCobrado,
    version: s.version,
  };
}

async function simularApi(page: Page, s: Estado) {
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
  await page.route('**/api/tesoreria/morosidad**', (ruta) =>
    ruta.fulfill({
      json: {
        elementos:
          s.importeCobrado >= 100
            ? []
            : [
                {
                  pagadorId: 'h1',
                  pagadorNumero: 1,
                  pagadorNombre: 'Ana Pérez',
                  recibos: 1,
                  pendiente: 100 - s.importeCobrado,
                  masAntiguo: '2030-01-01',
                  hasta30: 0,
                  hasta90: 0,
                  hasta365: 100 - s.importeCobrado,
                  masDeUnAnio: 0,
                },
              ],
        pagina: 0,
        tamano: 50,
        total: s.importeCobrado >= 100 ? 0 : 1,
        totalPendiente: 100 - s.importeCobrado,
        hasta: '2030-12-31',
        hasta30: 0,
        hasta90: 0,
        hasta365: 100 - s.importeCobrado,
        masDeUnAnio: 0,
      },
    }),
  );
  await page.route('**/api/tesoreria/recibos/r1/cobros', async (ruta) => {
    const datos = ruta.request().postDataJSON();
    const importe = datos.importe ?? 100 - s.importeCobrado;
    s.importeCobrado += importe;
    s.version += 1;
    s.cobros.push({
      id: `c${s.cobros.length + 1}`,
      fecha: datos.fecha,
      importe,
      medio: datos.medio,
      nota: datos.nota ?? null,
    });
    return ruta.fulfill({ json: { recibos: 1, importe } });
  });
  await page.route('**/api/tesoreria/recibos/r1', (ruta) =>
    ruta.fulfill({
      json: {
        recibo: recibo(s),
        cobros: s.cobros.map((c) => ({
          ...c,
          creado: '2030-02-01T10:00:00Z',
          anulado: null,
          motivoAnulacion: null,
        })),
        anulacionMotivo: null,
      },
    }),
  );
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations).toEqual([]);
}

test.describe('Cobros manuales', () => {
  test('cobra en parte, completa el cobro y la morosidad se vacía', async ({ page }) => {
    const estado: Estado = { importeCobrado: 0, cobros: [], version: 0 };
    await simularApi(page, estado);

    await page.goto('/gestion/tesoreria/recibos/r1');
    await expect(page.getByRole('heading', { name: 'Recibo 2030/000001', level: 1 })).toBeVisible();
    await expect(page.getByText('Todavía no hay cobros registrados.')).toBeVisible();
    await sinErroresAccesibilidad(page);

    await page.getByRole('button', { name: 'Registrar cobro' }).click();
    await page.getByLabel('Importe cobrado').fill('40,00');
    await page.getByLabel('Efectivo').check();
    await sinErroresAccesibilidad(page);
    await page.getByRole('button', { name: 'Registrar cobro' }).last().click();
    await expect(page.getByText('Cobro registrado: 40,00 €.')).toBeVisible();
    await expect(page.getByText('Cobrado en parte')).toBeVisible();

    await page.getByRole('button', { name: 'Registrar cobro' }).first().click();
    await page.getByLabel('Transferencia').check();
    await page.getByRole('button', { name: 'Registrar cobro' }).last().click();
    await expect(page.getByText('Cobro registrado: 60,00 €.')).toBeVisible();
    await expect(page.locator('.etiqueta-estado')).toHaveText('Cobrado');
    await expect(page.getByRole('button', { name: 'Anular recibo' })).toHaveCount(0);

    await page.goto('/gestion/tesoreria/morosidad');
    await expect(page.getByText('No hay recibos pendientes vencidos.')).toBeVisible();
    await sinErroresAccesibilidad(page);
  });

  test('la morosidad agrupa por pagador y es accesible', async ({ page }) => {
    await simularApi(page, { importeCobrado: 0, cobros: [], version: 0 });
    // S35: la morosidad es una pestaña de los informes de tesorería.
    await page.goto('/gestion/tesoreria/morosidad');
    await expect(page.getByRole('heading', { name: 'Morosidad', level: 2 })).toBeVisible();
    await expect(page.getByText('1 pagadores deben 100,00 € en total.')).toBeVisible();
    await sinErroresAccesibilidad(page);
  });
});
