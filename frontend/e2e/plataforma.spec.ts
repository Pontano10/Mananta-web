import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/** Flujo del SuperAdmin en la plataforma de entidades (S08), con la API simulada. */

const YO = {
  usuario: { id: 'u1', nombre: 'Sofía', correo: 'sofia@example.test' },
  superAdmin: true,
  entidadActiva: null,
  entidades: [],
  permisos: [],
};

const FICHA = {
  entidad: {
    id: 'e9',
    tipo: 'COFRADIA',
    slug: 'cofradia-de-la-humildad',
    estado: 'PRUEBA',
    motivoEstado: null,
    finPrueba: null,
    logoFicheroId: null,
    datos: {
      nombre: 'Cofradía de la Humildad',
      cif: 'G12345674',
      direccion: null,
      localidad: 'Puente Genil',
      provincia: 'Córdoba',
      codigoPostal: '14500',
      telefono: null,
      emailContacto: null,
      colorPrimario: '#1F4E79',
      colorSecundario: null,
      iban: null,
      acreedorSepa: null,
      inicioEjercicioMes: 1,
      inicioEjercicioDia: 1,
    },
    creado: '2026-12-14T10:00:00Z',
    actualizado: '2026-12-14T10:00:00Z',
  },
  perfiles: [
    { id: 'p1', codigo: 'ADMINISTRADOR', nombre: 'Administrador', tipo: 'BASE', editable: false },
    { id: 'p2', codigo: 'PRESIDENCIA', nombre: 'Cofrade Mayor', tipo: 'BASE', editable: false },
    { id: 'p3', codigo: 'PRIOSTE', nombre: 'Prioste', tipo: 'CARGO', editable: true },
  ],
};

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

async function simularApi(page: Page) {
  let creada = false;
  await page.route('**/api/yo', (ruta) => ruta.fulfill({ json: YO }));
  await page.route('**/api/plataforma/entidades?*', (ruta) =>
    ruta.fulfill({
      json: {
        elementos: creada
          ? [
              {
                id: 'e9',
                tipo: 'COFRADIA',
                nombre: 'Cofradía de la Humildad',
                localidad: 'Puente Genil',
                estado: 'PRUEBA',
                finPrueba: null,
                creado: '2026-12-14T10:00:00Z',
              },
            ]
          : [],
        pagina: 0,
        tamano: 20,
        total: creada ? 1 : 0,
      },
    }),
  );
  await page.route('**/api/plataforma/entidades', async (ruta) => {
    expect(ruta.request().method()).toBe('POST');
    expect(ruta.request().postDataJSON()).toMatchObject({
      tipo: 'COFRADIA',
      datos: { nombre: 'Cofradía de la Humildad', cif: 'G12345674', colorPrimario: '#1F4E79' },
    });
    creada = true;
    await ruta.fulfill({ status: 201, json: FICHA });
  });
  await page.route('**/api/plataforma/entidades/e9', (ruta) => ruta.fulfill({ json: FICHA }));
}

for (const [nombre, tamano] of [
  ['móvil', { width: 360, height: 740 }],
  ['escritorio', { width: 1440, height: 900 }],
] as const) {
  test.describe(`Plataforma de entidades (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('el SuperAdmin da de alta una cofradía y ve su ficha', async ({ page }) => {
      await simularApi(page);
      await page.goto('/plataforma');

      await expect(page.getByRole('heading', { level: 1, name: 'Entidades' })).toBeVisible();
      await expect(page.getByText('No hay entidades que cumplan la búsqueda.')).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: 'Nueva entidad' }).click();
      await expect(page.getByRole('heading', { level: 1, name: 'Nueva entidad' })).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      await page.getByRole('combobox', { name: 'Tipo' }).click();
      await page.getByRole('option', { name: 'Cofradía' }).click();
      await page.getByRole('textbox', { name: 'Nombre' }).fill('Cofradía de la Humildad');
      await page.getByRole('textbox', { name: 'CIF' }).fill('G12345674');
      // Un color claro se avisa antes de enviar.
      await page.getByRole('textbox', { name: 'Color principal' }).fill('#FFFF00');
      await page.getByRole('button', { name: 'Dar de alta' }).click();
      await expect(page.getByText('Este color es demasiado claro')).toBeVisible();
      await page.getByRole('textbox', { name: 'Color principal' }).fill('#1F4E79');
      await page.getByRole('button', { name: 'Dar de alta' }).click();

      await expect(
        page.getByRole('heading', { level: 1, name: 'Cofradía de la Humildad' }),
      ).toBeVisible();
      await expect(page.getByText('Cofrade Mayor')).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: 'Volver a las entidades' }).click();
      await expect(page.getByRole('link', { name: /Cofradía de la Humildad/ })).toBeVisible();
    });
  });
}
