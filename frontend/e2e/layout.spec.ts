import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

const MOVIL = { width: 360, height: 740 };
const ESCRITORIO = { width: 1440, height: 900 };

const YO = {
  usuario: { id: 'u1', nombre: 'Ana Pérez', correo: 'ana@example.test' },
  superAdmin: true,
  entidadActiva: { id: 'e1', nombre: 'Corporación Los Apóstoles', tipo: 'CORPORACION' },
  entidades: [
    { id: 'e1', nombre: 'Corporación Los Apóstoles', tipo: 'CORPORACION' },
    { id: 'e2', nombre: 'Cofradía del Silencio', tipo: 'COFRADIA' },
  ],
  permisos: [],
};

/** Simula `GET /api/yo`: con sesión (datos) o sin ella (401). */
async function sesion(page: Page, yo: object | null) {
  await page.route('**/api/yo', (ruta) =>
    yo
      ? ruta.fulfill({ json: yo })
      : ruta.fulfill({
          status: 401,
          contentType: 'application/problem+json',
          body: JSON.stringify({ status: 401, error: 'no_autenticado' }),
        }),
  );
}

/** Sin errores de accesibilidad WCAG 2.2 A/AA detectables automáticamente. */
async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
}

async function sinDesplazamientoHorizontal(page: Page) {
  const anchos = await page.evaluate(() => ({
    contenido: document.documentElement.scrollWidth,
    ventana: window.innerWidth,
  }));
  expect(anchos.contenido).toBeLessThanOrEqual(anchos.ventana);
}

/** Comprueba la barra superior de un visitante sin sesión y que el botón lleva al login. */
async function barraDeVisitante(page: Page) {
  await sesion(page, null);
  await page.goto('/');
  const barra = page.getByRole('banner');
  const iniciar = barra.getByRole('link', { name: 'Iniciar sesión' });
  await expect(iniciar).toBeVisible();
  await expect(iniciar).toBeInViewport({ ratio: 1 });
  await expect(barra.getByRole('button', { name: 'Cambiar de entidad' })).toHaveCount(0);
  await sinDesplazamientoHorizontal(page);
  await sinErroresAccesibilidad(page);

  const login = page.waitForRequest('**/oauth2/authorization/auth');
  await iniciar.click();
  await login;
}

/** Con sesión: el menú de usuario ofrece «Salir», que cierra la sesión y va a donde diga el BFF. */
async function salirDesdeLaBarra(page: Page) {
  await sesion(page, YO);
  let peticionSalir: { metodo: string; csrf: string | null } | null = null;
  await page.route('**/api/salir', (ruta) => {
    peticionSalir = {
      metodo: ruta.request().method(),
      csrf: ruta.request().headers()['x-xsrf-token'] ?? null,
    };
    return ruta.fulfill({ json: { url: '/?salida' } });
  });
  await page
    .context()
    .addCookies([{ name: 'XSRF-TOKEN', value: 'token-de-prueba', url: 'http://127.0.0.1:4300' }]);
  await page.goto('/');
  const barra = page.getByRole('banner');
  const usuario = barra.getByRole('button', { name: 'Menú de Ana Pérez' });
  await expect(usuario).toBeInViewport({ ratio: 1 });
  await sinDesplazamientoHorizontal(page);
  await usuario.click();
  const salir = page.getByRole('menuitem', { name: 'Salir' });
  await expect(salir).toBeVisible();
  await sinErroresAccesibilidad(page);

  await salir.click();
  await page.waitForURL('**/?salida');
  expect(peticionSalir).toEqual({ metodo: 'POST', csrf: 'token-de-prueba' });
}

test.describe('Móvil (360 px)', () => {
  test.use({ viewport: MOVIL });

  test('sin sesión, la barra ofrece «Iniciar sesión» y no el selector de entidad', async ({
    page,
  }) => {
    await barraDeVisitante(page);
  });

  test('el menú es un cajón accesible con teclado', async ({ page }) => {
    await sesion(page, YO);
    await page.goto('/');
    await expect(page.getByRole('heading', { level: 1, name: 'Inicio' })).toBeVisible();
    await sinDesplazamientoHorizontal(page);

    const boton = page.getByRole('button', { name: 'Menú', exact: true });
    await expect(boton).toHaveAttribute('aria-expanded', 'false');
    const menu = page.getByRole('navigation', { name: 'Menú principal' });
    await expect(menu).toBeHidden();

    await boton.click();
    await expect(boton).toHaveAttribute('aria-expanded', 'true');
    await expect(menu).toBeVisible();
    // El foco entra en el cajón para seguir con el teclado.
    await expect(menu.getByRole('link', { name: 'Inicio' })).toBeFocused();
    await sinErroresAccesibilidad(page);

    // Escape lo cierra y devuelve el foco al botón.
    await page.keyboard.press('Escape');
    await expect(menu).toBeHidden();
    await expect(boton).toBeFocused();

    // Elegir una opción navega y cierra el cajón.
    await page.route('**/api/plataforma/entidades?*', (ruta) =>
      ruta.fulfill({ json: { elementos: [], pagina: 0, tamano: 20, total: 0 } }),
    );
    await boton.click();
    await menu.getByRole('link', { name: 'Plataforma' }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Entidades' })).toBeVisible();
    await expect(menu).toBeHidden();
    await sinDesplazamientoHorizontal(page);
  });

  test('las páginas de error caben y son accesibles', async ({ page }) => {
    await sesion(page, null);
    for (const [ruta, titulo] of [
      ['/no-existe', 'Página no encontrada'],
      ['/sin-permiso', 'Sin permiso'],
      ['/error', 'Algo ha fallado'],
    ]) {
      await page.goto(ruta);
      await expect(page.getByRole('heading', { level: 1, name: titulo })).toBeVisible();
      await expect(page).toHaveTitle(`${titulo} · Mananta`);
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);
    }
  });

  test('con sesión, el menú de usuario ofrece «Salir» y cierra la sesión', async ({ page }) => {
    await salirDesdeLaBarra(page);
  });
});

test.describe('Escritorio (1440 px)', () => {
  test.use({ viewport: ESCRITORIO });

  test('el menú está siempre visible y marca la página actual', async ({ page }) => {
    await sesion(page, YO);
    await page.goto('/gestion');
    const menu = page.getByRole('navigation', { name: 'Menú principal' });
    await expect(menu).toBeVisible();
    await expect(page.getByRole('button', { name: 'Menú', exact: true })).toHaveCount(0);
    await expect(menu.getByRole('link')).toHaveText([
      'Inicio',
      'Mi portal',
      'Gestión',
      'Plataforma',
    ]);
    await expect(menu.getByRole('link', { name: 'Gestión' })).toHaveAttribute(
      'aria-current',
      'page',
    );
    await expect(page.getByText('Corporación Los Apóstoles')).toBeVisible();
    await sinErroresAccesibilidad(page);
  });

  test('el primer Tab llega a «Saltar al contenido» y lleva el foco al contenido', async ({
    page,
  }) => {
    await sesion(page, null);
    await page.goto('/');
    await expect(page.getByRole('heading', { level: 1, name: 'Inicio' })).toBeVisible();
    await page.keyboard.press('Tab');
    const saltar = page.getByRole('link', { name: 'Saltar al contenido' });
    await expect(saltar).toBeFocused();
    await expect(saltar).toBeInViewport();
    await page.keyboard.press('Enter');
    await expect(page.locator('#contenido')).toBeFocused();
  });

  test('sin sesión, la barra ofrece «Iniciar sesión» y no el selector de entidad', async ({
    page,
  }) => {
    await barraDeVisitante(page);
  });

  test('con sesión, la barra muestra el selector de entidad y no «Iniciar sesión»', async ({
    page,
  }) => {
    await sesion(page, YO);
    await page.goto('/');
    const barra = page.getByRole('banner');
    await expect(barra.getByText('Ana Pérez')).toBeVisible();
    await expect(barra.getByRole('button', { name: 'Cambiar de entidad' })).toBeVisible();
    await expect(barra.getByRole('link', { name: 'Iniciar sesión' })).toHaveCount(0);
  });

  test('sin sesión, el menú solo ofrece lo público y un área privada lleva al login', async ({
    page,
  }) => {
    await sesion(page, null);
    await page.goto('/');
    const menu = page.getByRole('navigation', { name: 'Menú principal' });
    await expect(menu.getByRole('link')).toHaveText(['Inicio']);

    const login = page.waitForRequest('**/oauth2/authorization/auth');
    await page.goto('/portal');
    await login;
  });

  test('con sesión, el menú de usuario ofrece «Salir» y cierra la sesión', async ({ page }) => {
    await salirDesdeLaBarra(page);
  });
});
