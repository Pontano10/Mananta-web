import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Configuración de la entidad por su Administrador (S10), con la API simulada: cambia los colores y
 * los ve aplicados al instante, y al activar Reservas el módulo aparece en el menú.
 */

const ENTIDAD = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };

function configuracion(estado: { color: string | null; reservas: boolean }) {
  return {
    tipo: 'CORPORACION',
    nombre: 'Corporación de prueba',
    cif: 'G12345674',
    direccion: null,
    localidad: 'Puente Genil',
    provincia: 'Córdoba',
    codigoPostal: '14500',
    telefono: null,
    emailContacto: null,
    emailRespuesta: null,
    colorPrimario: estado.color,
    colorSecundario: null,
    ibanFinal: '1332',
    acreedorSepa: null,
    inicioEjercicioMes: 1,
    inicioEjercicioDia: 1,
    logoUrl: null,
    modulos: [
      { modulo: 'RESERVAS', activo: estado.reservas },
      { modulo: 'DONATIVOS', activo: false },
      { modulo: 'FACTURACION', activo: false },
    ],
  };
}

async function simularApi(page: Page) {
  const estado = { color: null as string | null, reservas: false };
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
        superAdmin: false,
        entidadActiva: { ...ENTIDAD, colorPrimario: estado.color },
        entidades: [ENTIDAD],
        // El Administrador empieza con Editar en todos los módulos (matriz inicial de S12).
        permisos: ['ACCESOS:EDITAR', 'CONFIGURACION:EDITAR', 'RESERVAS:EDITAR'],
        modulos: estado.reservas ? ['RESERVAS'] : [],
      },
    }),
  );
  await page.route('**/api/entidad/configuracion', async (ruta) => {
    if (ruta.request().method() === 'PUT') {
      const cuerpo = ruta.request().postDataJSON();
      expect(cuerpo).not.toHaveProperty('cif');
      expect(cuerpo.iban).toBeNull();
      estado.color = cuerpo.colorPrimario;
    }
    await ruta.fulfill({ json: configuracion(estado) });
  });
  await page.route('**/api/reservas/espacios?*', (ruta) => ruta.fulfill({ json: [] }));
  await page.route('**/api/entidad/suscripcion/cobros', (ruta) =>
    ruta.fulfill({
      json: {
        mandato: {
          referencia: 'MNT-CORP-01',
          titular: 'Corporación de prueba',
          ibanFinal: '6789',
          fechaFirma: '2026-11-02',
          estado: 'VIGENTE',
        },
        acreedorNombre: 'Mananta',
        acreedorIdentificador: 'ES12000B12345678',
        cuotas: [
          { id: 'q1', mes: '2027-01', importe: 15, estado: 'COBRADA', fechaCobro: '2027-01-05' },
        ],
      },
    }),
  );
  await page.route('**/api/entidad/suscripcion', (ruta) =>
    ruta.fulfill({
      json: {
        estado: 'PRUEBA',
        finPrueba: '2027-01-20',
        activaDesde: null,
        tramos: [
          { hastaHermanos: 50, importe: 15 },
          { hastaHermanos: null, importe: 25 },
        ],
        cuota: { planNombre: 'Plan general', hermanosActivos: 12, tramo: 1, importe: 15 },
      },
    }),
  );
  await page.route('**/api/entidad/configuracion/modulos/RESERVAS', async (ruta) => {
    estado.reservas = ruta.request().postDataJSON().activo;
    await ruta.fulfill({ json: configuracion(estado) });
  });
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
}

const colorPrimario = (page: Page) =>
  page.evaluate(() =>
    document.documentElement.style.getPropertyValue('--color-primario').trim().toLowerCase(),
  );

for (const [nombre, tamano] of [
  ['móvil', { width: 360, height: 740 }],
  ['escritorio', { width: 1440, height: 900 }],
] as const) {
  test.describe(`Configuración de la entidad (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('el Administrador cambia el color y activa Reservas', async ({ page }) => {
      await simularApi(page);
      await page.goto('/gestion/configuracion');

      await expect(
        page.getByRole('heading', { level: 1, name: 'Configuración de la entidad' }),
      ).toBeVisible();
      await expect(page.getByText('termina en 1332')).toBeVisible();
      await sinErroresAccesibilidad(page);

      await page.getByRole('textbox', { name: 'Color principal' }).fill('#1D3B6B');
      await page.getByRole('button', { name: 'Guardar cambios' }).click();
      await expect(page.getByText('Cambios guardados.')).toBeVisible();
      await expect.poll(() => colorPrimario(page)).toBe('#1d3b6b');

      const menuReservas = page.getByRole('link', { name: 'Reservas', exact: true });
      if (nombre === 'móvil') await page.getByRole('button', { name: 'Menú', exact: true }).click();
      await expect(menuReservas).toHaveCount(0);
      if (nombre === 'móvil') await page.locator('.mat-drawer-backdrop').click();

      await page.getByRole('switch', { name: /Reservas/ }).click();
      await expect(page.getByRole('switch', { name: /Reservas/ })).toBeChecked();
      if (nombre === 'móvil') await page.getByRole('button', { name: 'Menú', exact: true }).click();
      await menuReservas.click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Espacios reservables' }),
      ).toBeVisible();
      await expect(page.getByText('Todavía no hay espacios reservables.')).toBeVisible();
    });
  });
}
