import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Solicitud y aprobación de reservas (S37), con la API simulada: un hermano pide la tarde del cuartel
 * desde su portal y Secretaría la aprueba desde Reservas. Sin errores de accesibilidad.
 */

const ENTIDAD = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };

function diaDentroDe(dias: number): string {
  const hoy = new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid' }).format(new Date());
  const [a, m, d] = hoy.split('-').map(Number);
  return new Date(Date.UTC(a, m - 1, d + dias)).toISOString().slice(0, 10);
}

const FECHA = diaDentroDe(10);

const ESPACIO = {
  id: 'c1',
  nombre: 'Cuartel',
  descripcion: 'La sede entera',
  aforo: 80,
  normas: 'Sin fumar.\nDejarlo limpio.',
  antelacionMinDias: 2,
  antelacionMaxDias: 180,
  archivado: false,
  numFranjas: 2,
  franjas: [
    {
      id: 'f-manana',
      nombre: 'Mañana',
      tipo: 'MEDIO_DIA',
      horaInicio: '09:00:00',
      horaFin: '14:00:00',
      duracionMinHoras: null,
      duracionMaxHoras: null,
      dias: [1, 2, 3, 4, 5, 6, 7],
      coste: 20,
      version: 0,
    },
    {
      id: 'f-tarde',
      nombre: 'Tarde',
      tipo: 'MEDIO_DIA',
      horaInicio: '16:00:00',
      horaFin: '21:00:00',
      duracionMinHoras: null,
      duracionMaxHoras: null,
      dias: [1, 2, 3, 4, 5, 6, 7],
      coste: 20,
      version: 0,
    },
  ],
  version: 0,
};

function reserva(cambios: Record<string, unknown> = {}) {
  return {
    id: 'r1',
    espacioId: 'c1',
    espacioNombre: 'Cuartel',
    franjaNombre: 'Tarde',
    tipoFranja: 'MEDIO_DIA',
    fecha: FECHA,
    horaInicio: '16:00:00',
    horaFin: '21:00:00',
    importe: 20,
    uso: 'Comida de hermandad',
    personas: 30,
    estado: 'PENDIENTE',
    motivo: null,
    sinCoste: false,
    hermanoId: 'h1',
    hermanoNumero: 12,
    hermanoNombre: 'Ana Prueba',
    creado: '2026-01-01T10:00:00Z',
    resuelta: null,
    reciboId: null,
    chocaConAprobada: false,
    version: 0,
    ...cambios,
  };
}

async function simularApi(page: Page, permisos: string[]) {
  let pedida = false;
  let aprobada = false;
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos,
        modulos: ['RESERVAS'],
      },
    }),
  );
  await page.route('**/api/reservas/portal/espacios', (ruta) => ruta.fulfill({ json: [ESPACIO] }));
  await page.route('**/api/reservas/portal/espacios/c1/ocupacion?*', (ruta) =>
    ruta.fulfill({ json: [{ fecha: FECHA, horaInicio: '09:00:00', horaFin: '14:00:00' }] }),
  );
  await page.route('**/api/reservas/portal/mias', (ruta) =>
    ruta.fulfill({ json: pedida ? [reserva({ hermanoId: null, hermanoNombre: null })] : [] }),
  );
  await page.route('**/api/reservas/portal', async (ruta) => {
    const cuerpo = ruta.request().postDataJSON();
    expect(cuerpo).toMatchObject({ espacioId: 'c1', franjaId: 'f-tarde', fecha: FECHA });
    expect(cuerpo.aceptaNormas).toBe(true);
    pedida = true;
    await ruta.fulfill({ status: 201, json: reserva() });
  });
  await page.route('**/api/reservas/solicitudes/pendientes', (ruta) =>
    ruta.fulfill({ json: { pendientes: aprobada ? 0 : 1 } }),
  );
  await page.route('**/api/reservas/solicitudes?*', (ruta) =>
    ruta.fulfill({
      json: {
        elementos: aprobada ? [] : [reserva()],
        total: aprobada ? 0 : 1,
        pagina: 0,
        tamano: 50,
      },
    }),
  );
  await page.route('**/api/reservas/solicitudes/r1/aprobar', async (ruta) => {
    expect(ruta.request().postDataJSON()).toEqual({ version: 0, sinCoste: false });
    aprobada = true;
    await ruta.fulfill({ json: reserva({ estado: 'APROBADA', version: 1 }) });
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
  test.describe(`Reservas (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('un hermano pide la tarde del cuartel desde su portal', async ({ page }) => {
      await simularApi(page, []);
      await page.goto('/portal/reservas');
      await expect(page.getByRole('heading', { level: 1, name: 'Reservas' })).toBeVisible();
      await expect(page.getByText('Todavía no has pedido ninguna reserva.')).toBeVisible();
      await page.getByRole('link', { name: 'Pedir una reserva' }).click();

      await expect(page.getByText('Dejarlo limpio.')).toBeVisible();
      await page.getByLabel('Día').fill(FECHA);
      await page.getByLabel('Día').dispatchEvent('change');
      await expect(page.getByText('De 09:00 a 14:00', { exact: true })).toBeVisible();
      await page.getByRole('radio', { name: /Tarde/ }).check();
      await expect(page.getByText(/Importe: 20,00\s€/)).toBeVisible();
      await page.getByLabel('Para qué lo necesitas').fill('Comida de hermandad');
      await page.getByLabel('Número de personas (opcional)').fill('30');
      await page.getByRole('checkbox', { name: 'He leído y acepto las normas de uso.' }).check();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Enviar solicitud' }).click();

      await expect(page.getByText('Solicitud enviada.', { exact: false })).toBeVisible();
      await expect(page.getByText('Pendiente')).toBeVisible();
      await sinErroresAccesibilidad(page);
    });

    test('Secretaría aprueba la solicitud', async ({ page }) => {
      await simularApi(page, ['RESERVAS:EDITAR']);
      await page.goto('/gestion/reservas/solicitudes');
      await expect(
        page.getByRole('heading', { level: 1, name: 'Solicitudes de reserva' }),
      ).toBeVisible();
      await expect(page.getByText('Pide: n.º 12, Ana Prueba')).toBeVisible();
      await page.getByRole('button', { name: 'Aprobar' }).click();
      await expect(page.getByText('¿Aprobar esta reserva?', { exact: false })).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('group').getByRole('button', { name: 'Sí, aprobar' }).click();
      await expect(page.getByText('Reserva aprobada. Se ha avisado al hermano.')).toBeVisible();
      await expect(page.getByText('No hay solicitudes pendientes.')).toBeVisible();
      await sinErroresAccesibilidad(page);
    });
  });
}
