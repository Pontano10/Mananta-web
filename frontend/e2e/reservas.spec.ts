import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Espacios reservables y franjas (S36), con la API simulada: el Administrador da de alta el cuartel,
 * le añade una franja por horas y ve su horario, días y coste. Sin errores de accesibilidad.
 */

const ENTIDAD = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };

const DIA_COMPLETO = {
  id: 'f1',
  nombre: 'Día completo',
  tipo: 'DIA_COMPLETO',
  horaInicio: null,
  horaFin: null,
  duracionMinHoras: null,
  duracionMaxHoras: null,
  dias: [1, 2, 3, 4, 5, 6, 7],
  coste: null,
  version: 0,
};

async function simularApi(page: Page) {
  const espacio = {
    id: 'c1',
    nombre: 'Cuartel',
    descripcion: null,
    aforo: 80,
    normas: 'Sin fumar.\nDejarlo limpio.',
    antelacionMinDias: 2,
    antelacionMaxDias: 180,
    archivado: false,
    numFranjas: 1,
    franjas: [DIA_COMPLETO] as unknown[],
    version: 0,
  };
  let creado = false;
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: ['RESERVAS:EDITAR'],
        modulos: ['RESERVAS'],
      },
    }),
  );
  await page.route('**/api/reservas/solicitudes/pendientes', (ruta) =>
    ruta.fulfill({ json: { pendientes: 0 } }),
  );
  await page.route('**/api/reservas/espacios?*', (ruta) =>
    ruta.fulfill({ json: creado ? [espacio] : [] }),
  );
  await page.route('**/api/reservas/espacios', async (ruta) => {
    const cuerpo = ruta.request().postDataJSON();
    expect(cuerpo.nombre).toBe('Cuartel');
    creado = true;
    await ruta.fulfill({ status: 201, json: espacio });
  });
  await page.route('**/api/reservas/espacios/c1', (ruta) => ruta.fulfill({ json: espacio }));
  await page.route('**/api/reservas/espacios/c1/franjas', async (ruta) => {
    const cuerpo = ruta.request().postDataJSON();
    expect(cuerpo).toMatchObject({ tipo: 'HORAS', horaInicio: '10:00', horaFin: '22:00' });
    const franja = { ...cuerpo, id: 'f2', version: 0 };
    espacio.franjas = [DIA_COMPLETO, franja];
    espacio.numFranjas = 2;
    await ruta.fulfill({ status: 201, json: franja });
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
  test.describe(`Espacios reservables (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('da de alta el cuartel y le añade una franja por horas', async ({ page }) => {
      await simularApi(page);
      await page.goto('/gestion/reservas');

      await expect(
        page.getByRole('heading', { level: 1, name: 'Espacios reservables' }),
      ).toBeVisible();
      await expect(page.getByText('Todavía no hay espacios reservables.')).toBeVisible();
      await page.getByRole('button', { name: 'Nuevo espacio' }).click();
      // Sin espacios, se propone el nombre de la sede.
      await expect(page.getByRole('textbox', { name: 'Nombre' })).toHaveValue('Cuartel');
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Guardar' }).click();

      await expect(page.getByRole('heading', { level: 1, name: 'Cuartel' })).toBeVisible();
      await expect(page.getByText('Espacio creado con la franja «Día completo».')).toBeVisible();
      await expect(page.getByText('Aforo: 80 personas')).toBeVisible();
      await expect(page.getByText('Todos los días · Gratis')).toBeVisible();
      await sinErroresAccesibilidad(page);

      await page.getByRole('button', { name: 'Nueva franja' }).click();
      await page.getByRole('textbox', { name: 'Nombre' }).fill('Por horas');
      await page.getByLabel('Tipo').selectOption('HORAS');
      await page.getByLabel('Desde las').fill('10:00');
      await page.getByLabel('Hasta las').fill('22:00');
      await page.getByRole('textbox', { name: 'Máximo de horas' }).fill('4');
      await page.getByRole('checkbox', { name: 'Sábado' }).uncheck();
      await page.getByRole('checkbox', { name: 'Domingo' }).uncheck();
      await page.getByRole('textbox', { name: 'Coste por hora (€)' }).fill('5');
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Guardar' }).click();

      await expect(page.getByText('Franja añadida.')).toBeVisible();
      await expect(page.getByText('Por horas, de 10:00 a 22:00 (de 1 a 4 horas)')).toBeVisible();
      await expect(page.getByText(/lun, mar, mié, jue, vie · 5,00\s€ por hora/)).toBeVisible();
    });
  });
}
