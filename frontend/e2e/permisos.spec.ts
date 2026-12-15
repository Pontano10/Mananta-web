import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Matriz de permisos (S12), con la API simulada: el Administrador da «Ver» en Tesorería a un cargo y lo
 * guarda; crea un perfil personalizado y aparece en la matriz. En móvil y en escritorio, sin errores de
 * accesibilidad.
 */

const MODULOS = [
  'CONFIGURACION',
  'ACCESOS',
  'CENSO',
  'TABLON',
  'CALENDARIO',
  'DOCUMENTOS',
  'SECRETARIA',
  'TESORERIA',
  'RESERVAS',
  'DONATIVOS',
  'FACTURACION',
];

interface Fila {
  id: string;
  codigo: string;
  nombre: string;
  tipo: string;
  permisos: Record<string, string>;
  fijos: string[];
}

async function simularApi(page: Page) {
  const entidad = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };
  const guardados: { perfil: string; cuerpo: unknown }[] = [];
  let personalizados: { id: string; nombre: string }[] = [];
  const filas: Fila[] = [
    {
      id: 'p-admin',
      codigo: 'ADMINISTRADOR',
      nombre: 'Administrador',
      tipo: 'BASE',
      permisos: Object.fromEntries(MODULOS.map((m) => [m, 'EDITAR'])),
      fijos: ['CONFIGURACION', 'ACCESOS'],
    },
    { id: 'p-vocal', codigo: 'VOCAL', nombre: 'Vocal', tipo: 'CARGO', permisos: {}, fijos: [] },
  ];
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
        superAdmin: false,
        entidadActiva: entidad,
        entidades: [entidad],
        permisos: ['ACCESOS:EDITAR', 'CONFIGURACION:EDITAR'],
        modulos: ['DONATIVOS'],
      },
    }),
  );
  await page.route('**/api/entidad/permisos', (ruta) =>
    ruta.fulfill({
      json: {
        modulos: MODULOS,
        perfiles: [
          ...filas,
          ...personalizados.map((p) => ({
            ...p,
            codigo: 'P',
            tipo: 'PERSONALIZADO',
            permisos: {},
            fijos: [],
          })),
        ],
      },
    }),
  );
  await page.route('**/api/entidad/permisos/*', async (ruta) => {
    const perfil = new URL(ruta.request().url()).pathname.split('/').at(-1)!;
    const cuerpo = ruta.request().postDataJSON() as { permisos: Record<string, string> };
    guardados.push({ perfil, cuerpo });
    const fila = filas.find((f) => f.id === perfil)!;
    fila.permisos = cuerpo.permisos;
    await ruta.fulfill({ json: fila });
  });
  await page.route('**/api/entidad/perfiles-personalizados', async (ruta) => {
    if (ruta.request().method() === 'POST') {
      const nuevo = { id: 'pp1', nombre: ruta.request().postDataJSON().nombre };
      personalizados = [...personalizados, nuevo];
      await ruta.fulfill({ status: 201, json: nuevo });
      return;
    }
    await ruta.fulfill({ json: personalizados });
  });
  return guardados;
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
  test.describe(`Permisos (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('el Administrador da Ver en Tesorería a un cargo y crea un perfil', async ({ page }) => {
      const guardados = await simularApi(page);
      await page.goto('/gestion/permisos');

      await expect(page.getByRole('heading', { level: 1, name: 'Permisos' })).toBeVisible();
      await expect(page.getByText('Fijo', { exact: true }).first()).toBeVisible();
      await sinErroresAccesibilidad(page);

      const casilla = page.getByRole('combobox', { name: 'Permiso de Vocal en Tesorería' });
      await casilla.selectOption('VER');
      await page.getByRole('button', { name: 'Guardar los permisos de «Vocal»' }).click();
      await expect(page.getByText('Permisos de «Vocal» guardados.')).toBeVisible();
      expect(guardados).toEqual([
        { perfil: 'p-vocal', cuerpo: { permisos: { TESORERIA: 'VER' } } },
      ]);
      await expect(casilla).toHaveValue('VER');

      await page.getByRole('textbox', { name: 'Nombre del perfil nuevo' }).fill('Archivero');
      await page.getByRole('button', { name: 'Añadir' }).click();
      await expect(
        page.getByRole('combobox', { name: 'Permiso de Archivero en Censo' }),
      ).toBeVisible();
      await sinErroresAccesibilidad(page);
    });
  });
}
