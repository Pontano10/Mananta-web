import AxeBuilder from '@axe-core/playwright';
import { Page, Route, expect, test } from '@playwright/test';

/**
 * Facturas de proveedores (S34), con la API simulada: Tesorería registra una factura con su PDF, la paga y el gasto
 * queda apuntado. Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};

const PROVEEDOR = {
  id: 'p1',
  nombre: 'Cerería de prueba',
  nif: null,
  correo: null,
  telefono: null,
  ibanEnmascarado: null,
  categoriaId: 'flo',
  categoria: 'Flores y cera',
  nota: null,
  archivado: false,
  pendientes: 0,
  importePendiente: 0,
  version: 0,
};

const CATEGORIAS = [
  {
    id: 'flo',
    tipo: 'GASTO',
    nombre: 'Flores y cera',
    codigoPgc: '602',
    sistema: false,
    archivada: false,
    version: 0,
  },
];

const CUENTAS = [
  { id: 'caja', tipo: 'CAJA', nombre: 'Caja', uso: 'EFECTIVO', archivada: false, version: 0 },
  { id: 'banco', tipo: 'BANCO', nombre: 'Banco', uso: 'BANCO', archivada: false, version: 0 },
];

interface Estado {
  factura: Record<string, unknown> | null;
  pagos: Record<string, unknown>[];
  datos: Record<string, unknown> | null;
  conFichero: boolean;
}

function detalle(s: Estado) {
  return {
    factura: s.factura,
    nota: null,
    ficheroNombre: s.conFichero ? 'factura.pdf' : null,
    ficheroTipo: s.conFichero ? 'application/pdf' : null,
    ficheroTamano: s.conFichero ? 8 : null,
    motivoAnulacion: null,
    anulada: null,
    pagos: s.pagos,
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
  await page.route('**/api/tesoreria/proveedores**', (ruta) =>
    ruta.fulfill({ json: { elementos: [PROVEEDOR], pagina: 0, tamano: 50, total: 1 } }),
  );
  await page.route('**/api/tesoreria/categorias-movimiento', (ruta) =>
    ruta.fulfill({ json: CATEGORIAS }),
  );
  await page.route('**/api/tesoreria/cuentas', (ruta) => ruta.fulfill({ json: CUENTAS }));
  await page.route('**/api/tesoreria/facturas/configuracion', (ruta) =>
    ruta.fulfill({ json: { avisoDias: 7 } }),
  );
  await page.route('**/api/tesoreria/facturas/resumen-vencimientos', (ruta) =>
    ruta.fulfill({
      json: { vencidas: 0, importeVencido: 0, proximas: 0, importeProximo: 0, dias: 7 },
    }),
  );
  await page.route('**/api/tesoreria/facturas/f1/pago', (ruta) => {
    const d = ruta.request().postDataJSON();
    s.factura = { ...s.factura, estado: 'PAGADA', version: 1 };
    s.pagos = [
      {
        id: 'pg1',
        fecha: d.fecha,
        cuentaId: d.cuentaId,
        cuenta: 'Banco',
        importe: 120.5,
        nota: null,
        vigente: true,
        motivo: null,
        deshecho: null,
        movimientoId: 'm1',
      },
    ];
    return ruta.fulfill({ json: detalle(s) });
  });
  await page.route('**/api/tesoreria/facturas/f1', (ruta) => ruta.fulfill({ json: detalle(s) }));
  await page.route(
    (url) => url.pathname === '/api/tesoreria/facturas',
    (ruta) => (ruta.request().method() === 'POST' ? alta(ruta) : lista(ruta)),
  );
  const lista = (ruta: Route) =>
    ruta.fulfill({
      json: {
        elementos: s.factura ? [s.factura] : [],
        pagina: 0,
        tamano: 50,
        total: s.factura ? 1 : 0,
        importe: s.factura ? 120.5 : 0,
        pendiente: s.factura ? 120.5 : 0,
        vencido: 0,
      },
    });
  const alta = (ruta: Route) => {
    // Multipart: el JSON de los datos viaja como una parte más.
    const cuerpo = ruta.request().postData() ?? '';
    const json = cuerpo.slice(cuerpo.indexOf('{'), cuerpo.indexOf('}') + 1);
    s.datos = JSON.parse(json);
    s.conFichero = cuerpo.includes('filename="factura.pdf"');
    s.factura = {
      id: 'f1',
      proveedorId: 'p1',
      proveedor: PROVEEDOR.nombre,
      numero: s.datos!['numero'],
      fechaEmision: s.datos!['fechaEmision'],
      fechaVencimiento: s.datos!['fechaEmision'],
      concepto: s.datos!['concepto'],
      categoriaId: 'flo',
      categoria: 'Flores y cera',
      importe: s.datos!['importe'],
      estado: 'PENDIENTE',
      vencida: false,
      vencePronto: true,
      conFichero: s.conFichero,
      version: 0,
    };
    return ruta.fulfill({ status: 201, json: detalle(s) });
  };
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations).toEqual([]);
}

test.describe('Facturas de proveedores', () => {
  test('registra una factura con su PDF y la paga', async ({ page }) => {
    const estado: Estado = { factura: null, pagos: [], datos: null, conFichero: false };
    await simularApi(page, estado);

    await page.goto('/gestion/tesoreria/facturas');
    await expect(
      page.getByRole('heading', { name: 'Facturas de proveedores', level: 1 }),
    ).toBeVisible();
    await expect(page.getByText('No hay facturas con este filtro.')).toBeVisible();
    await sinErroresAccesibilidad(page);

    await page.getByRole('button', { name: 'Registrar factura' }).click();
    const formulario = page.locator('form', {
      has: page.getByRole('heading', { name: 'Registrar factura' }),
    });
    await formulario.getByLabel('Proveedor', { exact: true }).selectOption('p1');
    await formulario.getByLabel('Número de la factura').fill('2030/015');
    await formulario.getByLabel('Concepto', { exact: true }).fill('Cera para el triduo');
    await formulario.getByLabel('Importe total').fill('120,50');
    await formulario.getByLabel('Fichero de la factura').setInputFiles({
      name: 'factura.pdf',
      mimeType: 'application/pdf',
      buffer: Buffer.from('%PDF-1.4'),
    });
    await expect(formulario.getByLabel('Categoría', { exact: true })).toHaveValue('flo');
    await sinErroresAccesibilidad(page);
    await formulario.getByRole('button', { name: 'Guardar' }).click();

    await expect(page.getByRole('heading', { name: 'Cerería de prueba · 2030/015' })).toBeVisible();
    expect(estado.datos).toMatchObject({ proveedorId: 'p1', importe: 120.5, categoriaId: 'flo' });
    expect(estado.conFichero).toBe(true);
    await expect(page.getByRole('button', { name: 'Descargar factura.pdf' })).toBeVisible();
    await sinErroresAccesibilidad(page);

    await page.getByRole('button', { name: 'Pagar', exact: true }).click();
    await expect(page.getByLabel('Cuenta', { exact: true })).toHaveValue('banco');
    await sinErroresAccesibilidad(page);
    await page.getByRole('button', { name: 'Marcar como pagada' }).click();

    await expect(
      page.getByText('Factura pagada. El gasto ya está apuntado en el libro.'),
    ).toBeVisible();
    await expect(page.getByRole('button', { name: 'Deshacer el pago' })).toBeVisible();
    await sinErroresAccesibilidad(page);
  });

  test('la lista de proveedores y su formulario son accesibles', async ({ page }) => {
    await simularApi(page, { factura: null, pagos: [], datos: null, conFichero: false });
    await page.goto('/gestion/tesoreria/proveedores');
    await expect(page.getByRole('heading', { name: 'Proveedores', level: 1 })).toBeVisible();
    await expect(page.getByText('Cerería de prueba', { exact: true })).toBeVisible();
    await sinErroresAccesibilidad(page);
    await page.getByRole('button', { name: 'Nuevo proveedor' }).click();
    await expect(page.getByLabel('NIF o CIF')).toBeVisible();
    await sinErroresAccesibilidad(page);
  });
});
