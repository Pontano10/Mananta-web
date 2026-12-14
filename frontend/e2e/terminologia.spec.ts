import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Terminología por tipo de entidad, cargos y actos (S11), con la API simulada: la misma pantalla dice
 * «cuartel» en una corporación y «casa hermandad» en una cofradía, y el Administrador edita sus actos.
 */

type Tipo = 'CORPORACION' | 'COFRADIA';

function configuracion(tipo: Tipo) {
  return {
    tipo,
    nombre: 'Entidad de prueba',
    cif: 'G12345674',
    direccion: null,
    localidad: null,
    provincia: null,
    codigoPostal: null,
    telefono: null,
    emailContacto: null,
    emailRespuesta: null,
    colorPrimario: null,
    colorSecundario: null,
    ibanFinal: null,
    acreedorSepa: null,
    inicioEjercicioMes: 1,
    inicioEjercicioDia: 1,
    nombreSede: null,
    logoUrl: null,
    modulos: [
      { modulo: 'RESERVAS', activo: false },
      { modulo: 'DONATIVOS', activo: false },
      { modulo: 'FACTURACION', activo: false },
    ],
  };
}

async function simularApi(page: Page, tipo: Tipo) {
  const entidad = { id: 'e1', nombre: 'Entidad de prueba', tipo };
  let actos = [
    { id: 'a1', nombre: 'Junta ordinaria' },
    { id: 'a2', nombre: 'Junta extraordinaria' },
    { id: 'a3', nombre: 'Culto' },
  ];
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
        superAdmin: false,
        entidadActiva: entidad,
        entidades: [entidad],
        permisos: ['ACCESOS:EDITAR', 'CONFIGURACION:EDITAR'],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/entidad/configuracion', (ruta) =>
    ruta.fulfill({ json: configuracion(tipo) }),
  );
  await page.route('**/api/entidad/cargos', (ruta) =>
    ruta.fulfill({ json: [{ id: 'c1', nombre: 'Vocal', codigo: 'VOCAL', tipo: 'CARGO' }] }),
  );
  await page.route('**/api/entidad/actos', async (ruta) => {
    if (ruta.request().method() === 'POST') {
      const nuevo = { id: 'a4', nombre: ruta.request().postDataJSON().nombre };
      actos = [...actos, nuevo];
      await ruta.fulfill({ status: 201, json: nuevo });
      return;
    }
    await ruta.fulfill({ json: actos });
  });
  await page.route('**/api/entidad/actos/*', async (ruta) => {
    const id = new URL(ruta.request().url()).pathname.split('/').at(-1);
    actos = actos.filter((a) => a.id !== id);
    await ruta.fulfill({ status: 204 });
  });
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
}

for (const [tipo, sede, presidencia] of [
  ['CORPORACION', 'cuartel', 'Presidencia'],
  ['COFRADIA', 'casa hermandad', 'Cofrade Mayor'],
] as const) {
  test(`la misma pantalla habla de «${sede}» en una entidad de tipo ${tipo}`, async ({ page }) => {
    await simularApi(page, tipo);

    await page.goto('/gestion/configuracion');
    await expect(page.getByText(`se usará «${sede}»`)).toBeVisible();

    await page.goto('/gestion/cargos-actos');
    await expect(page.getByText(`Administrador, ${presidencia}, Tesorería`)).toBeVisible();
  });
}

for (const [nombre, tamano] of [
  ['móvil', { width: 360, height: 740 }],
  ['escritorio', { width: 1440, height: 900 }],
] as const) {
  test.describe(`Cargos y actos (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('el Administrador añade un acto y borra otro tras confirmar', async ({ page }) => {
      await simularApi(page, 'COFRADIA');
      await page.goto('/gestion/cargos-actos');

      await expect(page.getByRole('heading', { level: 1, name: 'Cargos y actos' })).toBeVisible();
      await expect(page.getByText('Junta extraordinaria')).toBeVisible();
      await sinErroresAccesibilidad(page);

      await page.getByRole('textbox', { name: 'Nombre del acto nuevo' }).fill('Convivencia');
      await page.getByRole('button', { name: 'Añadir' }).nth(1).click();
      await expect(page.getByText('Convivencia')).toBeVisible();

      await page.getByRole('button', { name: 'Borrar «Culto»' }).click();
      await expect(page.getByRole('alertdialog')).toContainText('«Culto»');
      await page.getByRole('button', { name: 'Sí, borrar' }).click();
      await expect(page.getByText('Culto', { exact: true })).toHaveCount(0);
      await sinErroresAccesibilidad(page);
    });
  });
}
