import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Facturación con VeriFactu (S43), con la API simulada y el módulo encendido: Tesorería emite una factura tras
 * revisarla, la rectifica y consulta la declaración responsable. Sin errores de accesibilidad.
 */

const ENTIDAD = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };
const HOY = new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid' }).format(new Date());

function factura(cambios: Record<string, unknown>) {
  return {
    id: 'f1',
    numero: 'F-2026-0001',
    tipo: 'F1',
    fecha: HOY,
    fechaOperacion: null,
    destinatario: { nombre: 'Ana Pérez', nif: '12345678Z', domicilio: 'Calle Mayor 2' },
    lineas: [{ descripcion: 'Alquiler del salón', base: 100, tratamiento: 'IVA_21' }],
    desglose: [{ tratamiento: 'IVA_21', base: 100, cuota: 21 }],
    base: 100,
    cuota: 21,
    total: 121,
    rectifica: null,
    motivoRectificacion: null,
    rectificativas: [],
    estado: 'VIGENTE',
    motivoAnulacion: null,
    anulada: null,
    envio: 'ACEPTADO',
    registros: [
      {
        anulacion: false,
        momento: `${HOY}T10:00:00Z`,
        estado: 'ACEPTADO',
        codigoError: null,
        error: null,
        csv: 'A-1',
      },
    ],
    sePuedeRectificar: true,
    sePuedeAnular: true,
    sePuedeReenviar: false,
    ...cambios,
  };
}

async function simularApi(page: Page, modulos: string[]) {
  let rectificada = false;
  let emitida = false;
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: ['FACTURACION:EDITAR'],
        modulos,
      },
    }),
  );
  await page.route('**/api/facturacion/estado', (ruta) =>
    ruta.fulfill({
      json: {
        pruebas: true,
        datosCompletos: true,
        pendientes: 0,
        rechazados: 0,
        ultimoEnvio: null,
        incidencia: null,
      },
    }),
  );
  await page.route(/\/api\/facturacion\/facturas(\?.*)?$/, async (ruta) => {
    if (ruta.request().method() === 'POST') {
      const cuerpo = ruta.request().postDataJSON();
      expect(cuerpo.clave).toBeTruthy();
      expect(cuerpo.lineas).toEqual([
        { descripcion: 'Alquiler del salón', base: '100.00', tratamiento: 'IVA_21' },
      ]);
      emitida = true;
      await ruta.fulfill({ status: 201, json: factura({}) });
      return;
    }
    const f = factura({});
    await ruta.fulfill({
      json: {
        elementos: emitida ? [{ ...f, destinatario: f.destinatario.nombre }] : [],
        pagina: 0,
        tamano: 50,
        total: emitida ? 1 : 0,
        importeVigente: emitida ? 121 : 0,
      },
    });
  });
  await page.route('**/api/facturacion/facturas/f1', (ruta) =>
    ruta.fulfill({
      json: factura({ rectificativas: rectificada ? [{ id: 'r1', numero: 'R-2026-0001' }] : [] }),
    }),
  );
  await page.route('**/api/facturacion/facturas/f1/rectificar', async (ruta) => {
    expect(ruta.request().postDataJSON().lineas[0].base).toBe('-20.00');
    rectificada = true;
    await ruta.fulfill({ status: 201, json: factura({ id: 'r1' }) });
  });
  await page.route('**/api/facturacion/declaracion-responsable', (ruta) =>
    ruta.fulfill({
      json: {
        sistema: 'Mananta',
        idSistema: 'MW',
        version: '1.0',
        productor: 'Productor de Prueba SL',
        nif: 'B12345674',
        direccion: 'Calle Prueba 1',
        fecha: '2026-01-01',
        lugar: 'Puente Genil',
      },
    }),
  );
}

async function comprobarAccesibilidad(page: Page, pantalla: string) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations, pantalla).toEqual([]);
}

for (const [nombre, tamano] of [
  ['móvil', { width: 390, height: 844 }],
  ['escritorio', { width: 1280, height: 800 }],
] as const) {
  test.describe(`Facturación (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('emite una factura tras revisarla, la rectifica y ve la declaración responsable', async ({
      page,
    }) => {
      await simularApi(page, ['FACTURACION']);
      await page.goto('/gestion/facturacion');
      await expect(page.getByText('Modo de pruebas')).toBeVisible();
      await page.getByRole('button', { name: 'Nueva factura' }).click();
      await page.getByLabel('Nombre o razón social').fill('Ana Pérez');
      await page.getByLabel('NIF').fill('12345678Z');
      await page.getByLabel('Domicilio completo').fill('Calle Mayor 2');
      await page.getByLabel('Concepto 1', { exact: true }).fill('Alquiler del salón');
      await page.getByLabel('Importe sin IVA').fill('100');
      await comprobarAccesibilidad(page, 'formulario');
      await page.getByRole('button', { name: 'Revisar' }).click();
      await expect(page.getByText('no se puede cambiar ni borrar')).toBeVisible();
      await expect(page.getByText('121,00')).toBeVisible();
      await comprobarAccesibilidad(page, 'revisión');
      await page.getByRole('button', { name: 'Emitir factura' }).click();

      await expect(page.getByRole('heading', { name: 'Factura F-2026-0001' })).toBeVisible();
      await expect(page.getByText('Aceptada por Hacienda')).toBeVisible();
      await comprobarAccesibilidad(page, 'detalle');
      await page.getByRole('button', { name: 'Rectificar' }).click();
      await page.getByLabel('Motivo').fill('Descuento acordado');
      await page.getByLabel('Concepto 1', { exact: true }).fill('Descuento');
      await page.getByLabel('Importe sin IVA').fill('20');
      await comprobarAccesibilidad(page, 'rectificativa');
      await page.getByRole('button', { name: 'Emitir rectificativa' }).click();
      await expect(page.getByText('Rectificativa emitida.')).toBeVisible();
      await expect(page.getByRole('link', { name: 'R-2026-0001' })).toBeVisible();

      await page.getByRole('link', { name: 'Volver a las facturas' }).click();
      await expect(page.getByRole('link', { name: 'F-2026-0001' })).toBeVisible();
      await comprobarAccesibilidad(page, 'lista');
      await page.getByRole('link', { name: 'Declaración responsable' }).click();
      await expect(page.getByText('artículo 29.2.j)')).toBeVisible();
      await comprobarAccesibilidad(page, 'declaración');
    });
  });
}

test('con la facturación apagada no hay menú ni pantallas', async ({ page }) => {
  await simularApi(page, []);
  await page.goto('/gestion/facturacion');
  await expect(page.getByRole('heading', { name: 'Facturas emitidas' })).toHaveCount(0);
  await expect(page.getByRole('link', { name: 'Facturación' })).toHaveCount(0);
});
