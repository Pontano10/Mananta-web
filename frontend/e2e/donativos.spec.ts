import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Donativos (S41), con la API simulada: Tesorería registra un donativo en efectivo eligiendo el
 * donante, da de alta un hermano como donante y configura el certificado. Sin errores de
 * accesibilidad.
 */

const ENTIDAD = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };
const ANIO = Number(
  new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid' }).format(new Date()).slice(0, 4),
);

const LUIS = {
  id: 'd1',
  hermanoId: null,
  naturaleza: 'FISICA',
  nombre: 'Luis',
  apellido1: 'Gómez',
  apellido2: null,
  nombreCompleto: 'Luis Gómez',
  nif: '*****321X',
  domicilio: null,
  codigoPostal: null,
  localidad: null,
  correo: null,
  nota: null,
  archivado: false,
  donativos: 0,
  version: 0,
};

async function simularApi(page: Page) {
  const donativos: unknown[] = [];
  const donantes: unknown[] = [LUIS];
  let configuracion: Record<string, unknown> = {
    regimen: null,
    destino: 'sus fines propios',
    localidadFirma: null,
    firmanteNombre: null,
    firmanteCargo: null,
    cifEntidad: true,
    completa: false,
    version: 0,
  };
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: ['DONATIVOS:EDITAR'],
        modulos: ['DONATIVOS'],
      },
    }),
  );
  await page.route('**/api/donativos/donativos?*', (ruta) =>
    ruta.fulfill({
      json: {
        elementos: donativos,
        pagina: 0,
        tamano: 50,
        total: donativos.length,
        importeVigente: donativos.length ? 50 : 0,
      },
    }),
  );
  await page.route('**/api/donativos/donativos', async (ruta) => {
    const cuerpo = ruta.request().postDataJSON();
    expect(cuerpo).toMatchObject({ donanteId: 'd1', importe: '50.00', medio: 'EFECTIVO' });
    const nuevo = {
      id: 'x1',
      donanteId: 'd1',
      donante: 'Luis Gómez',
      fecha: cuerpo.fecha,
      tipo: 'DINERARIO',
      importe: 50,
      medio: 'EFECTIVO',
      enLibro: true,
      descripcion: null,
      documento: null,
      concepto: null,
      estado: 'VIGENTE',
      motivo: null,
      anulado: null,
    };
    donativos.push(nuevo);
    await ruta.fulfill({ status: 201, json: nuevo });
  });
  await page.route('**/api/donativos/donantes?*', (ruta) =>
    ruta.fulfill({
      json: { elementos: donantes, pagina: 0, tamano: 50, total: donantes.length },
    }),
  );
  await page.route('**/api/donativos/hermanos?*', (ruta) =>
    ruta.fulfill({
      json: [{ id: 'h1', numero: 7, nombre: 'Ana', apellido1: 'Pérez', apellido2: 'Ruiz' }],
    }),
  );
  await page.route('**/api/donativos/donantes/desde-hermano/h1', async (ruta) => {
    const ana = {
      ...LUIS,
      id: 'd2',
      hermanoId: 'h1',
      nombre: 'Ana',
      apellido1: 'Pérez',
      apellido2: 'Ruiz',
      nombreCompleto: 'Ana Pérez Ruiz',
      nif: '*****678Z',
    };
    donantes.unshift(ana);
    await ruta.fulfill({ status: 201, json: ana });
  });
  await page.route('**/api/donativos/configuracion', async (ruta) => {
    if (ruta.request().method() === 'PUT') {
      configuracion = { ...configuracion, ...ruta.request().postDataJSON(), completa: true };
    }
    await ruta.fulfill({ json: configuracion });
  });
  await page.route('**/api/donativos/certificados?*', (ruta) =>
    ruta.fulfill({
      json: {
        anio: ANIO,
        configurada: !!configuracion['regimen'],
        donantes: [
          { donanteId: 'd1', nombre: 'Luis Gómez', nif: '*****321X', donativos: 1, total: 50 },
        ],
        total: 50,
      },
    }),
  );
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
  test.describe(`Donativos (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('registra un donativo, da de alta un hermano y configura el certificado', async ({
      page,
    }) => {
      await simularApi(page);
      await page.goto('/gestion/donativos');

      await expect(page.getByRole('heading', { level: 1, name: 'Donativos' })).toBeVisible();
      await expect(page.getByText('No hay donativos en este año.')).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Registrar donativo' }).click();
      await page.getByLabel('Busca el donante por nombre o NIF').fill('Luis');
      await page.getByRole('button', { name: 'Buscar', exact: true }).click();
      await page.getByRole('button', { name: 'Elegir a Luis Gómez' }).click();
      await page.getByRole('textbox', { name: 'Importe' }).fill('50');
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Registrar', exact: true }).click();
      await expect(
        page.getByText('Donativo registrado y apuntado en el libro de Tesorería.'),
      ).toBeVisible();
      await expect(page.getByText(`1 donativos en ${ANIO}`)).toBeVisible();

      await page.getByRole('link', { name: 'Donantes' }).click();
      await page.getByRole('button', { name: 'Dar de alta a un hermano' }).click();
      await page.getByLabel('Número o nombre del hermano').fill('Ana');
      await page.getByRole('button', { name: 'Buscar', exact: true }).click();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Dar de alta como donante a Ana Pérez Ruiz' }).click();
      await expect(page.getByText('Hermano dado de alta como donante.')).toBeVisible();
      await expect(page.getByText('Ana Pérez Ruiz')).toBeVisible();
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: 'Certificados' }).click();
      await expect(
        page.getByText('Todavía no se han configurado los datos del certificado.'),
      ).toBeVisible();
      await page.getByRole('button', { name: 'Configurar el certificado' }).click();
      await page.getByRole('radio', { name: /Iglesia Católica/ }).check();
      await page.getByRole('textbox', { name: 'Nombre de quien firma' }).fill('Juan Pérez');
      await page.getByRole('textbox', { name: 'Cargo de quien firma' }).fill('Secretario');
      await page.getByRole('textbox', { name: 'Localidad de firma' }).fill('Puente Genil');
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Guardar' }).click();
      await expect(page.getByText('Datos del certificado guardados.')).toBeVisible();
      await expect(page.getByRole('button', { name: 'Descargar todos (ZIP)' })).toBeVisible();
      await expect(
        page.getByRole('button', { name: 'Descargar PDF del certificado de Luis Gómez' }),
      ).toBeVisible();
      await sinErroresAccesibilidad(page);
    });
  });
}
