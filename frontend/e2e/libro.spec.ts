import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Libro de ingresos y gastos (S33), con la API simulada: Tesorería anota un gasto, consulta los saldos y
 * cierra un ejercicio terminado escribiendo la confirmación. Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};

const CUENTAS = [
  {
    id: 'caja',
    tipo: 'CAJA',
    nombre: 'Caja',
    ibanEnmascarado: null,
    uso: 'EFECTIVO',
    codigoPgc: '570',
    saldoApertura: 0,
    ejercicioApertura: 2029,
    ejercicioAperturaEtiqueta: '2029',
    aperturaEditable: false,
    archivada: false,
    saldo: 150,
    version: 0,
  },
  {
    id: 'banco',
    tipo: 'BANCO',
    nombre: 'Banco',
    ibanEnmascarado: '**** 1332',
    uso: 'BANCO',
    codigoPgc: '572',
    saldoApertura: 1000,
    ejercicioApertura: 2029,
    ejercicioAperturaEtiqueta: '2029',
    aperturaEditable: false,
    archivada: false,
    saldo: 1000,
    version: 0,
  },
];

const CATEGORIAS = [
  {
    id: 'ord',
    tipo: 'INGRESO',
    nombre: 'Cuotas ordinarias',
    codigoPgc: '720',
    sistema: true,
    archivada: false,
    version: 0,
  },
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

interface Estado {
  movimientos: Record<string, unknown>[];
  cerrado: boolean;
}

function ejercicios(s: Estado) {
  const gastos = s.movimientos.reduce((t, m) => t + (m['importe'] as number), 0);
  const hoy = new Date().getFullYear();
  return [
    {
      ejercicio: hoy,
      etiqueta: String(hoy),
      inicio: `${hoy}-01-01`,
      fin: `${hoy}-12-31`,
      estado: 'ABIERTO',
      cerrado: null,
      ingresos: 0,
      gastos,
      resultado: -gastos,
      saldos: [
        {
          cuentaId: 'caja',
          nombre: 'Caja',
          tipo: 'CAJA',
          archivada: false,
          inicial: 150,
          entradas: 0,
          salidas: 0,
          saldoFinal: 150,
        },
        {
          cuentaId: 'banco',
          nombre: 'Banco',
          tipo: 'BANCO',
          archivada: false,
          inicial: 1000,
          entradas: 0,
          salidas: gastos,
          saldoFinal: 1000 - gastos,
        },
      ],
      cerrable: false,
      confirmacion: `CERRAR ${hoy}`,
    },
    {
      ejercicio: hoy - 1,
      etiqueta: String(hoy - 1),
      inicio: `${hoy - 1}-01-01`,
      fin: `${hoy - 1}-12-31`,
      estado: s.cerrado ? 'CERRADO' : 'ABIERTO',
      cerrado: s.cerrado ? `${hoy}-01-10T10:00:00Z` : null,
      ingresos: 150,
      gastos: 0,
      resultado: 150,
      saldos: [
        {
          cuentaId: 'caja',
          nombre: 'Caja',
          tipo: 'CAJA',
          archivada: false,
          inicial: 0,
          entradas: 150,
          salidas: 0,
          saldoFinal: 150,
        },
      ],
      cerrable: !s.cerrado,
      confirmacion: `CERRAR ${hoy - 1}`,
    },
  ];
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
  await page.route('**/api/tesoreria/cuentas', (ruta) => ruta.fulfill({ json: CUENTAS }));
  await page.route('**/api/tesoreria/categorias-movimiento', (ruta) =>
    ruta.fulfill({ json: CATEGORIAS }),
  );
  await page.route('**/api/tesoreria/ejercicios', (ruta) => ruta.fulfill({ json: ejercicios(s) }));
  await page.route('**/api/tesoreria/ejercicios/*/cierre', (ruta) => {
    s.cerrado = true;
    return ruta.fulfill({ json: ejercicios(s)[1] });
  });
  await page.route('**/api/tesoreria/movimientos**', async (ruta) => {
    if (ruta.request().method() === 'POST') {
      const d = ruta.request().postDataJSON();
      const m = {
        id: `m${s.movimientos.length + 1}`,
        ejercicio: new Date().getFullYear(),
        fecha: d.fecha,
        tipo: d.tipo,
        cuentaId: d.cuentaId,
        cuenta: 'Banco',
        cuentaDestinoId: null,
        cuentaDestino: null,
        categoriaId: d.categoriaId,
        categoria: 'Flores y cera',
        importe: d.importe,
        concepto: d.concepto,
        nota: d.nota,
        origen: 'MANUAL',
        reciboId: null,
        remesaId: null,
        facturaId: null,
        editable: true,
        version: 0,
      };
      s.movimientos.push(m);
      return ruta.fulfill({ status: 201, json: m });
    }
    const gastos = s.movimientos.reduce((t, m) => t + (m['importe'] as number), 0);
    return ruta.fulfill({
      json: {
        elementos: s.movimientos,
        pagina: 0,
        tamano: 50,
        total: s.movimientos.length,
        ingresos: 0,
        gastos,
        resultado: -gastos,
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

test.describe('Ingresos y gastos', () => {
  test('anota un gasto y los saldos lo reflejan', async ({ page }) => {
    const estado: Estado = { movimientos: [], cerrado: false };
    await simularApi(page, estado);

    await page.goto('/gestion/tesoreria/libro');
    await expect(page.getByRole('heading', { name: 'Ingresos y gastos', level: 1 })).toBeVisible();
    await expect(page.getByText('No hay movimientos con estos filtros.')).toBeVisible();
    await sinErroresAccesibilidad(page);

    await page.getByRole('button', { name: 'Nuevo gasto' }).click();
    // Dentro del formulario: el filtro del libro también se llama «Categoría».
    const formulario = page.locator('form', {
      has: page.getByRole('heading', { name: 'Nuevo gasto' }),
    });
    await formulario.getByLabel('Categoría', { exact: true }).selectOption('flo');
    await formulario.getByLabel('Importe (€)').fill('12,50');
    await formulario.getByLabel('Concepto', { exact: true }).fill('Cera para el triduo');
    await sinErroresAccesibilidad(page);
    await page.getByRole('button', { name: 'Guardar' }).click();

    await expect(page.getByText('Movimiento guardado.')).toBeVisible();
    await expect(page.getByText('Cera para el triduo')).toBeVisible();
    await expect(page.getByText('Banco: 987,50 €')).toBeVisible();
    await sinErroresAccesibilidad(page);
  });

  test('cierra un ejercicio terminado escribiendo la confirmación', async ({ page }) => {
    const estado: Estado = { movimientos: [], cerrado: false };
    await simularApi(page, estado);
    const anterior = new Date().getFullYear() - 1;

    await page.goto('/gestion/tesoreria/ejercicios');
    await expect(
      page.getByRole('heading', { name: 'Ejercicios y cierre', level: 1 }),
    ).toBeVisible();
    await sinErroresAccesibilidad(page);

    await page.getByRole('button', { name: `Cerrar el ejercicio ${anterior}` }).click();
    const cerrar = page.getByRole('button', { name: 'Cerrar definitivamente' });
    await expect(cerrar).toBeDisabled();
    await page.getByLabel(`Para confirmar, escribe CERRAR ${anterior}`).fill(`CERRAR ${anterior}`);
    await sinErroresAccesibilidad(page);
    await cerrar.click();

    await expect(page.getByText('Ejercicio cerrado. Sus saldos pasan al siguiente.')).toBeVisible();
    await expect(
      page.getByRole('heading', { name: `Ejercicio ${anterior} · Cerrado` }),
    ).toBeVisible();
    await sinErroresAccesibilidad(page);
  });
});
