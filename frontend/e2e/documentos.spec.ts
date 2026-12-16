import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Documentos (S23), con la API simulada: Secretaría crea una carpeta, sube un documento interno y otro
 * para todos (confirmando la publicación); un hermano ve y descarga solo el segundo. Quién ve qué lo
 * decide el servidor: aquí lo imita el simulador. Datos inventados.
 */

const ENTIDAD = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };

interface Documento {
  id: string;
  titulo: string;
  descripcion: string | null;
  carpetaId: string | null;
  visibilidad: string;
}

interface Estado {
  quien: 'secretaria' | 'hermano';
  carpetas: { id: string; nombre: string; padreId: string | null; nivel: number }[];
  documentos: Documento[];
  descargas: string[];
}

function detalle(d: Documento) {
  return {
    ...d,
    ruta: [],
    perfiles: [],
    hermanos: [],
    versiones: [
      {
        id: 'v-' + d.id,
        numero: 1,
        nombre: `${d.id}.pdf`,
        tipoMime: 'application/pdf',
        tamano: 2048,
        nota: null,
        subidoPor: 'Secretaría',
        subido: '2026-12-16T10:00:00Z',
        vigente: true,
      },
    ],
    publicadoEn: d.visibilidad === 'INTERNO' ? null : '2026-12-16T10:00:00Z',
    creado: '2026-12-16T10:00:00Z',
    actualizado: '2026-12-16T10:00:00Z',
  };
}

function enPortal(d: Documento) {
  return {
    id: d.id,
    titulo: d.titulo,
    descripcion: d.descripcion,
    carpetaId: d.carpetaId,
    nombre: `${d.id}.pdf`,
    tipoMime: 'application/pdf',
    tamano: 2048,
    version: 1,
    actualizado: '2026-12-16T10:00:00Z',
  };
}

async function simularApi(page: Page, estado: Estado) {
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u-' + estado.quien, nombre: estado.quien, correo: 'x@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: estado.quien === 'secretaria' ? ['DOCUMENTOS:EDITAR'] : [],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/documentos**', async (ruta) => {
    const peticion = ruta.request();
    const url = new URL(peticion.url());
    const metodo = peticion.method();
    if (url.pathname === '/api/documentos/carpetas' && metodo === 'POST') {
      const cuerpo = peticion.postDataJSON();
      const carpeta = { id: 'c1', nombre: cuerpo.nombre, padreId: cuerpo.padreId, nivel: 1 };
      estado.carpetas.push(carpeta);
      await ruta.fulfill({ status: 201, json: { ...carpeta, documentos: 0 } });
      return;
    }
    if (url.pathname === '/api/documentos/carpetas') {
      await ruta.fulfill({
        json: estado.carpetas.map((c) => ({
          ...c,
          documentos: estado.documentos.filter((d) => d.carpetaId === c.id).length,
        })),
      });
      return;
    }
    if (url.pathname === '/api/documentos/destinatarios/perfiles') {
      await ruta.fulfill({ json: [] });
      return;
    }
    if (url.pathname === '/api/documentos/alcance') {
      expect(peticion.postDataJSON()).toMatchObject({ visibilidad: 'TODOS' });
      await ruta.fulfill({ json: { personas: 25 } });
      return;
    }
    if (url.pathname === '/api/documentos' && metodo === 'POST') {
      const cuerpo = peticion.postDataBuffer()?.toString('utf8') ?? '';
      const json = /\{"titulo".*\}/.exec(cuerpo)?.[0] ?? '{}';
      const datos = JSON.parse(json);
      expect(cuerpo).toContain('filename="');
      const documento: Documento = {
        id: 'd' + (estado.documentos.length + 1),
        titulo: datos.titulo,
        descripcion: datos.descripcion,
        carpetaId: datos.carpetaId,
        visibilidad: datos.visibilidad,
      };
      estado.documentos.push(documento);
      await ruta.fulfill({ status: 201, json: detalle(documento) });
      return;
    }
    if (url.pathname === '/api/documentos') {
      const carpeta = url.searchParams.get('carpeta');
      const elementos = estado.documentos
        .filter((d) => d.carpetaId === carpeta)
        .map((d) => ({
          id: d.id,
          titulo: d.titulo,
          carpetaId: d.carpetaId,
          visibilidad: d.visibilidad,
          versionVigente: 1,
          nombre: `${d.id}.pdf`,
          tipoMime: 'application/pdf',
          tamano: 2048,
          actualizado: '2026-12-16T10:00:00Z',
        }));
      await ruta.fulfill({ json: { elementos, pagina: 0, tamano: 50, total: elementos.length } });
      return;
    }
    const documento = estado.documentos.find((d) => url.pathname.endsWith('/' + d.id));
    await (documento
      ? ruta.fulfill({ json: detalle(documento) })
      : ruta.fulfill({ status: 404, json: { error: 'no_encontrado' } }));
  });
  // Portal: el servidor solo devuelve lo publicado (aquí, lo que no es interno).
  await page.route('**/api/portal/documentos**', async (ruta) => {
    const url = new URL(ruta.request().url());
    const visibles = estado.documentos.filter((d) => d.visibilidad !== 'INTERNO');
    if (url.pathname === '/api/portal/documentos/carpetas') {
      const ids = new Set(visibles.map((d) => d.carpetaId));
      await ruta.fulfill({ json: estado.carpetas.filter((c) => ids.has(c.id)) });
      return;
    }
    if (url.pathname === '/api/portal/documentos/recientes') {
      await ruta.fulfill({ json: visibles.map(enPortal) });
      return;
    }
    if (url.pathname.endsWith('/descarga')) {
      const id = url.pathname.split('/').at(-2)!;
      if (!visibles.some((d) => d.id === id)) {
        await ruta.fulfill({ status: 404, json: { error: 'no_encontrado' } });
        return;
      }
      estado.descargas.push(id);
      await ruta.fulfill({
        body: '%PDF-1.4',
        headers: {
          'Content-Type': 'application/pdf',
          'Content-Disposition': `attachment; filename="${id}.pdf"`,
        },
      });
      return;
    }
    const carpeta = url.searchParams.get('carpeta');
    const elementos = visibles.filter((d) => d.carpetaId === carpeta).map(enPortal);
    await ruta.fulfill({ json: { elementos, pagina: 0, tamano: 50, total: elementos.length } });
  });
  await page.route('**/api/portal/inicio', (ruta) =>
    ruta.fulfill({
      json: {
        ficha: { id: 'h1', numero: 7, nombre: 'Ana', apellido1: 'Pérez', apellido2: null },
        pagador: null,
        dependientes: [],
        solicitud: null,
      },
    }),
  );
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(
    resultado.violations.map((v) => `${v.id}: ${v.help} ${v.nodes.map((n) => n.html).join(' | ')}`),
  ).toEqual([]);
}

async function subir(page: Page, titulo: string, visibilidad: string) {
  await page.getByRole('link', { name: 'Subir documento' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Subir documento' })).toBeVisible();
  await page.getByRole('textbox', { name: 'Título' }).fill(titulo);
  await page.getByRole('radio', { name: visibilidad }).check();
  await page.getByLabel('Fichero', { exact: true }).setInputFiles({
    name: 'documento.pdf',
    mimeType: 'application/pdf',
    buffer: Buffer.from('%PDF-1.4'),
  });
}

for (const [nombre, tamano] of [
  ['móvil', { width: 360, height: 740 }],
  ['escritorio', { width: 1440, height: 900 }],
] as const) {
  test.describe(`Documentos (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('Secretaría sube uno interno y otro para todos; el hermano solo ve y descarga el segundo', async ({
      page,
    }) => {
      const estado: Estado = { quien: 'secretaria', carpetas: [], documentos: [], descargas: [] };
      await simularApi(page, estado);

      await page.goto('/gestion/documentos');
      await expect(page.getByRole('heading', { level: 1, name: 'Documentos' })).toBeVisible();
      await expect(page.getByText('Esta carpeta está vacía.')).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Carpeta nueva y entrar en ella.
      await page.getByRole('button', { name: 'Nueva carpeta aquí' }).click();
      await page.getByRole('textbox', { name: 'Nombre de la carpeta' }).fill('Estatutos');
      await page.getByRole('button', { name: 'Crear carpeta' }).click();
      await expect(page.getByText('Carpeta creada.')).toBeVisible();
      await page.getByRole('link', { name: /Estatutos/ }).click();
      await expect(page.getByRole('navigation', { name: 'Carpeta actual' })).toContainText(
        'Estatutos',
      );

      // Uno interno: se sube sin confirmar.
      await subir(page, 'Acta interna', 'Solo en Gestión');
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Subir documento' }).click();
      await expect(page.getByRole('heading', { level: 1, name: 'Acta interna' })).toBeVisible();
      await expect(page.getByText('Documento subido.')).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Versiones' })).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Uno para todos: pide confirmar con cuántas personas lo verán.
      await page.getByRole('link', { name: 'Volver a la biblioteca' }).click();
      await subir(page, 'Estatutos vigentes', 'Todos los hermanos');
      await page.getByRole('button', { name: 'Subir documento' }).click();
      await expect(page.getByText('Lo verán 25 personas en su portal.')).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Sí, guardar y publicar' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Estatutos vigentes' }),
      ).toBeVisible();
      expect(estado.documentos.map((d) => d.carpetaId)).toEqual(['c1', 'c1']);

      // El hermano: tarjeta en el inicio, la carpeta y solo el documento publicado.
      estado.quien = 'hermano';
      await page.goto('/portal');
      await expect(page.getByRole('heading', { name: 'Documentos recientes' })).toBeVisible();
      await page.getByRole('link', { name: 'Ver todos los documentos' }).click();
      await expect(page.getByRole('heading', { level: 1, name: 'Documentos' })).toBeVisible();
      await page.getByRole('link', { name: 'Estatutos', exact: true }).click();
      await expect(page.getByRole('heading', { name: 'Estatutos vigentes' })).toBeVisible();
      await expect(page.getByText('Acta interna')).toHaveCount(0);
      await sinErroresAccesibilidad(page);
      const descarga = page.waitForEvent('download');
      await page.getByRole('button', { name: 'Descargar «Estatutos vigentes»' }).click();
      expect((await descarga).suggestedFilename()).toBe('d2.pdf');
      expect(estado.descargas).toEqual(['d2']);
    });
  });
}
