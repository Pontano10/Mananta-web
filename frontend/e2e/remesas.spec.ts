import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Remesas SEPA (S30), con la API simulada: Tesorería revisa los cargos, quita un pagador, genera la remesa (se
 * descarga el fichero) y la marca como cargada. Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};

function adeudo(id: string, nombre: string, importe: number, secuencia: string) {
  return {
    pagadorId: id,
    pagadorNumero: id === 'p1' ? 1 : 2,
    titular: nombre,
    ibanFinal: id === 'p1' ? '6789' : '5416',
    mandatoReferencia: `REF-${id.toUpperCase()}`,
    mandatoFechaFirma: '2024-01-10',
    secuencia,
    concepto: 'Cuotas Corporacion de prueba',
    importe,
    recibos: [
      {
        id: `r-${id}`,
        numero: id === 'p1' ? '2030/000001' : '2030/000002',
        hermanoNombre: nombre,
        concepto: 'Cuota 2030',
        importe,
      },
    ],
  };
}

interface Estado {
  generada: boolean;
  cargada: boolean;
  cuerpo: Record<string, unknown> | null;
}

function detalle(s: Estado) {
  return {
    id: 'rem1',
    referencia: 'REM-2030-0001',
    formaEnvio: 'FICHERO_SEPA',
    fechaCobro: '2030-03-08',
    hasta: '2030-03-31',
    estado: s.cargada ? 'CARGADA' : 'GENERADA',
    adeudos: 1,
    recibos: 1,
    total: 30,
    creado: '2030-03-01T10:00:00Z',
    cargada: s.cargada ? '2030-03-09T10:00:00Z' : null,
    anulada: null,
    motivoAnulacion: null,
    cargable: !s.cargada,
    lista: [adeudo('p1', 'Ana Pérez', 30, 'FRST')],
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
  await page.route('**/api/tesoreria/remesas/configuracion', (ruta) =>
    ruta.fulfill({
      json: {
        formaEnvio: 'FICHERO_SEPA',
        fechaCobroMinima: '2030-03-05',
        fechaCobroSugerida: '2030-03-08',
        acreedorCompleto: true,
      },
    }),
  );
  await page.route('**/api/tesoreria/remesas/vista-previa', (ruta) =>
    ruta.fulfill({
      json: {
        fechaCobro: '2030-03-08',
        hasta: '2030-03-31',
        adeudos: [adeudo('p1', 'Ana Pérez', 30, 'FRST'), adeudo('p2', 'Luis Gómez', 12.5, 'RCUR')],
        excluidos: [
          {
            pagadorId: 'p3',
            pagadorNumero: 3,
            titular: 'Marta Ruiz',
            motivo: 'SIN_MANDATO',
            recibos: 1,
            importe: 10,
          },
        ],
        recibos: 2,
        total: 42.5,
      },
    }),
  );
  await page.route('**/api/tesoreria/remesas/rem1/xml', (ruta) =>
    ruta.fulfill({
      body: '<?xml version="1.0"?><Document/>',
      headers: {
        'Content-Type': 'application/xml',
        'Content-Disposition': 'attachment; filename="remesa-REM-2030-0001.xml"',
      },
    }),
  );
  await page.route('**/api/tesoreria/remesas/rem1/carga', (ruta) => {
    s.cargada = true;
    return ruta.fulfill({ json: detalle(s) });
  });
  await page.route('**/api/tesoreria/remesas/rem1', (ruta) => ruta.fulfill({ json: detalle(s) }));
  await page.route(/\/api\/tesoreria\/remesas(\?.*)?$/, (ruta) => {
    if (ruta.request().method() === 'POST') {
      s.generada = true;
      s.cuerpo = ruta.request().postDataJSON();
      return ruta.fulfill({ status: 201, json: detalle(s) });
    }
    return ruta.fulfill({
      json: {
        elementos: s.generada ? [detalle(s)] : [],
        pagina: 0,
        tamano: 25,
        total: s.generada ? 1 : 0,
      },
    });
  });
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations).toEqual([]);
}

test.describe('Remesas SEPA', () => {
  test('revisa los cargos, quita un pagador, genera la remesa y la marca como cargada', async ({
    page,
  }) => {
    const estado: Estado = { generada: false, cargada: false, cuerpo: null };
    await simularApi(page, estado);

    await page.goto('/gestion/tesoreria/remesas');
    await expect(page.getByRole('heading', { name: 'Remesas', level: 1 })).toBeVisible();
    await expect(page.getByText('Todavía no hay remesas.')).toBeVisible();
    await sinErroresAccesibilidad(page);

    await page.getByRole('link', { name: 'Nueva remesa' }).click();
    await expect(page.getByRole('heading', { name: 'Nueva remesa', level: 1 })).toBeVisible();
    await expect(page.getByRole('textbox', { name: 'Fecha de cobro' })).toHaveValue('2030-03-08');
    await page.getByRole('button', { name: 'Ver los cargos' }).click();
    await expect(page.getByText('Se cobrarán 2 cargos con 2 recibos por 42,50 €.')).toBeVisible();
    await expect(page.getByText('No tiene mandato SEPA vigente')).toBeVisible();
    await sinErroresAccesibilidad(page);

    await page.getByLabel('Incluir el cargo de Luis Gómez').uncheck();
    await expect(page.getByText('Se cobrarán 1 cargos con 1 recibos por 30,00 €.')).toBeVisible();
    const descarga = page.waitForEvent('download');
    await page.getByRole('button', { name: 'Generar la remesa' }).click();
    expect((await descarga).suggestedFilename()).toBe('remesa-REM-2030-0001.xml');
    expect(estado.cuerpo).toMatchObject({ pagadoresExcluidos: ['p2'], totalEsperado: 30 });

    await expect(
      page.getByRole('heading', { name: 'Remesa REM-2030-0001', level: 1 }),
    ).toBeVisible();
    await expect(page.getByText('Generada, pendiente de cargo')).toBeVisible();
    await sinErroresAccesibilidad(page);

    page.once('dialog', (d) => d.accept());
    await page.getByRole('button', { name: 'Marcar como cargada' }).click();
    await expect(page.getByText('La remesa está cargada y sus recibos, cobrados.')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Anular la remesa' })).toHaveCount(0);
  });
});
