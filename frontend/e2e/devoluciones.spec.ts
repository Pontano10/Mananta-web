import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Devoluciones (S31), con la API simulada: Tesorería sube el fichero de devoluciones del banco, revisa qué se va a
 * marcar, lo aplica con gastos y vuelve a remesar los recibos desde la remesa. Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};

interface Estado {
  aplicada: boolean;
  vueltos: boolean;
  cuerpo: Record<string, string> | null;
  volver: Record<string, unknown> | null;
}

function remesa(s: Estado) {
  return {
    id: 'rem1',
    referencia: 'REM-2030-0001',
    formaEnvio: 'FICHERO_SEPA',
    fechaCobro: '2030-03-08',
    hasta: '2030-03-31',
    estado: 'CARGADA',
    adeudos: 2,
    recibos: 2,
    total: 42.5,
    creado: '2030-03-01T10:00:00Z',
    cargada: '2030-03-09T10:00:00Z',
    anulada: null,
    motivoAnulacion: null,
    cargable: false,
    devueltos: s.aplicada ? 1 : 0,
    importeDevuelto: s.aplicada ? 30 : 0,
    lista: [
      {
        id: 'ad1',
        pagadorId: 'p1',
        pagadorNumero: 1,
        titular: 'Ana Pérez',
        ibanFinal: '6789',
        mandatoReferencia: 'REF-P1',
        mandatoFechaFirma: '2024-01-10',
        secuencia: 'FRST',
        concepto: 'Cuotas',
        importe: 30,
        recibos: [
          {
            id: 'r1',
            numero: '2030/000001',
            hermanoNombre: 'Ana Pérez',
            concepto: 'Cuota',
            importe: 30,
          },
        ],
        devolucion: s.aplicada
          ? {
              fecha: '2030-03-12',
              motivo: 'AM04',
              origen: 'IMPORTACION',
              revisarCuenta: false,
              reciboGastosId: 'g1',
            }
          : null,
      },
      {
        id: 'ad2',
        pagadorId: 'p2',
        pagadorNumero: 2,
        titular: 'Luis Gómez',
        ibanFinal: '5416',
        mandatoReferencia: 'REF-P2',
        mandatoFechaFirma: '2024-01-10',
        secuencia: 'RCUR',
        concepto: 'Cuotas',
        importe: 12.5,
        recibos: [
          {
            id: 'r2',
            numero: '2030/000002',
            hermanoNombre: 'Luis Gómez',
            concepto: 'Cuota',
            importe: 12.5,
          },
        ],
        devolucion: null,
      },
    ],
  };
}

async function simularApi(page: Page, s: Estado) {
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Tesorera', correo: 'x@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: ['TESORERIA:EDITAR'],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/tesoreria/devoluciones/analisis', (ruta) =>
    ruta.fulfill({
      json: {
        formato: 'pain.002.001.03',
        huella: 'b'.repeat(64),
        importadoEl: null,
        devoluciones: [
          {
            remesaId: 'rem1',
            remesaReferencia: 'REM-2030-0001',
            adeudoId: 'ad1',
            endToEndId: 'REM-2030-0001-00001',
            pagadorId: 'p1',
            pagadorNumero: 1,
            titular: 'Ana Pérez',
            recibos: 1,
            importe: 30,
            motivo: 'AM04',
            revisarCuenta: false,
            fecha: '2030-03-12',
          },
        ],
        incidencias: [
          { tipo: 'NO_ENCONTRADO', referencia: 'OTRA-0001', motivo: 'MS02', importe: 5 },
        ],
        otras: 1,
        total: 30,
        gastosPorDefecto: 2,
      },
    }),
  );
  await page.route(/\/api\/tesoreria\/devoluciones(\?.*)?$/, (ruta) => {
    if (ruta.request().method() === 'POST') {
      s.aplicada = true;
      const datos = ruta.request().postData() ?? '';
      s.cuerpo = {
        huella: /name="huella"\r\n\r\n([^\r]*)/.exec(datos)?.[1] ?? '',
        gastos: /name="gastos"\r\n\r\n([^\r]*)/.exec(datos)?.[1] ?? '',
      };
      return ruta.fulfill({
        status: 201,
        json: {
          importacionId: 'i1',
          devoluciones: 1,
          recibos: 1,
          importe: 30,
          recibosGastos: 1,
          gastos: 2,
        },
      });
    }
    return ruta.fulfill({
      json: s.aplicada
        ? {
            elementos: [
              {
                id: 'i1',
                creado: '2030-03-12T09:00:00Z',
                formato: 'pain.002.001.03',
                nombreFichero: 'devoluciones.xml',
                devoluciones: 1,
                incidencias: 1,
                importe: 30,
                gastos: 2,
              },
            ],
            pagina: 0,
            tamano: 25,
            total: 1,
          }
        : { elementos: [], pagina: 0, tamano: 25, total: 0 },
    });
  });
  await page.route('**/api/tesoreria/recibos/volver-a-remesar', (ruta) => {
    s.vueltos = true;
    s.volver = ruta.request().postDataJSON();
    return ruta.fulfill({ json: { recibos: 1, importe: 30 } });
  });
  await page.route('**/api/tesoreria/remesas/rem1', (ruta) => ruta.fulfill({ json: remesa(s) }));
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations).toEqual([]);
}

test.describe('Devoluciones', () => {
  test('importa el fichero del banco, aplica con gastos y vuelve a remesar desde la remesa', async ({
    page,
  }) => {
    const estado: Estado = { aplicada: false, vueltos: false, cuerpo: null, volver: null };
    await simularApi(page, estado);

    await page.goto('/gestion/tesoreria/devoluciones');
    await expect(page.getByRole('heading', { name: 'Devoluciones', level: 1 })).toBeVisible();
    await expect(
      page.getByText('Todavía no se ha importado ningún fichero de devoluciones.'),
    ).toBeVisible();
    await sinErroresAccesibilidad(page);

    await page.getByLabel('Elegir el fichero del banco').setInputFiles({
      name: 'devoluciones.xml',
      mimeType: 'application/xml',
      buffer: Buffer.from('<Document/>'),
    });
    await expect(
      page.getByText('Se marcarán 1 cargos como devueltos por 30,00 €.', { exact: false }),
    ).toBeVisible();
    await expect(page.getByText('Saldo insuficiente')).toBeVisible();
    await expect(
      page.getByText('No corresponde a ningún cargo de las remesas de esta entidad.'),
    ).toBeVisible();
    await expect(page.getByRole('checkbox', { name: /Cobrar al pagador/ })).toBeChecked();
    await sinErroresAccesibilidad(page);

    await page.getByRole('button', { name: 'Aplicar las devoluciones' }).click();
    await expect(page.getByText(/Se han marcado 1 cargos como devueltos/)).toBeVisible();
    await expect(page.getByText('devoluciones.xml')).toBeVisible();
    expect(estado.cuerpo).toEqual({ huella: 'b'.repeat(64), gastos: '2' });
    await sinErroresAccesibilidad(page);

    await page.goto('/gestion/tesoreria/remesas/rem1');
    await expect(page.getByText('Devuelto el 12/03/2030')).toBeVisible();
    await expect(page.getByRole('link', { name: 'Recibo de gastos' })).toBeVisible();
    await expect(
      page.getByRole('button', { name: 'Marcar como devuelto el cargo de Luis Gómez' }),
    ).toBeVisible();
    await sinErroresAccesibilidad(page);

    page.once('dialog', (d) => d.accept());
    await page.getByRole('button', { name: 'Volver a remesar' }).click();
    await expect(page.getByText('Los recibos vuelven a estar pendientes')).toBeVisible();
    expect(estado.volver).toEqual({ recibos: ['r1'], confirmado: false });
  });
});
