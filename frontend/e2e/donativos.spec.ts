import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Donativos (S41 y S42), con la API simulada: Tesorería registra un donativo en efectivo eligiendo
 * el donante, da de alta un hermano como donante, configura el certificado y genera el modelo 182.
 * Sin errores de accesibilidad.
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
    contactoNombre: null,
    contactoTelefono: null,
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
        permisos: ['DONATIVOS:EDITAR', 'CENSO:VER'],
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

async function simularModelo182(page: Page) {
  let generados = 0;
  const revision = () => ({
    anio: ANIO - 1,
    regimen: 'IGLESIA_CATOLICA',
    nifDeclarante: 'G14000001',
    denominacion: ENTIDAD.nombre,
    declarados: [
      {
        donanteId: 'd1',
        nombre: 'Luis Gómez',
        nif: '*****321X',
        naturaleza: 'FISICA',
        provincia: '14',
        dinerario: 300,
        especie: 0,
        porcentaje: 45,
        recurrente: true,
      },
    ],
    totalDinerario: 300,
    totalEspecie: 0,
    registros: 1,
    errores: [],
    avisos: generados ? [{ codigo: 'ya_generado', donanteId: null, nombre: null }] : [],
    generable: true,
    justificantePropuesto: `182${ANIO - 1}00000${generados + 1}`,
    historial: generados
      ? [
          {
            generado: new Date().toISOString(),
            justificante: `182${ANIO - 1}000001`,
            tipo: 'ORDINARIA',
            justificanteAnterior: null,
            registros: 1,
            importe: 300,
          },
        ]
      : [],
  });
  await page.route('**/api/donativos/modelo-182?*', (ruta) => ruta.fulfill({ json: revision() }));
  await page.route('**/api/donativos/modelo-182/*/fichero', async (ruta) => {
    expect(ruta.request().postDataJSON()).toMatchObject({ tipo: 'ORDINARIA' });
    generados++;
    await ruta.fulfill({
      body: '1182',
      headers: {
        'Content-Type': 'text/plain;charset=ISO-8859-1',
        'Content-Disposition': 'attachment; filename="modelo182.txt"',
      },
    });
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
      await expect(page.getByText(`1 donativo en ${ANIO}`)).toBeVisible();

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

    test('revisa y genera el modelo 182 del año anterior', async ({ page }) => {
      await simularApi(page);
      await simularModelo182(page);
      await page.goto('/gestion/donativos/modelo-182');

      await expect(page.getByRole('heading', { level: 1, name: 'Donativos' })).toBeVisible();
      await expect(page.getByText('No hay errores ni avisos.')).toBeVisible();
      await expect(page.getByText('Luis Gómez')).toBeVisible();
      await sinErroresAccesibilidad(page);
      const descarga = page.waitForEvent('download');
      await page.getByRole('button', { name: 'Generar fichero' }).click();
      await descarga;
      await expect(page.getByText('Fichero generado.', { exact: false })).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Ficheros generados' })).toBeVisible();
      await expect(page.getByRole('radio', { name: /Sustitutiva/ })).toBeChecked();
      // Los textos de ayuda del formulario reaparecen con una transición: se espera a que termine.
      await page.waitForFunction(() => document.getAnimations().length === 0);
      await sinErroresAccesibilidad(page);
    });
  });
}
