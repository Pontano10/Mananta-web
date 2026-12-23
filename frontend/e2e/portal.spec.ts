import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Portal del hermano (S20), con la API simulada: el hermano ve sus datos y pide un cambio, Secretaría
 * lo aplica y el hermano ve el dato nuevo. Quien no tiene ficha vinculada ve el aviso. Datos inventados.
 */

const ENTIDAD = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };
const YO = { id: 'h1', numero: 7, nombre: 'Ana', apellido1: 'Pérez', apellido2: null };
const HIJA = { id: 'h2', numero: 8, nombre: 'Lucía', apellido1: 'Pérez', apellido2: 'Gil' };

interface Estado {
  quien: 'hermano' | 'secretaria' | 'sin-ficha';
  telefono: string | null;
  solicitud: Record<string, unknown> | null;
}

async function simularApi(page: Page, estado: Estado) {
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: {
          id: 'u1',
          nombre: estado.quien === 'secretaria' ? 'Sara' : 'Ana',
          correo: 'x@example.test',
        },
        superAdmin: false,
        entidadActiva: ENTIDAD,
        entidades: [ENTIDAD],
        permisos: estado.quien === 'secretaria' ? ['CENSO:EDITAR'] : [],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/portal/inicio', (ruta) =>
    ruta.fulfill({
      json:
        estado.quien === 'sin-ficha'
          ? { ficha: null, pagador: null, dependientes: [], solicitud: null }
          : { ficha: YO, pagador: null, dependientes: [HIJA], solicitud: estado.solicitud },
    }),
  );
  await page.route('**/api/portal/mis-datos', (ruta) =>
    ruta.fulfill({
      json: {
        ...YO,
        dniFinal: '678Z',
        fechaNacimiento: '1980-02-03',
        fechaAlta: '2000-01-01',
        antiguedad: { desde: '2000-01-01', anios: 26, meses: 11 },
        categoria: 'Adulto',
        email: 'ana@example.test',
        telefono: estado.telefono,
        direccion: 'Calle Mayor 1',
        codigoPostal: '14500',
        localidad: 'Puente Genil',
        provincia: 'Córdoba',
        ibanFinal: '1332',
        mandatoVigente: true,
        pagador: null,
      },
    }),
  );
  await page.route('**/api/portal/mis-datos/exportacion', (ruta) =>
    ruta.fulfill({
      body: JSON.stringify({ formato: 'mananta-datos-hermano/1' }),
      contentType: 'application/json',
      headers: { 'Content-Disposition': 'attachment; filename="mis-datos-2026-12-23.json"' },
    }),
  );
  await page.route('**/api/entidad/privacidad/clausula', (ruta) =>
    ruta.fulfill({
      json: {
        responsable: ENTIDAD.nombre,
        cif: 'G00000000',
        domicilio: 'Calle Mayor 1, 14500, Puente Genil',
        contacto: 'secretaria@example.test',
        tipo: 'CORPORACION',
        modulosOpcionales: [],
        encargado: 'Mananta',
        contactoEncargado: null,
      },
    }),
  );
  await page.route('**/api/portal/familia/h2', (ruta) =>
    ruta.fulfill({
      json: {
        ...HIJA,
        fechaNacimiento: '2012-05-01',
        fechaAlta: '2012-06-01',
        antiguedad: { desde: '2012-06-01', anios: 14, meses: 6 },
        categoria: 'Menor',
      },
    }),
  );
  await page.route('**/api/portal/solicitud', async (ruta) => {
    if (ruta.request().method() === 'POST') {
      const cuerpo = ruta.request().postDataJSON();
      // Solo lo que cambia: el resto de datos no viaja.
      expect(cuerpo).toEqual({
        telefono: '611 222 333',
        comentario: 'Mi segundo apellido es Ruiz',
      });
      estado.solicitud = {
        id: 's1',
        estado: 'PENDIENTE',
        campos: ['telefono'],
        comentario: cuerpo.comentario,
        creadaEn: '2026-12-15T10:00:00Z',
        resueltaEn: null,
        motivoRechazo: null,
        propuesto: cuerpo.telefono,
      };
      await ruta.fulfill({ status: 201, json: estado.solicitud });
      return;
    }
    await (estado.solicitud
      ? ruta.fulfill({ json: estado.solicitud })
      : ruta.fulfill({ status: 204 }));
  });
  await page.route('**/api/censo/solicitudes**', async (ruta) => {
    const url = new URL(ruta.request().url());
    const s = estado.solicitud!;
    const detalle = {
      id: 's1',
      hermano: { ...YO, estado: 'ACTIVO' },
      estado: s['estado'],
      cambios: [{ campo: 'telefono', actual: estado.telefono, propuesto: s['propuesto'] }],
      comentario: s['comentario'],
      creadaEn: s['creadaEn'],
      resueltaEn: s['resueltaEn'],
      motivoRechazo: null,
    };
    if (url.pathname.endsWith('/aplicar')) {
      estado.telefono = s['propuesto'] as string;
      s['estado'] = 'APLICADA';
      s['resueltaEn'] = '2026-12-15T11:00:00Z';
      await ruta.fulfill({ json: { ...detalle, estado: 'APLICADA', resueltaEn: s['resueltaEn'] } });
    } else if (url.pathname.endsWith('/s1')) {
      await ruta.fulfill({ json: detalle });
    } else if (url.pathname.endsWith('/pendientes')) {
      await ruta.fulfill({ json: { pendientes: s['estado'] === 'PENDIENTE' ? 1 : 0 } });
    } else {
      await ruta.fulfill({
        json: {
          elementos: [
            {
              id: 's1',
              hermano: detalle.hermano,
              estado: s['estado'],
              campos: ['telefono'],
              conComentario: true,
              creadaEn: s['creadaEn'],
              resueltaEn: s['resueltaEn'],
            },
          ],
          pagina: 0,
          tamano: 50,
          total: 1,
        },
      });
    }
  });
  await page.route('**/api/censo/hermanos**', (ruta) =>
    ruta.fulfill({ json: { elementos: [], pagina: 0, tamano: 50, total: 0 } }),
  );
  await page.route('**/api/censo/categorias**', (ruta) => ruta.fulfill({ json: [] }));
}

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
}

for (const [nombre, tamano] of [
  ['móvil', { width: 360, height: 740 }],
  ['escritorio', { width: 1440, height: 900 }],
] as const) {
  test.describe(`Portal del hermano (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('descarga sus datos y lee cómo se tratan', async ({ page }) => {
      await simularApi(page, { quien: 'hermano', telefono: null, solicitud: null });
      await page.goto('/portal/mis-datos');
      await expect(page.getByRole('heading', { name: 'Protección de datos' })).toBeVisible();
      const descarga = page.waitForEvent('download');
      await page.getByRole('button', { name: 'Descargar mis datos' }).click();
      expect((await descarga).suggestedFilename()).toBe('mis-datos-2026-12-23.json');

      await page.getByRole('link', { name: 'Cómo se tratan mis datos' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Protección de datos' }),
      ).toBeVisible();
      await expect(
        page.getByText('El responsable de tus datos es Corporación de prueba.'),
      ).toBeVisible();
      await expect(page.getByText('secretaria@example.test')).toBeVisible();
      await expect(page.getByText(/creencias religiosas/)).toHaveCount(0);
      await sinErroresAccesibilidad(page);
    });

    test('ve sus datos, pide un cambio y Secretaría lo aplica', async ({ page }) => {
      const estado: Estado = { quien: 'hermano', telefono: '600 000 000', solicitud: null };
      await simularApi(page, estado);

      await page.goto('/portal');
      await expect(page.getByRole('heading', { level: 1, name: 'Mi portal' })).toBeVisible();
      await expect(page.getByText('Hola, Ana.')).toBeVisible();
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: 'Lucía Pérez Gil' }).click();
      await expect(page.getByRole('heading', { level: 1, name: 'Lucía Pérez Gil' })).toBeVisible();
      await expect(page.getByText('Menor')).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('link', { name: 'Volver a mi portal' }).click();

      await page.getByRole('link', { name: 'Ver mis datos' }).click();
      await expect(page.getByRole('heading', { level: 1, name: 'Mis datos' })).toBeVisible();
      await expect(page.getByText('Termina en 678Z')).toBeVisible();
      await expect(page.getByText('600 000 000')).toBeVisible();
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: 'Pedir un cambio' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Pedir un cambio de mis datos' }),
      ).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('textbox', { name: 'Teléfono' }).fill('611 222 333');
      await page
        .getByRole('textbox', { name: 'Comentario para Secretaría (opcional)' })
        .fill('Mi segundo apellido es Ruiz');
      await page.getByRole('button', { name: 'Enviar a Secretaría' }).click();
      await expect(page.getByText(/Solicitud enviada\. Te avisaremos/)).toBeVisible();
      await expect(page.getByRole('button', { name: 'Anular la solicitud' })).toBeVisible();

      // Secretaría la aplica.
      estado.quien = 'secretaria';
      await page.goto('/gestion/censo');
      await page.getByRole('link', { name: /Hay 1 solicitudes de cambio/ }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Solicitudes de cambio de datos' }),
      ).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('link', { name: /Pérez, Ana/ }).click();
      await expect(page.getByRole('cell', { name: '611 222 333' })).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Aplicar los cambios' }).click();
      await page.getByRole('button', { name: 'Sí, aplicar' }).click();
      await expect(
        page.getByText('Cambios aplicados en la ficha.', { exact: false }),
      ).toBeVisible();

      // El hermano ve el dato nuevo.
      estado.quien = 'hermano';
      await page.goto('/portal/mis-datos');
      await expect(page.getByText('611 222 333')).toBeVisible();
    });

    test('sin ficha vinculada ve el aviso', async ({ page }) => {
      await simularApi(page, { quien: 'sin-ficha', telefono: null, solicitud: null });
      await page.goto('/portal');
      await expect(page.getByText(/no está unido a tu ficha de hermano/)).toBeVisible();
      await sinErroresAccesibilidad(page);
    });
  });
}
