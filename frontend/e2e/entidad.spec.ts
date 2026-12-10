import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

const MOVIL = { width: 360, height: 740 };
const ESCRITORIO = { width: 1440, height: 900 };

const APOSTOLES = { id: 'e1', nombre: 'Corporación Los Apóstoles', tipo: 'CORPORACION' };
const SILENCIO = { id: 'e2', nombre: 'Cofradía del Silencio', tipo: 'COFRADIA' };

/**
 * Simula el backend de la sesión con dos entidades: `GET /api/yo` y `PUT /api/yo/entidad-activa`
 * (que cambia la entidad activa de la sesión simulada). Devuelve los ids pedidos al cambiar.
 */
async function backendConDosEntidades(page: Page, activa: typeof APOSTOLES | null) {
  const estado = { activa, cambios: [] as string[] };
  const yo = () => ({
    usuario: { id: 'u1', nombre: 'Ana Pérez', correo: 'ana@example.test' },
    superAdmin: false,
    entidadActiva: estado.activa,
    entidades: [SILENCIO, APOSTOLES],
    permisos: [],
  });
  await page.route('**/api/yo', (ruta) => ruta.fulfill({ json: yo() }));
  await page.route('**/api/yo/entidad-activa', async (ruta) => {
    const { entidadId } = ruta.request().postDataJSON() as { entidadId: string };
    estado.cambios.push(entidadId);
    estado.activa = [APOSTOLES, SILENCIO].find((e) => e.id === entidadId) ?? null;
    await ruta.fulfill({ json: yo() });
  });
  return estado;
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
}

for (const [nombre, tamano] of [
  ['móvil', MOVIL],
  ['escritorio', ESCRITORIO],
] as const) {
  test.describe(`Elección de entidad (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('con varias entidades y ninguna activa, tras entrar hay que elegir', async ({ page }) => {
      const estado = await backendConDosEntidades(page, null);
      await page.goto('/');

      await expect(page).toHaveURL(/\/elegir-entidad$/);
      await expect(page.getByRole('heading', { level: 1 })).toHaveText('Elige tu entidad');
      await sinErroresAccesibilidad(page);
      const anchos = await page.evaluate(() => ({
        contenido: document.documentElement.scrollWidth,
        ventana: window.innerWidth,
      }));
      expect(anchos.contenido).toBeLessThanOrEqual(anchos.ventana);

      await page.getByRole('button', { name: /Cofradía del Silencio/ }).click();

      await expect(page).toHaveURL(/\/$/);
      await expect(page.getByRole('banner')).toContainText('Cofradía del Silencio');
      expect(estado.cambios).toEqual(['e2']);
    });
  });
}

test.describe('Cambio de entidad (escritorio)', () => {
  test.use({ viewport: ESCRITORIO });

  test('el selector de la barra cambia de entidad con el teclado', async ({ page }) => {
    const estado = await backendConDosEntidades(page, APOSTOLES);
    await page.goto('/');
    const barra = page.getByRole('banner');
    await expect(barra).toContainText('Corporación Los Apóstoles');

    await barra.getByRole('button', { name: 'Cambiar de entidad' }).focus();
    await page.keyboard.press('Enter');
    const opciones = page.getByRole('menuitem');
    await expect(opciones).toHaveText(['Cofradía del Silencio', 'Corporación Los Apóstoles']);
    await expect(opciones.nth(1)).toHaveAttribute('aria-current', 'true');
    await sinErroresAccesibilidad(page);

    await page.keyboard.press('Enter');

    await expect(barra).toContainText('Cofradía del Silencio');
    expect(estado.cambios).toEqual(['e2']);
  });
});

test.describe('Cambio de entidad (móvil)', () => {
  test.use({ viewport: MOVIL });

  test('el menú de usuario lleva a elegir otra entidad', async ({ page }) => {
    const estado = await backendConDosEntidades(page, APOSTOLES);
    await page.goto('/');
    const barra = page.getByRole('banner');
    await expect(barra.getByRole('button', { name: 'Cambiar de entidad' })).toBeHidden();

    await barra.getByRole('button', { name: 'Menú de Ana Pérez' }).click();
    await page.getByRole('menuitem', { name: 'Cambiar de entidad' }).click();

    await expect(page).toHaveURL(/\/elegir-entidad$/);
    await expect(page.getByRole('button', { name: /Corporación Los Apóstoles/ })).toHaveAttribute(
      'aria-current',
      'true',
    );
    await page.getByRole('button', { name: /Cofradía del Silencio/ }).click();

    await expect(page).toHaveURL(/\/$/);
    await expect(barra).toContainText('Cofradía del Silencio');
    expect(estado.cambios).toEqual(['e2']);
  });
});
