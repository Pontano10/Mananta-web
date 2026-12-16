import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Convocatorias (S24), con la API simulada: Secretaría prepara una junta, la convoca, la ve en el
 * calendario y reenvía sin duplicar; un hermano la confirma en el portal; el día de la reunión se marca
 * la asistencia y se ve el quórum. Quién recibe qué lo decide el servidor: aquí lo imita el simulador.
 * Datos inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};
const JUNTA = { id: 't1', nombre: 'Junta ordinaria' };
const QUORUM_VACIO = {
  convocados: 0,
  presentes: 0,
  excusados: 0,
  quorumPrimera: null,
  quorumSegunda: 0,
  requeridosPrimera: 1,
  requeridosSegunda: 1,
  resultado: 'SIN_QUORUM',
};

type Quien = 'secretaria' | 'hermano';

interface Estado {
  quien: Quien;
  convocatoria: Record<string, unknown> | null;
  enviados: number;
  confirmacion: 'SI' | 'NO' | null;
  presentes: string[];
}

const CONVOCADOS = [
  { id: 'v1', hermanoId: 'h1', numero: 1, nombre: 'Ana Pérez', conCorreo: true },
  { id: 'v2', hermanoId: 'h2', numero: 2, nombre: 'Blas Gil', conCorreo: true },
  { id: 'v3', hermanoId: 'h3', numero: 3, nombre: 'Celia Ruiz', conCorreo: false },
];

function quorum(estado: Estado) {
  if (!estado.convocatoria || estado.convocatoria['estado'] === 'BORRADOR') return QUORUM_VACIO;
  const presentes = estado.presentes.length;
  return {
    ...QUORUM_VACIO,
    convocados: 3,
    presentes,
    requeridosPrimera: 2,
    resultado: presentes >= 2 ? 'PRIMERA' : presentes >= 1 ? 'SEGUNDA' : 'SIN_QUORUM',
  };
}

function detalle(estado: Estado) {
  return { ...estado.convocatoria, quorum: quorum(estado) };
}

async function simularApi(page: Page, estado: Estado) {
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u-' + estado.quien, nombre: estado.quien, correo: 'x@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: estado.quien === 'secretaria' ? ['SECRETARIA:EDITAR', 'CALENDARIO:VER'] : [],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/secretaria/tipos-acto', (ruta) => ruta.fulfill({ json: [JUNTA] }));
  await page.route('**/api/secretaria/destinatarios/perfiles', (ruta) =>
    ruta.fulfill({ json: [] }),
  );
  await page.route('**/api/secretaria/convocatorias**', async (ruta) => {
    const peticion = ruta.request();
    const ruta_ = new URL(peticion.url()).pathname.replace('/api/secretaria/convocatorias', '');
    const metodo = peticion.method();
    if (ruta_ === '' && metodo === 'GET') {
      const c = estado.convocatoria;
      await ruta.fulfill({
        json: {
          elementos: c
            ? [{ ...c, convocados: c['estado'] === 'BORRADOR' ? 0 : 3, presentes: 0 }]
            : [],
          pagina: 0,
          tamano: 50,
          total: c ? 1 : 0,
        },
      });
      return;
    }
    if (ruta_ === '' && metodo === 'POST') {
      const cuerpo = peticion.postDataJSON();
      expect(cuerpo).toMatchObject({
        tipoActoId: 't1',
        titulo: null,
        fecha: '2030-03-10',
        horaPrimera: '20:00',
        horaSegunda: '20:30',
        puntos: ['Lectura del acta anterior', 'Ruegos y preguntas'],
        destino: 'TODOS',
      });
      estado.convocatoria = {
        id: 'c1',
        titulo: 'Junta ordinaria',
        tipoActo: JUNTA,
        fecha: '2030-03-10',
        horaPrimera: '20:00:00',
        horaSegunda: '20:30:00',
        primera: '2030-03-10T19:00:00Z',
        segunda: '2030-03-10T19:30:00Z',
        lugar: 'Cuartel',
        observaciones: null,
        puntos: cuerpo.puntos,
        destino: 'TODOS',
        perfiles: [],
        hermanos: [],
        estado: 'BORRADOR',
        eventoId: null,
        asistenciaAbierta: false,
        avisosCambio: 0,
        convocadaEn: null,
        celebradaEn: null,
        canceladaEn: null,
        creado: '2026-12-16T10:00:00Z',
        actualizado: '2026-12-16T10:00:00Z',
      };
      await ruta.fulfill({ status: 201, json: detalle(estado) });
      return;
    }
    const [, , accion] = ruta_.split('/');
    switch (accion) {
      case undefined:
        await ruta.fulfill({ json: detalle(estado) });
        return;
      case 'alcance':
        await ruta.fulfill({
          json: { convocados: 3, correos: 2, sinCorreo: 1, pendientes: 2 - estado.enviados },
        });
        return;
      case 'convocar':
        estado.convocatoria = {
          ...estado.convocatoria,
          estado: 'CONVOCADA',
          eventoId: 'ev-c1',
          convocadaEn: '2026-12-16T10:05:00Z',
        };
        estado.enviados = 2;
        await ruta.fulfill({ json: { correos: 2 } });
        return;
      case 'reenviar':
        // El registro de envíos evita repetir: a quien ya la recibió no se le vuelve a mandar.
        await ruta.fulfill({ json: { correos: 0 } });
        return;
      case 'convocados':
        await ruta.fulfill({
          json: CONVOCADOS.map((c) => ({
            ...c,
            recibidaEn: c.conCorreo ? '2026-12-16T10:05:00Z' : null,
            confirmacion: c.id === 'v1' ? estado.confirmacion : null,
            asistencia: estado.presentes.includes(c.id) ? 'PRESENTE' : 'AUSENTE',
          })),
        });
        return;
      case 'asistencia': {
        for (const cambio of peticion.postDataJSON().cambios) {
          if (cambio.asistencia === 'PRESENTE') estado.presentes.push(cambio.convocadoId);
        }
        await ruta.fulfill({ json: detalle(estado) });
        return;
      }
      default:
        await ruta.fulfill({ status: 404, json: { error: 'no_encontrado' } });
    }
  });
  // El evento que crea la convocatoria en el calendario.
  await page.route('**/api/calendario/tipos-acto', (ruta) => ruta.fulfill({ json: [JUNTA] }));
  await page.route('**/api/calendario/eventos/ev-c1', (ruta) =>
    ruta.fulfill({
      json: {
        id: 'ev-c1',
        titulo: 'Junta ordinaria',
        tipoActo: JUNTA,
        inicio: '2030-03-10T19:00:00Z',
        fin: '2030-03-10T19:00:00Z',
        todoElDia: false,
        fechaInicio: '2030-03-10',
        horaInicio: '20:00:00',
        fechaFin: '2030-03-10',
        horaFin: null,
        lugar: 'Cuartel',
        descripcion: null,
        visibilidad: 'TODOS',
        cancelado: false,
        origen: 'CONVOCATORIA',
        origenId: 'c1',
      },
    }),
  );
  // Portal: solo las convocatorias en las que estoy.
  await page.route('**/api/portal/convocatorias**', async (ruta) => {
    const peticion = ruta.request();
    const c = estado.convocatoria;
    const mia = c && {
      ...c,
      tipoActo: JUNTA.nombre,
      miConfirmacion: estado.confirmacion,
      puedeConfirmar: c['estado'] === 'CONVOCADA',
    };
    if (peticion.method() === 'PUT') {
      estado.confirmacion = peticion.postDataJSON().confirmacion;
      await ruta.fulfill({ json: { ...mia, miConfirmacion: estado.confirmacion } });
      return;
    }
    if (new URL(peticion.url()).pathname === '/api/portal/convocatorias') {
      await ruta.fulfill({ json: { proximas: mia ? [{ ...mia, puntos: [] }] : [], pasadas: [] } });
      return;
    }
    await ruta.fulfill({ json: mia });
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
  test.describe(`Convocatorias (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('convocar una junta, confirmarla en el portal y llevar la asistencia', async ({
      page,
    }) => {
      const estado: Estado = {
        quien: 'secretaria',
        convocatoria: null,
        enviados: 0,
        confirmacion: null,
        presentes: [],
      };
      await simularApi(page, estado);

      // Lista vacía y nueva convocatoria.
      await page.goto('/gestion/secretaria/convocatorias');
      await expect(page.getByRole('heading', { level: 1, name: 'Convocatorias' })).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('link', { name: 'Nueva convocatoria' }).click();

      await expect(
        page.getByRole('heading', { level: 1, name: 'Nueva convocatoria' }),
      ).toBeVisible();
      await page.getByRole('combobox', { name: 'Tipo de reunión' }).click();
      await page.getByRole('option', { name: 'Junta ordinaria' }).click();
      await page.getByLabel('Fecha', { exact: true }).fill('2030-03-10');
      await page.getByLabel('Hora de segunda convocatoria (opcional)').fill('20:30');
      await page.getByRole('button', { name: 'En el lugar habitual: cuartel' }).click();
      await page.getByRole('textbox', { name: 'Punto 1' }).fill('Ruegos y preguntas');
      await page.getByRole('button', { name: 'Añadir un punto' }).click();
      await page.getByRole('textbox', { name: 'Punto 2' }).fill('Lectura del acta anterior');
      await page.getByRole('button', { name: 'Subir el punto 2' }).click();
      await expect(page.getByRole('status')).toContainText('Punto movido a la posición 1.');
      await expect(page.getByRole('textbox', { name: 'Punto 1' })).toHaveValue(
        'Lectura del acta anterior',
      );
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Guardar borrador' }).click();
      await expect(page).toHaveURL(/\/gestion\/secretaria\/convocatorias\/c1$/);
      await expect(page.getByRole('status')).toContainText('Convocatoria guardada.');

      // Convocar: confirmación con el alcance y aviso de los correos en cola.
      await page.getByRole('button', { name: 'Convocar y enviar' }).click();
      await expect(
        page.getByText(/Se convocará a 3 personas y se enviarán 2 correos/),
      ).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Sí, convocar y enviar' }).click();
      await expect(page.getByRole('status')).toContainText(
        'Convocatoria enviada. Correos en cola: 2.',
      );
      await expect(page.getByRole('textbox', { name: 'Punto 1' })).toBeDisabled();

      // Reenviar no duplica: todos la han recibido, así que no hay nada que enviar.
      await page.getByRole('button', { name: 'Reenviar a quien no la ha recibido' }).click();
      await expect(page.getByText(/Se enviará a 0 direcciones/)).toBeVisible();
      await expect(page.getByRole('button', { name: 'Sí, reenviar' })).toBeDisabled();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'No, volver' }).click();

      // En el calendario aparece y se gestiona desde la convocatoria.
      await page.getByRole('link', { name: 'Ver en el calendario' }).click();
      await expect(page).toHaveURL(/\/gestion\/calendario\/ev-c1$/);
      await expect(page.getByText(/Este evento lo creó una convocatoria/)).toBeVisible();
      await expect(page.getByRole('link', { name: 'Ir a la convocatoria' })).toHaveAttribute(
        'href',
        '/gestion/secretaria/convocatorias/c1',
      );
      await expect(page.getByRole('button', { name: 'Guardar' })).toHaveCount(0);
      await sinErroresAccesibilidad(page);

      // Portal del hermano: la ve y confirma que asistirá.
      estado.quien = 'hermano';
      await page.goto('/portal/convocatorias');
      await expect(
        page.getByRole('heading', { level: 1, name: 'Mis convocatorias' }),
      ).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('link', { name: /Junta ordinaria/ }).click();
      await expect(page.getByText('Lectura del acta anterior')).toBeVisible();
      await page.getByRole('button', { name: 'Asistiré', exact: true }).click();
      await expect(page.getByRole('status')).toContainText('Has confirmado que asistirás.');
      await expect(page.getByRole('button', { name: 'Asistiré', exact: true })).toHaveAttribute(
        'aria-pressed',
        'true',
      );
      await sinErroresAccesibilidad(page);

      // El día de la reunión, Secretaría marca la asistencia y ve el quórum.
      estado.quien = 'secretaria';
      estado.convocatoria = { ...estado.convocatoria, asistenciaAbierta: true };
      await page.goto('/gestion/secretaria/convocatorias/c1/asistencia');
      await expect(
        page.getByRole('heading', { level: 1, name: 'Asistencia y quórum' }),
      ).toBeVisible();
      await expect(page.getByText('Todavía no hay quórum')).toBeVisible();
      await expect(page.getByText('Confirmaron en el portal que asistirían: 1')).toBeVisible();
      await page.getByRole('searchbox', { name: 'Buscar por número o nombre' }).fill('blas');
      await page
        .getByRole('radiogroup', { name: 'Asistencia de Blas Gil' })
        .getByRole('radio', { name: 'Presente' })
        .check();
      await expect(page.getByText('Hay quórum en segunda convocatoria')).toBeVisible();
      await page.getByRole('searchbox', { name: 'Buscar por número o nombre' }).fill('1');
      await page
        .getByRole('radiogroup', { name: 'Asistencia de Ana Pérez' })
        .getByRole('radio', { name: 'Presente' })
        .check();
      await expect(page.getByText('Hay quórum en primera convocatoria')).toBeVisible();
      await expect(page.getByText('Presentes: 2 de 3')).toBeVisible();
      await sinErroresAccesibilidad(page);
    });
  });
}
