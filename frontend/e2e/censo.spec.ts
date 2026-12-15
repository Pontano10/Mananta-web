import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Censo de hermanos (S15), con la API simulada: alta de una ficha con el número propuesto, edición
 * sin volver a enviar el IBAN, búsqueda y «dar acceso» desde la ficha. Altas, bajas, antigüedad y
 * renumeración (S16). En móvil y en escritorio, sin errores de accesibilidad. Datos inventados.
 */

interface Ficha {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  dni: string | null;
  fechaNacimiento: string | null;
  sexo: string | null;
  fechaAlta: string;
  estado: string;
  email: string | null;
  telefono: string | null;
  direccion: string | null;
  codigoPostal: string | null;
  localidad: string | null;
  provincia: string | null;
  ibanFinal: string | null;
  observaciones: string | null;
  actualizado: string;
  acceso: Record<string, unknown>;
  fechaBaja: string | null;
  motivoBaja: string | null;
  antiguedad: { desde: string; anios: number; meses: number };
  periodos: Record<string, unknown>[];
}

const SIN_ACCESO = {
  estado: 'SIN_ACCESO',
  membresiaId: null,
  invitacionId: null,
  email: null,
  perfiles: [],
  caduca: null,
};

async function simularApi(page: Page) {
  const entidad = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };
  const llamadas: { metodo: string; ruta: string; cuerpo: unknown }[] = [];
  const fichas: Ficha[] = [
    {
      id: 'h-ana',
      numero: 1,
      nombre: 'Ana',
      apellido1: 'Pérez',
      apellido2: null,
      dni: null,
      fechaNacimiento: null,
      sexo: null,
      fechaAlta: '2020-01-01',
      estado: 'ACTIVO',
      email: null,
      telefono: null,
      direccion: null,
      codigoPostal: null,
      localidad: null,
      provincia: null,
      ibanFinal: null,
      observaciones: null,
      actualizado: '2026-12-15T10:00:00Z',
      acceso: SIN_ACCESO,
      fechaBaja: null,
      motivoBaja: null,
      antiguedad: { desde: '2020-01-01', anios: 6, meses: 11 },
      periodos: [
        {
          id: 'p-ana',
          fechaAlta: '2020-01-01',
          fechaBaja: null,
          motivoBaja: null,
          observacionBaja: null,
        },
      ],
    },
  ];
  const listado = (f: Ficha) => ({
    id: f.id,
    numero: f.numero,
    nombre: f.nombre,
    apellido1: f.apellido1,
    apellido2: f.apellido2,
    estado: f.estado,
    email: f.email,
    acceso: f.acceso['estado'],
    fechaBaja: f.fechaBaja,
    antiguedad: f.antiguedad,
  });
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Sara', correo: 'sara@example.test' },
        superAdmin: false,
        entidadActiva: entidad,
        entidades: [entidad],
        permisos: ['CENSO:EDITAR', 'ACCESOS:EDITAR'],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/censo/hermanos**', async (ruta) => {
    const peticion = ruta.request();
    const url = new URL(peticion.url());
    const partes = url.pathname.split('/');
    const metodo = peticion.method();
    const id = partes[4];
    if (metodo === 'GET' && url.pathname === '/api/censo/hermanos') {
      const buscar = (url.searchParams.get('buscar') ?? '').toLowerCase();
      const estado = url.searchParams.get('estado') ?? 'TODOS';
      const orden = url.searchParams.get('orden') ?? 'NUMERO';
      const elementos = fichas
        .filter((f) => !buscar || `${f.nombre} ${f.apellido1}`.toLowerCase().includes(buscar))
        .filter((f) => estado === 'TODOS' || f.estado === estado)
        .sort((a, b) =>
          orden === 'ANTIGUEDAD'
            ? a.antiguedad.desde.localeCompare(b.antiguedad.desde) || a.numero - b.numero
            : a.numero - b.numero,
        )
        .map(listado);
      await ruta.fulfill({ json: { elementos, pagina: 0, tamano: 50, total: elementos.length } });
      return;
    }
    if (metodo === 'GET' && id === 'siguiente-numero') {
      await ruta.fulfill({ json: { numero: fichas.length + 1 } });
      return;
    }
    if (metodo === 'GET') {
      await ruta.fulfill({ json: fichas.find((f) => f.id === id) });
      return;
    }
    const cuerpo = peticion.postDataJSON();
    llamadas.push({ metodo, ruta: url.pathname, cuerpo });
    if (metodo === 'POST' && url.pathname === '/api/censo/hermanos') {
      const nueva: Ficha = {
        ...fichas[0],
        ...cuerpo,
        id: 'h-nueva',
        fechaAlta: cuerpo.fechaAlta ?? '2026-12-15',
        antiguedad: { desde: cuerpo.fechaAlta ?? '2026-12-15', anios: 0, meses: 0 },
        periodos: [
          {
            id: 'p-nueva',
            fechaAlta: cuerpo.fechaAlta ?? '2026-12-15',
            fechaBaja: null,
            motivoBaja: null,
            observacionBaja: null,
          },
        ],
        ibanFinal: cuerpo.iban ? cuerpo.iban.replace(/\s/g, '').slice(-4) : null,
        acceso: SIN_ACCESO,
      };
      fichas.push(nueva);
      await ruta.fulfill({ status: 201, json: nueva });
      return;
    }
    const ficha = fichas.find((f) => f.id === id)!;
    if (metodo === 'PUT' && partes.length === 5) {
      Object.assign(ficha, cuerpo, {
        ibanFinal: cuerpo.iban ? cuerpo.iban.slice(-4) : ficha.ibanFinal,
      });
      await ruta.fulfill({ json: ficha });
      return;
    }
    if (metodo === 'POST' && partes[5] === 'baja') {
      ficha.estado = 'BAJA';
      ficha.fechaBaja = cuerpo.fecha;
      ficha.motivoBaja = cuerpo.motivo;
      ficha.acceso = SIN_ACCESO;
      Object.assign(ficha.periodos[ficha.periodos.length - 1], {
        fechaBaja: cuerpo.fecha,
        motivoBaja: cuerpo.motivo,
        observacionBaja: cuerpo.observacion,
      });
      await ruta.fulfill({ json: ficha });
      return;
    }
    if (metodo === 'POST' && partes[5] === 'reingreso') {
      ficha.estado = 'ACTIVO';
      ficha.fechaBaja = null;
      ficha.motivoBaja = null;
      ficha.fechaAlta = cuerpo.fecha;
      ficha.antiguedad = { desde: cuerpo.fecha, anios: 0, meses: 0 };
      ficha.periodos.push({
        id: `p-${ficha.periodos.length}`,
        fechaAlta: cuerpo.fecha,
        fechaBaja: null,
        motivoBaja: null,
        observacionBaja: null,
      });
      await ruta.fulfill({ json: ficha });
      return;
    }
    if (metodo === 'POST' && partes[5] === 'acceso') {
      ficha.acceso = {
        ...SIN_ACCESO,
        estado: 'INVITACION_PENDIENTE',
        email: ficha.email,
        perfiles: ['HERMANO'],
        caduca: '2026-12-22T10:00:00Z',
      };
      await ruta.fulfill({ status: 201, json: { id: 'i1', envio: 'ENVIADA' } });
    }
  });
  await page.route('**/api/censo/renumeracion', async (ruta) => {
    const peticion = ruta.request();
    const activos = fichas
      .filter((f) => f.estado === 'ACTIVO')
      .sort((a, b) => a.antiguedad.desde.localeCompare(b.antiguedad.desde) || a.numero - b.numero);
    const orden = [...activos, ...fichas.filter((f) => f.estado === 'BAJA')];
    const cambios = orden
      .map((f, i) => ({
        id: f.id,
        nombre: f.nombre,
        apellido1: f.apellido1,
        apellido2: f.apellido2,
        estado: f.estado,
        numeroActual: f.numero,
        numeroNuevo: i + 1,
      }))
      .filter((c) => c.numeroActual !== c.numeroNuevo);
    if (peticion.method() === 'POST') {
      llamadas.push({
        metodo: 'POST',
        ruta: '/api/censo/renumeracion',
        cuerpo: peticion.postDataJSON(),
      });
      orden.forEach((f, i) => (f.numero = i + 1));
      await ruta.fulfill({ json: { huella: 'f'.repeat(64), total: fichas.length, cambios: [] } });
      return;
    }
    await ruta.fulfill({ json: { huella: 'f'.repeat(64), total: fichas.length, cambios } });
  });
  return llamadas;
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
  test.describe(`Censo (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('alta, edición, búsqueda y dar acceso desde la ficha', async ({ page }) => {
      const llamadas = await simularApi(page);
      await page.goto('/gestion/censo');

      await expect(
        page.getByRole('heading', { level: 1, name: 'Censo de hermanos' }),
      ).toBeVisible();
      await expect(page.getByText('Pérez, Ana')).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Alta con el número propuesto.
      await page.getByRole('link', { name: 'Nueva ficha' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Nueva ficha de hermano' }),
      ).toBeVisible();
      await expect(page.getByRole('spinbutton', { name: 'Número de hermano' })).toHaveValue('2');
      await page.getByRole('textbox', { name: 'Nombre', exact: true }).fill('Luis');
      await page.getByRole('textbox', { name: 'Primer apellido' }).fill('García');
      await page.getByRole('textbox', { name: 'DNI o NIE' }).fill('12345678A');
      await page.getByRole('button', { name: 'Dar de alta' }).click();
      await expect(page.getByText('El DNI o NIE no es válido: revisa la letra.')).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('textbox', { name: 'DNI o NIE' }).fill('12345678Z');
      await page.getByRole('textbox', { name: 'Correo electrónico' }).fill('luis@example.test');
      await page.getByRole('textbox', { name: 'IBAN' }).fill('ES91 2100 0418 4502 0005 1332');
      await page.getByRole('button', { name: 'Dar de alta' }).click();

      // Se abre la ficha creada, con el IBAN enmascarado.
      await expect(
        page.getByRole('heading', { level: 1, name: 'N.º 2 · García, Luis' }),
      ).toBeVisible();
      await expect(page.getByText('Cuenta guardada terminada en 1332.')).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Edición sin volver a enviar el IBAN.
      await page.getByRole('textbox', { name: 'Teléfono' }).fill('600 111 222');
      await page.getByRole('button', { name: 'Guardar cambios' }).click();
      await expect(page.getByText('Ficha guardada.')).toBeVisible();

      // Dar acceso con el correo de la ficha.
      await page.getByRole('button', { name: 'Invitar con su correo' }).click();
      await expect(
        page.getByText('Invitación enviada. Cuando entre', { exact: false }),
      ).toBeVisible();
      await expect(page.getByText('Invitación enviada', { exact: true })).toBeVisible();

      // Búsqueda en el censo.
      await page.getByRole('link', { name: 'Volver al censo' }).click();
      await page.getByRole('searchbox', { name: 'Buscar' }).fill('garcía');
      await page.getByRole('button', { name: 'Buscar', exact: true }).click();
      await expect(page.getByText('García, Luis')).toBeVisible();
      await expect(page.getByText('Pérez, Ana')).toHaveCount(0);

      expect(llamadas.map((l) => `${l.metodo} ${l.ruta}`)).toEqual([
        'POST /api/censo/hermanos',
        'PUT /api/censo/hermanos/h-nueva',
        'POST /api/censo/hermanos/h-nueva/acceso',
      ]);
      expect(llamadas[0].cuerpo).toMatchObject({
        numero: 2,
        nombre: 'Luis',
        dni: '12345678Z',
        iban: 'ES91 2100 0418 4502 0005 1332',
      });
      expect(llamadas[1].cuerpo).toMatchObject({
        telefono: '600 111 222',
        iban: null,
        quitarIban: false,
      });
    });

    test('baja, reingreso, orden por antigüedad y renumeración', async ({ page }) => {
      const llamadas = await simularApi(page);
      // Luis entró antes que Ana, pero tiene un número mayor.
      await page.goto('/gestion/censo/nuevo');
      await page.getByRole('textbox', { name: 'Nombre', exact: true }).fill('Luis');
      await page.getByRole('textbox', { name: 'Primer apellido' }).fill('García');
      await page.getByLabel('Fecha de alta').fill('1990-05-01');
      await page.getByRole('button', { name: 'Dar de alta' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'N.º 2 · García, Luis' }),
      ).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Altas, bajas y antigüedad' })).toBeVisible();

      // Baja con su motivo y su aviso.
      await page.getByRole('button', { name: 'Dar de baja' }).click();
      await expect(page.getByText('Si tiene acceso a la aplicación, se le retirará')).toBeVisible();
      await page.getByRole('combobox', { name: 'Motivo de la baja' }).click();
      await page.getByRole('option', { name: 'Impago' }).click();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Confirmar la baja' }).click();
      await expect(page.getByText('Baja registrada.')).toBeVisible();
      await expect(page.getByText('De baja', { exact: true })).toBeVisible();

      // El censo muestra por defecto solo los activos.
      await page.getByRole('link', { name: 'Volver al censo' }).click();
      await expect(page.getByText('Pérez, Ana')).toBeVisible();
      await expect(page.getByText('García, Luis')).toHaveCount(0);

      // Reingreso desde la ficha.
      await page.getByRole('combobox', { name: 'Mostrar' }).click();
      await page.getByRole('option', { name: 'De baja' }).click();
      await page.getByText('García, Luis').click();
      await page.getByRole('button', { name: 'Reingreso' }).click();
      await page.getByLabel('Fecha de reingreso').fill('2000-01-01');
      await page.getByRole('button', { name: 'Confirmar el reingreso' }).click();
      await expect(page.getByText('Reingreso registrado.', { exact: false })).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Por antigüedad, Luis va primero; la renumeración lo pone el 1.
      await page.getByRole('link', { name: 'Volver al censo' }).click();
      await page.getByRole('combobox', { name: 'Ordenar por' }).click();
      await page.getByRole('option', { name: 'Antigüedad' }).click();
      await expect(page.locator('a.hermano').first()).toContainText('García, Luis');
      await page.getByRole('link', { name: 'Renumerar' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Renumerar por antigüedad' }),
      ).toBeVisible();
      await expect(page.getByRole('row', { name: /García, Luis/ })).toContainText('1');
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Renumerar' }).click();
      await page.getByRole('button', { name: 'Sí, renumerar' }).click();
      await expect(page.getByText('Censo renumerado: han cambiado 2 números.')).toBeVisible();

      expect(llamadas.map((l) => `${l.metodo} ${l.ruta}`)).toEqual([
        'POST /api/censo/hermanos',
        'POST /api/censo/hermanos/h-nueva/baja',
        'POST /api/censo/hermanos/h-nueva/reingreso',
        'POST /api/censo/renumeracion',
      ]);
      expect(llamadas[1].cuerpo).toMatchObject({ motivo: 'IMPAGO' });
      expect(llamadas[2].cuerpo).toEqual({ fecha: '2000-01-01' });
    });
  });
}
