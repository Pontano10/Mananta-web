import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Tablón de anuncios (S21), con la API simulada: Secretaría redacta un anuncio para una selección
 * (un cargo y un hermano) y lo publica con aviso; el hermano elegido lo ve en su portal y otro hermano
 * no. Quién ve qué lo decide el servidor: aquí lo imita el simulador. Datos inventados.
 */

const ENTIDAD = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };
const ANA = { id: 'h1', numero: 7, nombre: 'Ana', apellido1: 'Pérez', apellido2: null };
const JUNTA = { id: 'p2', codigo: 'JUNTA', nombre: 'Junta de gobierno', tipo: 'CARGO' };

type Quien = 'secretaria' | 'ana' | 'pedro';

interface Estado {
  quien: Quien;
  anuncio: Record<string, unknown> | null;
  publicado: { avisar: boolean } | null;
}

async function simularApi(page: Page, estado: Estado) {
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u-' + estado.quien, nombre: estado.quien, correo: 'x@example.test' },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: estado.quien === 'secretaria' ? ['TABLON:EDITAR'] : [],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/portal/inicio', (ruta) =>
    ruta.fulfill({
      json: {
        ficha: estado.quien === 'ana' ? ANA : { ...ANA, id: 'h9', numero: 9, nombre: 'Pedro' },
        pagador: null,
        dependientes: [],
        solicitud: null,
      },
    }),
  );
  await page.route('**/api/tablon/destinatarios/perfiles', (ruta) =>
    ruta.fulfill({
      json: [{ id: 'p1', codigo: 'SECRETARIA', nombre: 'Secretaría', tipo: 'BASE' }, JUNTA],
    }),
  );
  await page.route('**/api/tablon/destinatarios/hermanos**', (ruta) =>
    ruta.fulfill({ json: [ANA] }),
  );
  await page.route('**/api/tablon/anuncios**', async (ruta) => {
    const peticion = ruta.request();
    const url = new URL(peticion.url());
    if (url.pathname === '/api/tablon/anuncios' && peticion.method() === 'POST') {
      const cuerpo = peticion.postDataJSON();
      expect(cuerpo).toMatchObject({
        titulo: 'Cabildo de cuentas',
        destino: 'SELECCION',
        perfiles: ['p2'],
        hermanos: ['h1'],
      });
      expect(cuerpo.cuerpoHtml).toContain('Os esperamos');
      estado.anuncio = {
        id: 'a1',
        titulo: cuerpo.titulo,
        cuerpoHtml: `<p>${'Os esperamos el sábado a las 20:00.'}</p>`,
        estado: 'BORRADOR',
        caducado: false,
        destino: 'SELECCION',
        caducaEl: null,
        perfiles: [JUNTA],
        hermanos: [ANA],
        adjuntos: [],
        publicadoEn: null,
        avisoEnviadoEn: null,
        creado: '2026-12-15T10:00:00Z',
        actualizado: '2026-12-15T10:00:00Z',
      };
      await ruta.fulfill({ status: 201, json: estado.anuncio });
      return;
    }
    if (url.pathname === '/api/tablon/anuncios') {
      const elementos = estado.anuncio
        ? [
            {
              ...estado.anuncio,
              avisoEnviado: !!estado.anuncio['avisoEnviadoEn'],
              adjuntos: 0,
            },
          ]
        : [];
      await ruta.fulfill({ json: { elementos, pagina: 0, tamano: 50, total: elementos.length } });
      return;
    }
    if (url.pathname.endsWith('/adjuntos') && peticion.method() === 'POST') {
      estado.anuncio = {
        ...estado.anuncio,
        adjuntos: [
          { id: 'f1', nombre: 'orden-del-dia.pdf', tipoMime: 'application/pdf', tamano: 2048 },
        ],
      };
      await ruta.fulfill({ json: estado.anuncio });
      return;
    }
    if (url.pathname.endsWith('/alcance')) {
      await ruta.fulfill({ json: { personas: 4, correos: 3 } });
      return;
    }
    if (url.pathname.endsWith('/publicar')) {
      estado.publicado = peticion.postDataJSON();
      estado.anuncio = {
        ...estado.anuncio,
        estado: 'PUBLICADO',
        publicadoEn: '2026-12-15T11:00:00Z',
        avisoEnviadoEn: estado.publicado?.avisar ? '2026-12-15T11:00:00Z' : null,
      };
      await ruta.fulfill({ json: estado.anuncio });
      return;
    }
    await ruta.fulfill({ json: estado.anuncio });
  });
  // Portal: el servidor solo devuelve el anuncio a quien va dirigido (aquí, Ana).
  await page.route('**/api/portal/tablon**', async (ruta) => {
    const url = new URL(ruta.request().url());
    const visible = estado.anuncio?.['estado'] === 'PUBLICADO' && estado.quien === 'ana';
    if (url.pathname === '/api/portal/tablon') {
      const elementos = visible
        ? [
            {
              id: 'a1',
              titulo: estado.anuncio!['titulo'],
              extracto: 'Os esperamos el sábado a las 20:00.',
              publicadoEn: estado.anuncio!['publicadoEn'],
              caducaEl: null,
              adjuntos: 0,
            },
          ]
        : [];
      await ruta.fulfill({ json: { elementos, pagina: 0, tamano: 20, total: elementos.length } });
      return;
    }
    await (visible
      ? ruta.fulfill({
          json: {
            id: 'a1',
            titulo: estado.anuncio!['titulo'],
            cuerpoHtml: estado.anuncio!['cuerpoHtml'],
            publicadoEn: estado.anuncio!['publicadoEn'],
            caducaEl: null,
            adjuntos: [],
          },
        })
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
  test.describe(`Tablón de anuncios (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('Secretaría publica para una selección y solo la ve quien va dirigido', async ({
      page,
    }) => {
      const estado: Estado = { quien: 'secretaria', anuncio: null, publicado: null };
      await simularApi(page, estado);

      await page.goto('/gestion/tablon');
      await expect(
        page.getByRole('heading', { level: 1, name: 'Tablón de anuncios' }),
      ).toBeVisible();
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: 'Nuevo anuncio' }).click();
      await expect(page.getByRole('heading', { level: 1, name: 'Nuevo anuncio' })).toBeVisible();
      await page.getByRole('textbox', { name: 'Título' }).fill('Cabildo de cuentas');
      await page
        .getByRole('textbox', { name: 'Texto del anuncio' })
        .fill('Os esperamos el sábado a las 20:00.');
      await page.getByRole('radio', { name: 'Solo a quien elija' }).check();
      await page.getByRole('checkbox', { name: 'Junta de gobierno' }).check();
      await page.getByRole('textbox', { name: 'Buscar por número o nombre' }).fill('Ana');
      await page.getByRole('button', { name: 'Buscar', exact: true }).click();
      await page.getByRole('button', { name: 'Añadir a Ana Pérez' }).click();
      await expect(page.getByRole('button', { name: 'Quitar a Ana Pérez' })).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Guardar borrador' }).click();

      await expect(
        page.getByRole('heading', { level: 1, name: 'Cabildo de cuentas' }),
      ).toBeVisible();
      await page.getByLabel('Añadir un adjunto').setInputFiles({
        name: 'orden-del-dia.pdf',
        mimeType: 'application/pdf',
        buffer: Buffer.from('%PDF-1.4'),
      });
      await expect(page.getByRole('button', { name: 'orden-del-dia.pdf (2 KB)' })).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Publicar', exact: true }).click();
      await expect(page.getByText('Lo verán 4 personas en su portal.')).toBeVisible();
      await page.getByRole('checkbox', { name: /Avisar también por correo \(3 correos\)/ }).check();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Sí, publicar' }).click();
      await expect(page.getByText('Anuncio publicado.')).toBeVisible();
      expect(estado.publicado).toEqual({ avisar: true });
      await expect(page.getByRole('button', { name: 'Retirar' })).toBeVisible();

      // Ana, elegida, lo ve en su portal.
      estado.quien = 'ana';
      await page.goto('/portal');
      await expect(page.getByRole('heading', { name: 'Últimos anuncios' })).toBeVisible();
      await page.getByRole('link', { name: 'Cabildo de cuentas' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Cabildo de cuentas' }),
      ).toBeVisible();
      await expect(page.getByText('Os esperamos el sábado a las 20:00.')).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('link', { name: 'Volver al tablón' }).click();
      await expect(page.getByRole('link', { name: 'Cabildo de cuentas' })).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Pedro no lo ve, ni entrando por la dirección.
      estado.quien = 'pedro';
      await page.goto('/portal/tablon');
      await expect(page.getByText('No hay anuncios para ti ahora mismo.')).toBeVisible();
      await page.goto('/portal/tablon/a1');
      await expect(page.getByText(/no va dirigido a ti/)).toBeVisible();
      await sinErroresAccesibilidad(page);
    });
  });
}
