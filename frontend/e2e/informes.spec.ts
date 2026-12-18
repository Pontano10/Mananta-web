import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Informes de tesorería (S35), con la API simulada: Tesorería consulta la cuenta de ingresos y gastos, pasa al
 * estado de tesorería, a la morosidad y a la comparativa, y descarga un PDF. Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};
const HOY = new Date().getFullYear();

function ejercicio(n: number, estado: 'ABIERTO' | 'CERRADO') {
  return {
    ejercicio: n,
    etiqueta: String(n),
    inicio: `${n}-01-01`,
    fin: `${n}-12-31`,
    estado,
    cerrado: null,
    ingresos: 0,
    gastos: 0,
    resultado: 0,
    saldos: [],
    cerrable: false,
    confirmacion: `CERRAR ${n}`,
  };
}

const RESULTADOS = {
  ejercicio: HOY,
  etiqueta: String(HOY),
  inicio: `${HOY}-01-01`,
  fin: `${HOY}-12-31`,
  provisional: true,
  anterior: HOY - 1,
  etiquetaAnterior: String(HOY - 1),
  cuentaId: null,
  cuentaNombre: null,
  ingresos: [
    {
      categoriaId: 'don',
      nombre: 'Donativos',
      codigoPgc: '723',
      archivada: false,
      importe: 100.1,
      porcentaje: 100,
      anterior: 200,
      diferencia: -99.9,
      variacion: -50,
    },
  ],
  gastos: [
    {
      categoriaId: 'flo',
      nombre: 'Flores y cera',
      codigoPgc: '602',
      archivada: false,
      importe: 30.05,
      porcentaje: 100,
      anterior: 0,
      diferencia: 30.05,
      variacion: null,
    },
  ],
  totalIngresos: 100.1,
  totalGastos: 30.05,
  resultado: 70.05,
  ingresosAnterior: 200,
  gastosAnterior: 0,
  resultadoAnterior: 200,
  meses: Array.from({ length: 12 }, (_, i) => ({
    anio: HOY,
    mes: i + 1,
    desde: `${HOY}-${String(i + 1).padStart(2, '0')}-01`,
    hasta: `${HOY}-${String(i + 1).padStart(2, '0')}-28`,
    ingresos: i === 0 ? 100.1 : 0,
    gastos: i === 0 ? 30.05 : 0,
    resultado: i === 0 ? 70.05 : 0,
    acumulado: 70.05,
  })),
};

const SALDO = {
  cuentaId: 'caja',
  nombre: 'Caja',
  tipo: 'CAJA',
  archivada: false,
  inicial: 0,
  ingresos: 100.1,
  gastos: 30.05,
  traspasosEntrada: 0,
  traspasosSalida: 0,
  saldoFinal: 70.05,
};

const ESTADO = {
  ejercicio: HOY,
  etiqueta: String(HOY),
  inicio: `${HOY}-01-01`,
  fin: `${HOY}-12-31`,
  provisional: true,
  cuentas: [SALDO],
  total: { ...SALDO, cuentaId: null, nombre: null, tipo: null },
  recibosPendientes: 2,
  pendienteCobro: 100,
  devuelto: 0,
  vencidoCobro: 60,
  facturasPendientes: 1,
  pendientePago: 45.5,
  vencidoPago: 0,
  posicionNeta: 124.55,
  fecha: `${HOY}-06-01`,
};

async function simularApi(page: Page) {
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Tesorera', correo: 'x@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: ['TESORERIA:VER'],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/tesoreria/ejercicios', (ruta) =>
    ruta.fulfill({ json: [ejercicio(HOY, 'ABIERTO'), ejercicio(HOY - 1, 'CERRADO')] }),
  );
  await page.route('**/api/tesoreria/cuentas', (ruta) =>
    ruta.fulfill({
      json: [
        {
          id: 'caja',
          tipo: 'CAJA',
          nombre: 'Caja',
          ibanEnmascarado: null,
          uso: 'EFECTIVO',
          codigoPgc: '570',
          saldoApertura: 0,
          ejercicioApertura: HOY - 1,
          ejercicioAperturaEtiqueta: String(HOY - 1),
          aperturaEditable: false,
          archivada: false,
          saldo: 70.05,
          version: 0,
        },
      ],
    }),
  );
  await page.route('**/api/tesoreria/informes/resultados/pdf**', (ruta) =>
    ruta.fulfill({
      body: '%PDF-1.7',
      contentType: 'application/pdf',
      headers: { 'Content-Disposition': `attachment; filename="ingresos-y-gastos-${HOY}.pdf"` },
    }),
  );
  await page.route('**/api/tesoreria/informes/resultados?**', (ruta) =>
    ruta.fulfill({ json: RESULTADOS }),
  );
  await page.route('**/api/tesoreria/informes/resultados', (ruta) =>
    ruta.fulfill({ json: RESULTADOS }),
  );
  await page.route('**/api/tesoreria/informes/estado', (ruta) => ruta.fulfill({ json: ESTADO }));
  await page.route('**/api/tesoreria/informes/comparativa', (ruta) =>
    ruta.fulfill({
      json: {
        ejercicios: [
          {
            ejercicio: HOY - 1,
            etiqueta: String(HOY - 1),
            provisional: false,
            ingresos: 200,
            gastos: 0,
            resultado: 200,
            saldoFinal: 200,
            hermanosConRecibos: 40,
          },
          {
            ejercicio: HOY,
            etiqueta: String(HOY),
            provisional: true,
            ingresos: 100.1,
            gastos: 30.05,
            resultado: 70.05,
            saldoFinal: 270.05,
            hermanosConRecibos: 42,
          },
        ],
        ingresos: [
          { categoriaId: 'don', nombre: 'Donativos', codigoPgc: '723', importes: [200, 100.1] },
        ],
        gastos: [
          { categoriaId: 'flo', nombre: 'Flores y cera', codigoPgc: '602', importes: [0, 30.05] },
        ],
      },
    }),
  );
  await page.route('**/api/tesoreria/morosidad**', (ruta) =>
    ruta.fulfill({
      json: {
        elementos: [
          {
            pagadorId: 'h1',
            pagadorNumero: 7,
            pagadorNombre: 'Hermano Moroso',
            recibos: 2,
            pendiente: 30,
            masAntiguo: `${HOY - 1}-01-15`,
            hasta30: 10,
            hasta90: 0,
            hasta365: 0,
            masDeUnAnio: 20,
          },
        ],
        pagina: 0,
        tamano: 50,
        total: 1,
        totalPendiente: 30,
        hasta: `${HOY}-06-01`,
        hasta30: 10,
        hasta90: 0,
        hasta365: 0,
        masDeUnAnio: 20,
      },
    }),
  );
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations).toEqual([]);
}

test.describe('Informes de tesorería', () => {
  test('recorre los informes y descarga la cuenta de ingresos y gastos en PDF', async ({
    page,
  }) => {
    await simularApi(page);

    await page.goto('/gestion/tesoreria/informes');
    await expect(
      page.getByRole('heading', { name: 'Informes de tesorería', level: 1 }),
    ).toBeVisible();
    await expect(page.getByRole('tab', { name: 'Ingresos y gastos' })).toHaveAttribute(
      'aria-selected',
      'true',
    );
    await expect(page.getByText('Provisional: el ejercicio sigue abierto')).toBeVisible();
    await expect(page.getByRole('cell', { name: '100,10 €' }).first()).toBeVisible();
    await sinErroresAccesibilidad(page);

    await page.getByLabel('Ver por meses').check();
    await expect(page.getByRole('link', { name: `Enero ${HOY}` })).toBeVisible();
    await sinErroresAccesibilidad(page);

    const descarga = page.waitForEvent('download');
    await page.getByRole('button', { name: 'Descargar PDF' }).click();
    expect((await descarga).suggestedFilename()).toBe(`ingresos-y-gastos-${HOY}.pdf`);

    await page.getByRole('tab', { name: 'Estado de tesorería' }).click();
    await expect(page.getByText('Pendiente de cobro (2 recibos)')).toBeVisible();
    await expect(page).toHaveURL(/pestana=estado/);
    await sinErroresAccesibilidad(page);

    await page.getByRole('tab', { name: 'Morosidad' }).click();
    await expect(page.getByText('Hermano Moroso')).toBeVisible();
    await expect(page.getByText('Más de un año: 20,00 €').first()).toBeVisible();
    await sinErroresAccesibilidad(page);

    await page.getByRole('tab', { name: 'Comparativa' }).click();
    await expect(page.getByRole('cell', { name: '270,05 €' })).toBeVisible();
    await sinErroresAccesibilidad(page);
  });

  test('la dirección antigua de morosidad lleva a su pestaña', async ({ page }) => {
    await simularApi(page);
    await page.goto('/gestion/tesoreria/morosidad');
    await expect(page.getByRole('tab', { name: 'Morosidad' })).toHaveAttribute(
      'aria-selected',
      'true',
    );
    await expect(page.getByText('Hermano Moroso')).toBeVisible();
  });
});
