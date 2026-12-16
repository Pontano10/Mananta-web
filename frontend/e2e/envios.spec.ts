import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Página pública de un enlace de envío (S26), con la API simulada: sin sesión ni menú, el token va en el
 * fragmento de la dirección (nunca en la URL de la petición), se descargan los documentos y un enlace
 * que no se puede usar se explica con un mensaje único. Datos inventados.
 */

const TOKEN = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQ';

async function sinSesion(page: Page) {
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({ status: 401, json: { error: 'no_autenticado', status: 401 } }),
  );
}

test.describe('Enlace de envío', () => {
  test('muestra los documentos, los descarga y no lleva menú', async ({ page }) => {
    await sinSesion(page);
    const peticiones: { url: string; cuerpo: unknown }[] = [];
    await page.route('**/api/enlaces/consultar', async (ruta) => {
      peticiones.push({ url: ruta.request().url(), cuerpo: ruta.request().postDataJSON() });
      await ruta.fulfill({
        json: {
          entidad: 'Corporación de prueba',
          tipoEntidad: 'CORPORACION',
          nombreSede: null,
          colorPrimario: '#6b1d2e',
          nombre: 'Ana',
          asunto: 'Documentación de marzo',
          mensaje: 'Lo tratado en la junta.',
          caducaEl: '2030-04-09',
          elementos: [
            { orden: 1, tipo: 'ACTA', titulo: 'Acta n.º 1/2030', disponible: true },
            { orden: 2, tipo: 'DOCUMENTO', titulo: 'Estatutos', disponible: false },
          ],
        },
      });
    });
    const descargas: unknown[] = [];
    await page.route('**/api/enlaces/descargar', async (ruta) => {
      descargas.push(ruta.request().postDataJSON());
      await ruta.fulfill({
        status: 200,
        contentType: 'application/pdf',
        headers: { 'Content-Disposition': 'attachment; filename="acta-1-2030.pdf"' },
        body: '%PDF-1.4 prueba',
      });
    });

    await page.goto(`/enlace#${TOKEN}`);
    await expect(page.getByRole('heading', { name: 'Documentación de marzo' })).toBeVisible();
    await expect(page.getByText('Lo tratado en la junta.')).toBeVisible();
    await expect(page.getByText('Ya no está disponible')).toBeVisible();
    await expect(page.getByRole('navigation', { name: 'Menú principal' })).toHaveCount(0);

    // El token viaja en el cuerpo, no en la dirección.
    expect(peticiones).toHaveLength(1);
    expect(peticiones[0].url).not.toContain(TOKEN);
    expect(peticiones[0].cuerpo).toEqual({ token: TOKEN });

    const descarga = page.waitForEvent('download');
    await page.getByRole('button', { name: 'Descargar Acta n.º 1/2030' }).click();
    expect((await descarga).suggestedFilename()).toBe('acta-1-2030.pdf');
    expect(descargas).toEqual([{ token: TOKEN, elemento: 1 }]);

    const resultado = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
      .analyze();
    expect(resultado.violations).toEqual([]);
  });

  test('un enlace caducado, revocado o inexistente da el mismo mensaje', async ({ page }) => {
    await sinSesion(page);
    await page.route('**/api/enlaces/consultar', (ruta) =>
      ruta.fulfill({ status: 404, json: { error: 'enlace_no_disponible', status: 404 } }),
    );
    await page.goto(`/enlace#${TOKEN}`);
    await expect(page.getByRole('heading', { name: 'Enlace no disponible' })).toBeVisible();
    await expect(page.getByText('Puede que haya caducado', { exact: false })).toBeVisible();
    const resultado = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
      .analyze();
    expect(resultado.violations).toEqual([]);
  });

  test('sin token en la dirección no se pide nada al servidor', async ({ page }) => {
    await sinSesion(page);
    let llamadas = 0;
    await page.route('**/api/enlaces/**', (ruta) => {
      llamadas++;
      return ruta.fulfill({ status: 404, json: {} });
    });
    await page.goto('/enlace');
    await expect(page.getByRole('heading', { name: 'Enlace no disponible' })).toBeVisible();
    expect(llamadas).toBe(0);
  });
});
