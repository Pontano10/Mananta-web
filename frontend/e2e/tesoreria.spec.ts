import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Cuotas y recibos (S27), con la API simulada: Tesorería pone la cuota anual, elige el fraccionamiento,
 * genera los recibos de un mes y repetir la generación no duplica nada. Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};

interface Estado {
  importe: number | null;
  recibos: number;
}

async function simularApi(page: Page, estado: Estado) {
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
  const vista = () => ({
    ejercicio: 2030,
    etiqueta: '2030',
    ejercicioActual: 2030,
    inicio: '2030-01-01',
    fin: '2030-12-31',
    fraccionamiento: 'ANUAL',
    prorrateoAltas: false,
    conRecibos: estado.recibos > 0,
    ingreso: {
      activa: false,
      concepto: 'Cuota de ingreso',
      importe: null,
      frecuencia: 'MENSUAL',
      plazos: 1,
      duracionMaxima: 12,
    },
    importes: [{ categoriaId: 'c1', nombre: 'Adulto', activa: true, importeAnual: estado.importe }],
  });
  await page.route('**/api/tesoreria/cuotas**', async (ruta) => {
    const peticion = ruta.request();
    if (peticion.method() === 'PUT' && peticion.url().endsWith('/importes')) {
      estado.importe = peticion.postDataJSON().importes[0].importe;
    }
    await ruta.fulfill({ json: vista() });
  });
  await page.route('**/api/tesoreria/recibos/generacion**', async (ruta) => {
    const peticion = ruta.request();
    const nuevos = estado.recibos === 0 ? 2 : 0;
    const resumen = {
      ejercicio: 2030,
      hastaMes: 1,
      recibos: nuevos,
      total: nuevos * (estado.importe ?? 0),
      yaExistian: estado.recibos,
      noPagan: 0,
      categoriasSinImporte: [],
    };
    if (peticion.method() === 'POST') estado.recibos += nuevos;
    await ruta.fulfill({ json: resumen });
  });
  await page.route('**/api/tesoreria/recibos?**', async (ruta) => {
    const elementos = Array.from({ length: estado.recibos }, (_, i) => ({
      id: `r${i + 1}`,
      ejercicio: 2030,
      numero: `2030/00000${i + 1}`,
      hermanoId: `h${i + 1}`,
      hermanoNumero: i + 1,
      hermanoNombre: i === 0 ? 'Ana Pérez' : 'Blas Gil',
      pagadorId: `h${i + 1}`,
      pagadorNombre: i === 0 ? 'Ana Pérez' : 'Blas Gil',
      concepto: 'Cuota ordinaria 2030',
      importe: estado.importe,
      prorrateado: false,
      formaPago: 'VENTANILLA',
      estado: 'PENDIENTE',
      fechaInicio: '2030-01-01',
      fechaFin: '2030-12-31',
    }));
    await ruta.fulfill({
      json: {
        elementos,
        pagina: 0,
        tamano: 50,
        total: elementos.length,
        totalImporte: elementos.length * (estado.importe ?? 0),
      },
    });
  });
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations).toEqual([]);
}

test.describe('Cuotas y recibos', () => {
  test('pone la cuota, genera los recibos y repetir no duplica', async ({ page }) => {
    const estado: Estado = { importe: null, recibos: 0 };
    await simularApi(page, estado);

    await page.goto('/gestion/tesoreria/cuotas');
    await expect(page.getByRole('heading', { name: 'Cuotas', level: 1 })).toBeVisible();
    const campo = page.getByLabel('Adulto');
    await campo.fill('120');
    await expect(page.getByText('120,00 € por plazo')).toBeVisible();
    await page.getByRole('radio', { name: 'Cada mes' }).check();
    await expect(page.getByText('10,00 € por plazo (12 plazo(s))')).toBeVisible();
    await page.getByRole('button', { name: 'Guardar cuotas' }).click();
    await expect(page.getByText('Cuotas guardadas.')).toBeVisible();
    await sinErroresAccesibilidad(page);

    await page.goto('/gestion/tesoreria/recibos');
    await expect(page.getByText('Aún no hay recibos', { exact: false })).toBeVisible();
    await page.getByRole('button', { name: 'Generar recibos' }).click();
    await expect(page.getByText('Se crearán 2 recibos', { exact: false })).toBeVisible();
    await page.getByRole('button', { name: 'Crear los recibos' }).click();
    await expect(page.getByText('Se han creado 2 recibos.')).toBeVisible();
    await expect(page.getByText('2030/000001')).toBeVisible();
    await expect(page.getByText('Blas Gil').first()).toBeVisible();
    await sinErroresAccesibilidad(page);

    // Repetir la generación: no hay nada nuevo y el botón de crear queda desactivado.
    await page.getByRole('button', { name: 'Generar recibos' }).click();
    await expect(page.getByText('Se crearán 0 recibos', { exact: false })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Crear los recibos' })).toBeDisabled();
    expect(estado.recibos).toBe(2);
  });
});
