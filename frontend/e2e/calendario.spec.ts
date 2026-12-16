import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Calendario (S22), con la API simulada: Secretaría crea un evento «solo cargos»; en el portal, un
 * hermano sin cargo ve solo el evento para todos. Quién ve qué lo decide el servidor: aquí lo imita el
 * simulador. Vistas de mes, semana y lista en móvil y escritorio. Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};
const CULTO = {
  id: 'ev1',
  titulo: 'Culto de hermandad',
  tipoActo: { id: 't2', nombre: 'Culto' },
  inicio: '2030-03-14T18:00:00Z',
  fin: '2030-03-14T19:00:00Z',
  todoElDia: false,
  fechaInicio: '2030-03-14',
  horaInicio: '19:00:00',
  fechaFin: '2030-03-14',
  horaFin: '20:00:00',
  lugar: 'Parroquia',
  descripcion: null,
  visibilidad: 'TODOS',
  cancelado: false,
};

type Quien = 'secretaria' | 'hermano';

interface Estado {
  quien: Quien;
  eventos: Record<string, unknown>[];
}

async function simularApi(page: Page, estado: Estado) {
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u-' + estado.quien, nombre: estado.quien, correo: 'x@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: estado.quien === 'secretaria' ? ['CALENDARIO:EDITAR'] : [],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/calendario/tipos-acto', (ruta) =>
    ruta.fulfill({
      json: [
        { id: 't1', nombre: 'Junta ordinaria' },
        { id: 't2', nombre: 'Culto' },
      ],
    }),
  );
  await page.route('**/api/calendario/eventos**', async (ruta) => {
    const peticion = ruta.request();
    const url = new URL(peticion.url());
    if (peticion.method() === 'POST') {
      const cuerpo = peticion.postDataJSON();
      expect(cuerpo).toMatchObject({
        titulo: 'Junta de gobierno',
        tipoActoId: 't1',
        fechaInicio: '2030-03-12',
        horaInicio: '20:30',
        todoElDia: false,
        lugar: 'Cuartel',
        visibilidad: 'SOLO_CARGOS',
      });
      const nuevo = {
        ...CULTO,
        id: 'ev2',
        titulo: cuerpo.titulo,
        tipoActo: { id: 't1', nombre: 'Junta ordinaria' },
        fechaInicio: '2030-03-12',
        fechaFin: '2030-03-12',
        horaInicio: '20:30:00',
        horaFin: null,
        lugar: 'Cuartel',
        visibilidad: 'SOLO_CARGOS',
      };
      estado.eventos.push(nuevo);
      await ruta.fulfill({ status: 201, json: nuevo });
      return;
    }
    if (url.pathname === '/api/calendario/eventos') {
      await ruta.fulfill({ json: estado.eventos });
      return;
    }
    const id = url.pathname.split('/').pop();
    await ruta.fulfill({ json: estado.eventos.find((e) => e['id'] === id) });
  });
  // Portal: el servidor no da los «solo cargos» a quien no tiene cargo.
  await page.route('**/api/portal/calendario**', async (ruta) => {
    const url = new URL(ruta.request().url());
    const visibles = estado.eventos.filter((e) => e['visibilidad'] === 'TODOS');
    if (url.pathname === '/api/portal/calendario' || url.pathname.endsWith('/proximos')) {
      await ruta.fulfill({ json: visibles });
      return;
    }
    const id = url.pathname.split('/').pop();
    const evento = visibles.find((e) => e['id'] === id);
    await (evento
      ? ruta.fulfill({ json: evento })
      : ruta.fulfill({ status: 404, json: { error: 'no_encontrado' } }));
  });
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(
    resultado.violations.map((v) => `${v.id}: ${v.help} ${v.nodes.map((n) => n.html).join(' | ')}`),
  ).toEqual([]);
}

for (const [nombre, tamano] of [
  ['móvil', { width: 360, height: 740 }],
  ['escritorio', { width: 1440, height: 900 }],
] as const) {
  test.describe(`Calendario (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('un evento «solo cargos» no lo ve un hermano sin cargo', async ({ page }) => {
      const estado: Estado = { quien: 'secretaria', eventos: [{ ...CULTO }] };
      await simularApi(page, estado);

      // Gestión: vista de mes con el día del culto elegido.
      await page.goto('/gestion/calendario?vista=mes&fecha=2030-03-14');
      await expect(page.getByRole('heading', { level: 1, name: 'Calendario' })).toBeVisible();
      await expect(page.getByRole('heading', { level: 2, name: 'Marzo de 2030' })).toBeVisible();
      await expect(page.getByRole('link', { name: /Culto de hermandad/ })).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Con el teclado se elige otro día de la rejilla y se crea un evento en él.
      await page.getByRole('button', { name: /jueves, 14 de marzo de 2030/ }).focus();
      await page.keyboard.press('ArrowLeft');
      await expect(
        page.getByRole('button', { name: /miércoles, 13 de marzo de 2030/ }),
      ).toBeFocused();
      await page.keyboard.press('ArrowLeft');
      await expect(page).toHaveURL(/fecha=2030-03-12/);
      await expect(page.getByRole('button', { name: /martes, 12 de marzo de 2030/ })).toBeFocused();
      await page.getByRole('link', { name: 'Nuevo evento este día' }).click();

      await expect(page.getByRole('heading', { level: 1, name: 'Nuevo evento' })).toBeVisible();
      await page.getByRole('textbox', { name: 'Título' }).fill('Junta de gobierno');
      await page.getByRole('combobox', { name: 'Tipo de acto' }).click();
      await page.getByRole('option', { name: 'Junta ordinaria' }).click();
      await page.getByLabel('Hora de inicio').fill('20:30');
      await page.getByRole('button', { name: 'En el lugar habitual: cuartel' }).click();
      await page.getByRole('radio', { name: 'Solo cargos' }).check();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Guardar' }).click();
      await expect(page.getByRole('status')).toContainText('Evento guardado.');
      await expect(page).toHaveURL(/\/gestion\/calendario\/ev2$/);

      // De vuelta en el calendario, en vista de semana se ven los dos, el nuevo marcado.
      await page.getByRole('link', { name: 'Volver al calendario' }).click();
      await page.getByRole('button', { name: 'Semana' }).click();
      await expect(page).toHaveURL(/vista=semana/);
      await expect(page.getByRole('link', { name: /Junta de gobierno/ })).toBeVisible();
      await expect(page.getByText('Solo cargos', { exact: true })).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Portal de un hermano sin cargo: solo el culto, en lista, en la tarjeta de inicio y por enlace.
      estado.quien = 'hermano';
      await page.goto('/portal/calendario?vista=lista&fecha=2030-03-01');
      await expect(page.getByRole('heading', { level: 1, name: 'Calendario' })).toBeVisible();
      await expect(page.getByRole('link', { name: /Culto de hermandad/ })).toBeVisible();
      await expect(page.getByText('Junta de gobierno')).toHaveCount(0);
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: /Culto de hermandad/ }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Culto de hermandad' }),
      ).toBeVisible();
      await expect(page.getByText('Parroquia')).toBeVisible();
      await sinErroresAccesibilidad(page);

      await page.goto('/portal/calendario/ev2');
      await expect(
        page.getByText('Este evento no existe o no está a tu disposición.'),
      ).toBeVisible();
    });
  });
}
