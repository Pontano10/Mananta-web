import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Mis recibos en el portal (S32), con la API simulada: el hermano ve en el inicio lo pendiente, entra en
 * sus recibos (los suyos y los de su hija), filtra lo pendiente, abre un recibo devuelto y descarga el
 * PDF. Datos inventados.
 */

const ENTIDAD = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };
const YO = { id: 'h1', numero: 7, nombre: 'Ana', apellido1: 'Pérez', apellido2: null };

const RECIBOS = [
  {
    id: 'r1',
    ejercicio: 2026,
    numero: '2026/000012',
    hermanoId: 'h1',
    hermanoNombre: 'Ana Pérez',
    propio: true,
    pagadorNombre: 'Ana Pérez',
    concepto: 'Cuota anual 2026',
    tipo: 'ORDINARIA',
    fechaInicio: '2026-01-01',
    fechaFin: '2026-12-31',
    importe: 60,
    importeCobrado: 60,
    pendiente: 0,
    formaPago: 'VENTANILLA',
    estado: 'COBRADO',
    motivoDevolucion: null,
  },
  {
    id: 'r2',
    ejercicio: 2026,
    numero: '2026/000013',
    hermanoId: 'h2',
    hermanoNombre: 'Lucía Pérez Gil',
    propio: false,
    pagadorNombre: 'Ana Pérez',
    concepto: 'Salida 2026',
    tipo: 'EXTRAORDINARIA',
    fechaInicio: '2026-03-01',
    fechaFin: '2026-03-01',
    importe: 25,
    importeCobrado: 0,
    pendiente: 25,
    formaPago: 'DOMICILIACION',
    estado: 'DEVUELTO',
    motivoDevolucion: 'AM04',
  },
];

async function simularApi(page: Page) {
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Ana', correo: 'x@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: [],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/portal/inicio', (ruta) =>
    ruta.fulfill({ json: { ficha: YO, pagador: null, dependientes: [], solicitud: null } }),
  );
  await page.route('**/api/portal/recibos**', async (ruta) => {
    const url = new URL(ruta.request().url());
    if (url.pathname.endsWith('/resumen')) {
      await ruta.fulfill({ json: { pendientes: 1, importePendiente: 25 } });
    } else if (url.pathname.endsWith('/r2/pdf')) {
      await ruta.fulfill({
        body: '%PDF-1.7',
        headers: {
          'Content-Type': 'application/pdf',
          'Content-Disposition': 'attachment; filename="recibo-2026-000013.pdf"',
        },
      });
    } else if (url.pathname.endsWith('/r2')) {
      await ruta.fulfill({ json: { recibo: RECIBOS[1], pagos: [] } });
    } else {
      const pendientes = url.searchParams.get('soloPendientes') === 'true';
      const elementos = pendientes ? RECIBOS.filter((r) => r.pendiente > 0) : RECIBOS;
      await ruta.fulfill({
        json: {
          elementos,
          pagina: 0,
          tamano: 50,
          total: elementos.length,
          ejercicio: 2026,
          ejercicios: [2026, 2025],
          resumen: { pendientes: 1, importePendiente: 25 },
        },
      });
    }
  });
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
}

for (const [nombre, tamano] of [
  ['móvil', { width: 360, height: 740 }],
  ['escritorio', { width: 1440, height: 900 }],
] as const) {
  test.describe(`Mis recibos (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('ve lo pendiente, filtra, abre un recibo devuelto y descarga el PDF', async ({ page }) => {
      await simularApi(page);
      await page.goto('/portal');
      await expect(page.getByText(/Recibos pendientes: 1 · Total por pagar: 25,00/)).toBeVisible();
      await page.getByRole('link', { name: 'Ver mis recibos' }).click();

      await expect(page.getByRole('heading', { level: 1, name: 'Mis recibos' })).toBeVisible();
      await expect(page.getByRole('link', { name: 'Cuota anual 2026' })).toBeVisible();
      await expect(page.getByText('de Lucía Pérez Gil')).toBeVisible();
      await expect(page.getByText('Devuelto por el banco')).toBeVisible();
      await sinErroresAccesibilidad(page);

      await page.getByRole('checkbox', { name: 'Ver solo lo pendiente de pago' }).check();
      await expect(page).toHaveURL(/pendientes=1/);
      await expect(page.getByRole('link', { name: 'Cuota anual 2026' })).toHaveCount(0);

      await page.getByRole('link', { name: 'Salida 2026' }).click();
      await expect(page.getByRole('heading', { level: 1, name: 'Salida 2026' })).toBeVisible();
      await expect(page.getByText('Saldo insuficiente')).toBeVisible();
      await expect(page.getByText('Todavía no hay ningún pago registrado.')).toBeVisible();
      await sinErroresAccesibilidad(page);

      const descarga = page.waitForEvent('download');
      await page.getByRole('button', { name: 'Descargar en PDF' }).click();
      expect((await descarga).suggestedFilename()).toBe('recibo-2026-000013.pdf');
    });
  });
}
