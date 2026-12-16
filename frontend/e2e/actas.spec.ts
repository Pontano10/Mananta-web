import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Actas (S25), con la API simulada: Secretaría redacta el acta de una junta celebrada, la guarda, la
 * aprueba (ya no se puede editar), descarga el PDF y le añade una diligencia. La inmutabilidad la
 * garantiza el servidor; aquí se comprueba que la interfaz no ofrece editar un acta aprobada. Datos
 * inventados.
 */

const ENTIDAD = {
  id: 'e1',
  nombre: 'Corporación de prueba',
  tipo: 'CORPORACION',
  nombreSede: null,
};
const ANIO = new Date().getFullYear();

interface Estado {
  acta: Record<string, unknown> | null;
  guardados: number;
}

const REUNION = {
  entidad: 'Corporación de prueba',
  cif: null,
  tipoEntidad: 'CORPORACION',
  tipoActo: 'Junta ordinaria',
  convocatoria: 'Junta ordinaria',
  fecha: `${ANIO}-01-12`,
  horaPrimera: '20:00:00',
  horaSegunda: '20:30:00',
  lugar: 'Cuartel',
  puntos: ['Lectura del acta anterior', 'Ruegos y preguntas'],
  convocados: 3,
  presentes: 2,
  excusados: 1,
  quorum: 'PRIMERA',
  asistentes: ['Ana Pérez', 'Blas Gil'],
  excusadosNombres: ['Celia Ruiz'],
};

function nuevaActa(): Record<string, unknown> {
  return {
    id: 'a1',
    convocatoriaId: 'c1',
    titulo: 'Acta de Junta ordinaria',
    cuerpo: '<h3>1. Lectura del acta anterior</h3><h3>2. Ruegos y preguntas</h3>',
    incluirAsistentes: true,
    estado: 'BORRADOR',
    anio: ANIO,
    numero: null,
    fechaAprobacion: null,
    aprobadaEn: null,
    aprobadaMomento: null,
    pdfHuella: null,
    reunion: REUNION,
    diligencias: [],
    version: 0,
    creado: `${ANIO}-01-12T21:00:00Z`,
    actualizado: `${ANIO}-01-12T21:00:00Z`,
  };
}

async function simularApi(page: Page, estado: Estado) {
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Secretaría', correo: 'x@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: ['SECRETARIA:EDITAR'],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/secretaria/convocatorias/c1/acta', async (ruta) => {
    estado.acta = nuevaActa();
    await ruta.fulfill({ status: 201, json: estado.acta });
  });
  await page.route('**/api/secretaria/actas**', async (ruta) => {
    const peticion = ruta.request();
    const url = new URL(peticion.url());
    const resto = url.pathname.replace('/api/secretaria/actas', '');
    const metodo = peticion.method();
    const a = estado.acta;
    if (resto === '/pendientes') {
      await ruta.fulfill({
        json: a
          ? []
          : [
              {
                convocatoriaId: 'c1',
                titulo: 'Junta ordinaria',
                tipoActo: 'Junta ordinaria',
                fecha: `${ANIO}-01-12`,
              },
            ],
      });
      return;
    }
    if (resto === '' && metodo === 'GET') {
      await ruta.fulfill({
        json: {
          elementos: a ? [{ ...a, tipoActo: 'Junta ordinaria', fechaReunion: REUNION.fecha }] : [],
          pagina: 0,
          tamano: 50,
          total: a ? 1 : 0,
        },
      });
      return;
    }
    if (!a) {
      await ruta.fulfill({ status: 404, json: { error: 'no_encontrado' } });
      return;
    }
    if (resto === '/a1/pdf') {
      await ruta.fulfill({
        body: Buffer.from('%PDF-1.7 de prueba'),
        headers: {
          'Content-Type': 'application/pdf',
          'Content-Disposition': `attachment; filename="acta-1-${ANIO}.pdf"`,
        },
      });
      return;
    }
    if (resto === '/a1' && metodo === 'PUT') {
      // El servidor rechaza cambiar un acta aprobada.
      if (a['estado'] === 'APROBADA') {
        await ruta.fulfill({ status: 409, json: { error: 'acta_aprobada' } });
        return;
      }
      const cuerpo = peticion.postDataJSON();
      expect(cuerpo.version).toBe(a['version']);
      estado.guardados++;
      estado.acta = {
        ...a,
        titulo: cuerpo.titulo,
        cuerpo: cuerpo.cuerpo,
        incluirAsistentes: cuerpo.incluirAsistentes,
        version: (a['version'] as number) + 1,
      };
      await ruta.fulfill({ json: estado.acta });
      return;
    }
    if (resto === '/a1/aprobar') {
      const cuerpo = peticion.postDataJSON();
      estado.acta = {
        ...a,
        estado: 'APROBADA',
        numero: 1,
        fechaAprobacion: cuerpo.fecha,
        aprobadaEn: cuerpo.aprobadaEn,
        aprobadaMomento: `${ANIO}-02-01T10:00:00Z`,
        pdfHuella: 'a'.repeat(64),
      };
      await ruta.fulfill({ json: estado.acta });
      return;
    }
    if (resto === '/a1/diligencias') {
      const cuerpo = peticion.postDataJSON();
      estado.acta = {
        ...a,
        diligencias: [{ id: 'd1', texto: cuerpo.texto, creado: `${ANIO}-02-02T10:00:00Z` }],
        pdfHuella: 'b'.repeat(64),
      };
      await ruta.fulfill({ json: estado.acta });
      return;
    }
    await ruta.fulfill({ json: a });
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
  test.describe(`Actas (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('redactar, aprobar (ya no se edita), descargar y añadir una diligencia', async ({
      page,
    }) => {
      const estado: Estado = { acta: null, guardados: 0 };
      await simularApi(page, estado);

      await page.goto('/gestion/secretaria/actas');
      await expect(page.getByRole('heading', { level: 1, name: 'Actas' })).toBeVisible();
      await expect(page.getByText('No hay actas con estos filtros.')).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Redactar acta: Junta ordinaria' }).click();

      await expect(page).toHaveURL(/\/gestion\/secretaria\/actas\/a1$/);
      await expect(
        page.getByRole('heading', { level: 1, name: 'Acta de Junta ordinaria' }),
      ).toBeVisible();
      await expect(page.getByText('2 presentes de 3 convocados; 1 excusados')).toBeVisible();
      await expect(page.getByText('Ana Pérez, Blas Gil')).toBeVisible();
      await page
        .getByRole('textbox', { name: 'Título del acta' })
        .fill('Acta de la junta de enero');
      await page
        .getByRole('textbox', { name: 'Desarrollo de la sesión' })
        .fill('Se aprueba el acta anterior por unanimidad.');
      await expect(page.getByText('Hay cambios sin guardar.')).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Guardar', exact: true }).click();
      await expect(page.getByRole('status').first()).toContainText('Acta guardada.');
      expect(estado.guardados).toBe(1);

      // Aprobar: confirmación con la fecha; después ya no hay nada que editar.
      await page.getByRole('button', { name: 'Aprobar acta' }).click();
      await expect(
        page.getByText(/Una vez aprobada no se podrá modificar ni borrar/),
      ).toBeVisible();
      await page.getByLabel('Aprobada en (opcional)').fill('Junta ordinaria de febrero');
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Sí, aprobar el acta' }).click();
      await expect(page.getByRole('status').first()).toContainText('Acta aprobada.');
      await expect(page.getByRole('heading', { level: 1 })).toContainText(`Acta n.º 1/${ANIO}`);
      await expect(page.getByRole('button', { name: 'Guardar', exact: true })).toHaveCount(0);
      await expect(page.getByRole('textbox', { name: 'Título del acta' })).toHaveCount(0);
      await expect(page.getByText('Se aprueba el acta anterior por unanimidad.')).toBeVisible();
      await sinErroresAccesibilidad(page);

      const descarga = page.waitForEvent('download');
      await page.getByRole('button', { name: 'Descargar acta (PDF)' }).click();
      expect((await descarga).suggestedFilename()).toBe(`acta-1-${ANIO}.pdf`);

      // Diligencia: se añade al final y no se puede cambiar.
      await page
        .getByRole('textbox', { name: 'Nueva diligencia' })
        .fill('Se corrige el nombre del tesorero.');
      await page.getByRole('button', { name: 'Añadir diligencia' }).click();
      await expect(page.getByRole('status').first()).toContainText('Diligencia añadida.');
      await expect(page.getByText('Se corrige el nombre del tesorero.')).toBeVisible();
      await sinErroresAccesibilidad(page);

      // En el libro aparece con su número.
      await page.getByRole('link', { name: 'Volver a las actas' }).click();
      await expect(page.getByRole('link', { name: /Acta n\.º 1\/\d{4}/ })).toBeVisible();
      await expect(
        page.getByRole('button', { name: `Descargar el libro de ${ANIO} (PDF)` }),
      ).toBeVisible();
      await sinErroresAccesibilidad(page);
    });
  });
}
