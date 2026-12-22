import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Cuota de ingreso (S50), con la API simulada: se activa en Cuotas, se cobra al dar de alta a un hermano y desde
 * Tesorería a un alta que quedó sin ella. Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};

const FICHA = {
  id: 'h-nueva',
  numero: 8,
  nombre: 'Luis',
  apellido1: 'García',
  apellido2: null,
  dni: null,
  fechaNacimiento: null,
  sexo: null,
  fechaAlta: '2030-01-10',
  estado: 'ACTIVO',
  email: null,
  telefono: null,
  direccion: null,
  codigoPostal: null,
  localidad: null,
  provincia: null,
  ibanFinal: null,
  observaciones: null,
  actualizado: '2030-01-10T10:00:00Z',
  acceso: {
    estado: 'SIN_ACCESO',
    membresiaId: null,
    invitacionId: null,
    email: null,
    perfiles: [],
    caduca: null,
  },
  fechaBaja: null,
  motivoBaja: null,
  antiguedad: { desde: '2030-01-10', anios: 0, meses: 0 },
  periodos: [],
  categoria: { id: 'c1', nombre: 'Adulto', activa: true, porDefecto: true, hermanos: 1 },
  pagador: null,
  dependientes: [],
  mandato: null,
  avisosCobro: [],
};

interface Llamada {
  ruta: string;
  cuerpo: Record<string, unknown>;
}

async function simularApi(page: Page): Promise<Llamada[]> {
  const llamadas: Llamada[] = [];
  let ingreso: Record<string, unknown> = {
    activa: false,
    concepto: 'Cuota de ingreso',
    importe: null,
    frecuencia: 'MENSUAL',
    plazos: 1,
    duracionMaxima: 12,
  };
  const cobradas: object[] = [];
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Tesorera', correo: 'x@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: ['TESORERIA:EDITAR', 'CENSO:EDITAR'],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/tesoreria/cuotas**', async (ruta) => {
    const peticion = ruta.request();
    if (peticion.method() === 'PUT') {
      ingreso = peticion.postDataJSON();
      llamadas.push({ ruta: new URL(peticion.url()).pathname, cuerpo: ingreso });
    }
    await ruta.fulfill({
      json: {
        ejercicio: 2030,
        etiqueta: '2030',
        ejercicioActual: 2030,
        inicio: '2020-01-01',
        fin: '2020-12-31',
        fraccionamiento: 'ANUAL',
        prorrateoAltas: false,
        conRecibos: false,
        importes: [{ categoriaId: 'c1', nombre: 'Adulto', activa: true, importeAnual: 120 }],
        ingreso,
      },
    });
  });
  await page.route('**/api/censo/categorias', (ruta) => ruta.fulfill({ json: [FICHA.categoria] }));
  await page.route('**/api/censo/hermanos/siguiente-numero', (ruta) =>
    ruta.fulfill({ json: { numero: 8 } }),
  );
  await page.route('**/api/censo/hermanos', (ruta) => ruta.fulfill({ status: 201, json: FICHA }));
  await page.route('**/api/censo/hermanos/h-nueva', (ruta) => ruta.fulfill({ json: FICHA }));
  await page.route('**/api/censo/hermanos/h-nueva/mandatos', (ruta) => ruta.fulfill({ json: [] }));
  await page.route('**/api/tesoreria/hermanos/h-nueva/cuota', (ruta) =>
    ruta.fulfill({
      json: {
        hermanoId: 'h-nueva',
        categoria: 'Adulto',
        ejercicio: 2030,
        etiquetaEjercicio: '2030',
        importeAnual: 120,
        fraccionamientoEntidad: 'ANUAL',
        fraccionamientoPropio: null,
        fraccionamientoAplicado: 'ANUAL',
        bloqueado: false,
        deBaja: false,
        recibos: [],
      },
    }),
  );
  await page.route('**/api/tesoreria/cuota-ingreso/altas-sin-cuota', (ruta) =>
    ruta.fulfill({
      json: cobradas.length
        ? []
        : [{ id: 'h-nueva', numero: 8, nombre: 'Luis García', fechaAlta: '2030-01-10' }],
    }),
  );
  await page.route('**/api/tesoreria/cuota-ingreso/hermanos/**', async (ruta) => {
    const peticion = ruta.request();
    if (peticion.method() === 'POST') {
      const cuerpo = peticion.postDataJSON();
      llamadas.push({ ruta: new URL(peticion.url()).pathname, cuerpo });
      cobradas.push({
        id: 'x1',
        concepto: cuerpo.concepto,
        importe: cuerpo.importe,
        fechaCargo: cuerpo.primerCobro,
        plazos: cuerpo.plazos,
        frecuencia: cuerpo.frecuencia,
        alcance: 'HERMANOS',
        estado: 'EMITIDA',
        hermanos: 1,
        recibos: cuerpo.plazos,
        total: cuerpo.importe,
        ingreso: true,
        hermano: 'Luis García',
      });
      await ruta.fulfill({
        status: 201,
        json: { hermanos: 1, recibos: cuerpo.plazos, total: cuerpo.importe, yaExistian: 0 },
      });
      return;
    }
    await ruta.fulfill({
      json: {
        fechaPropuesta: '2030-01-10',
        conMandato: false,
        deBaja: false,
        cobradas,
        configuracion: ingreso,
      },
    });
  });
  await page.route('**/api/tesoreria/extraordinarias?**', (ruta) =>
    ruta.fulfill({
      json: { elementos: cobradas, pagina: 0, tamano: 25, total: cobradas.length },
    }),
  );
  return llamadas;
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
}

async function activar(page: Page) {
  await page.goto('/gestion/tesoreria/cuotas');
  await page.getByLabel('Cuánto puede durar un pago a plazos').selectOption('36');
  await page.getByRole('checkbox', { name: 'Cobrar una cuota de ingreso' }).check();
  await page.getByLabel('Concepto (aparece en el recibo)').fill('Derecho de propiedad');
  await page.getByLabel('Importe total en euros').fill('300');
  await page.getByLabel('Cuántos plazos').selectOption('24');
  await page.getByRole('button', { name: 'Guardar cuota de ingreso' }).click();
  await expect(page.getByText('Cuota de ingreso guardada.')).toBeVisible();
}

for (const [nombre, tamano] of [
  ['móvil', { width: 360, height: 740 }],
  ['escritorio', { width: 1440, height: 900 }],
] as const) {
  test.describe(`Cuota de ingreso (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('se activa en Cuotas y se cobra al dar de alta', async ({ page }) => {
      const llamadas = await simularApi(page);
      await activar(page);
      await sinErroresAccesibilidad(page);
      expect(llamadas[0].cuerpo).toMatchObject({ importe: 300, plazos: 24, duracionMaxima: 36 });

      await page.goto('/gestion/censo/nuevo');
      await page.getByRole('textbox', { name: 'Nombre', exact: true }).fill('Luis');
      await page.getByRole('textbox', { name: 'Primer apellido' }).fill('García');
      await expect(
        page.getByRole('checkbox', { name: 'Cobrarle la cuota de ingreso' }),
      ).toBeChecked();
      await page.getByLabel('Cada cuánto se paga').selectOption('ANUAL');
      await page.getByLabel('Fecha del primer cobro').fill('2030-02-01');
      await expect(
        page.getByText('Se crearán 3 recibos de 100,00 €, del 01/02/2030 al 01/02/2032.'),
      ).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Dar de alta' }).click();

      await expect(
        page.getByText('Hermano dado de alta y cuota de ingreso emitida.'),
      ).toBeVisible();
      await expect(page.getByRole('link', { name: 'Derecho de propiedad' })).toBeVisible();
      await sinErroresAccesibilidad(page);
      expect(llamadas[1]).toEqual({
        ruta: '/api/tesoreria/cuota-ingreso/hermanos/h-nueva',
        cuerpo: {
          concepto: 'Derecho de propiedad',
          importe: 300,
          frecuencia: 'ANUAL',
          plazos: 3,
          primerCobro: '2030-02-01',
          formaPago: 'VENTANILLA',
          previas: 0,
        },
      });
    });

    test('Tesorería cobra a un alta que quedó sin ella', async ({ page }) => {
      const llamadas = await simularApi(page);
      await activar(page);
      await page.goto('/gestion/tesoreria/extraordinarias');
      await page.getByRole('link', { name: 'Cuotas de ingreso' }).click();
      await expect(page.getByText('8 Luis García')).toBeVisible();
      await page.getByRole('button', { name: 'Preparar el cobro de Luis García' }).click();
      await page.getByRole('button', { name: 'Cobrar la cuota de ingreso' }).click();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Crear los recibos' }).click();
      await expect(page.getByRole('heading', { name: 'Altas recientes' })).toHaveCount(0);
      await expect(page.getByText('· Luis García')).toBeVisible();
      await sinErroresAccesibilidad(page);
      expect(llamadas.at(-1)?.cuerpo).toMatchObject({ plazos: 24, primerCobro: '2030-01-10' });
    });
  });
}
