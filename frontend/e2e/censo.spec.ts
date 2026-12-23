import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Censo de hermanos (S15), con la API simulada: alta de una ficha con el número propuesto, edición
 * sin volver a enviar el IBAN, búsqueda y «dar acceso» desde la ficha. Altas, bajas, antigüedad y
 * renumeración (S16). Categorías de cuota, pagador y mandato SEPA (S17). Importación desde un fichero
 * y exportación a Excel (S18). Filtros avanzados, listado PDF y etiquetas (S19). En móvil y en
 * escritorio, sin
 * errores de accesibilidad. Datos inventados.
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
  categoria: Record<string, unknown> | null;
  pagador: Referencia | null;
  dependientes: Referencia[];
  mandato: Record<string, unknown> | null;
  avisosCobro: string[];
}

interface Referencia {
  id: string;
  numero: number;
  nombre: string;
  apellido1: string;
  apellido2: string | null;
  estado: string;
}

const referencia = (f: Ficha): Referencia => ({
  id: f.id,
  numero: f.numero,
  nombre: f.nombre,
  apellido1: f.apellido1,
  apellido2: f.apellido2,
  estado: f.estado,
});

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
  const categorias = [
    { id: 'c-adulto', nombre: 'Adulto', activa: true, porDefecto: true, hermanos: 1 },
    { id: 'c-menor', nombre: 'Menor', activa: true, porDefecto: false, hermanos: 0 },
    { id: 'c-jubilado', nombre: 'Jubilado', activa: true, porDefecto: false, hermanos: 0 },
  ];
  const mandatos: Record<string, Record<string, unknown>[]> = {};
  /** Recalcula pagador, dependientes, mandato y avisos como lo haría el servidor. */
  const completar = (f: Ficha): Ficha => {
    const pagadorId = (f as unknown as { pagadorId?: string | null }).pagadorId;
    const pagador = fichas.find((x) => x.id === pagadorId);
    f.pagador = pagador ? referencia(pagador) : null;
    f.dependientes = fichas
      .filter((x) => (x as unknown as { pagadorId?: string }).pagadorId === f.id)
      .map(referencia);
    f.mandato = (mandatos[f.id] ?? []).find((m) => m['estado'] === 'VIGENTE') ?? null;
    f.avisosCobro = !f.pagador && f.ibanFinal && !f.mandato ? ['CUENTA_SIN_MANDATO'] : [];
    return f;
  };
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
      categoria: { id: 'c-adulto', nombre: 'Adulto', activa: true, porDefecto: true, hermanos: 0 },
      pagador: null,
      dependientes: [],
      mandato: null,
      avisosCobro: [],
      supresion: null,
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
        permisos: ['CENSO:EDITAR', 'ACCESOS:EDITAR', 'CONFIGURACION:EDITAR'],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/censo/categorias**', async (ruta) => {
    const peticion = ruta.request();
    if (peticion.method() === 'POST') {
      llamadas.push({
        metodo: 'POST',
        ruta: '/api/censo/categorias',
        cuerpo: peticion.postDataJSON(),
      });
      const nueva = {
        id: `c-${categorias.length}`,
        nombre: peticion.postDataJSON().nombre,
        activa: true,
        porDefecto: false,
        hermanos: 0,
      };
      categorias.push(nueva);
      await ruta.fulfill({ status: 201, json: nueva });
      return;
    }
    await ruta.fulfill({ json: categorias });
  });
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
    if (metodo === 'GET' && partes[6] === 'referencia-sugerida') {
      const f = fichas.find((x) => x.id === id)!;
      await ruta.fulfill({ json: { referencia: `H${String(f.numero).padStart(6, '0')}-01` } });
      return;
    }
    if (metodo === 'GET' && partes[5] === 'supresion') {
      await ruta.fulfill({
        json: { posible: true, impedimentos: [], conservarHasta: '2032-12-31' },
      });
      return;
    }
    if (metodo === 'GET' && partes[5] === 'datos-personales') {
      await ruta.fulfill({
        body: JSON.stringify({ formato: 'mananta-datos-hermano/1' }),
        contentType: 'application/json',
        headers: {
          'Content-Disposition': 'attachment; filename="datos-hermano-2-2026-12-23.json"',
        },
      });
      return;
    }
    if (metodo === 'GET' && partes[5] === 'mandatos') {
      await ruta.fulfill({ json: mandatos[id] ?? [] });
      return;
    }
    if (metodo === 'GET') {
      await ruta.fulfill({ json: completar(fichas.find((f) => f.id === id)!) });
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
      await ruta.fulfill({ status: 201, json: completar(nueva) });
      return;
    }
    const ficha = fichas.find((f) => f.id === id)!;
    if (metodo === 'PUT' && partes.length === 5) {
      Object.assign(ficha, cuerpo, {
        ibanFinal: cuerpo.iban ? cuerpo.iban.slice(-4) : ficha.ibanFinal,
      });
      await ruta.fulfill({ json: completar(ficha) });
      return;
    }
    if (metodo === 'POST' && partes[5] === 'mandatos') {
      const mandato = {
        id: `m-${id}`,
        referencia: cuerpo.referencia,
        fechaFirma: cuerpo.fechaFirma,
        tipo: 'CORE',
        estado: 'VIGENTE',
        fechaUltimoCobro: null,
        fechaCancelacion: null,
        motivoCancelacion: null,
        observacion: cuerpo.observacion,
        editable: true,
      };
      mandatos[id] = [mandato];
      await ruta.fulfill({ status: 201, json: mandato });
      return;
    }
    if (metodo === 'POST' && partes[5] === 'supresion') {
      Object.assign(ficha, {
        dni: null,
        email: null,
        telefono: null,
        direccion: null,
        ibanFinal: null,
        observaciones: null,
        supresion: {
          suprimidoEl: '2026-12-23T10:00:00Z',
          conservarHasta: '2032-12-31',
          anonimizadoEl: null,
        },
      });
      await ruta.fulfill({ json: completar(ficha) });
      return;
    }
    if (metodo === 'POST' && partes[5] === 'baja') {
      ficha.estado = 'BAJA';
      ficha.fechaBaja = cuerpo.fecha;
      ficha.motivoBaja = cuerpo.motivo;
      ficha.acceso = SIN_ACCESO;
      // Quienes dependían de él vuelven a pagarse sus cuotas y su mandato se cancela (S17).
      for (const d of fichas) {
        const dep = d as unknown as { pagadorId?: string | null };
        if (dep.pagadorId === ficha.id) dep.pagadorId = null;
      }
      for (const m of mandatos[ficha.id] ?? []) m['estado'] = 'CANCELADO';
      Object.assign(ficha.periodos[ficha.periodos.length - 1], {
        fechaBaja: cuerpo.fecha,
        motivoBaja: cuerpo.motivo,
        observacionBaja: cuerpo.observacion,
      });
      await ruta.fulfill({ json: completar(ficha) });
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

    test('descargar y suprimir los datos de un hermano de baja', async ({ page }) => {
      const llamadas = await simularApi(page);
      await page.goto('/gestion/censo/nuevo');
      await page.getByRole('textbox', { name: 'Nombre', exact: true }).fill('Luis');
      await page.getByRole('textbox', { name: 'Primer apellido' }).fill('García');
      await page.getByRole('button', { name: 'Dar de alta' }).click();
      await expect(page.getByRole('heading', { name: 'Protección de datos' })).toBeVisible();
      await expect(page.getByRole('button', { name: 'Suprimir sus datos…' })).toHaveCount(0);

      const descarga = page.waitForEvent('download');
      await page.getByRole('button', { name: 'Descargar sus datos' }).click();
      expect((await descarga).suggestedFilename()).toBe('datos-hermano-2-2026-12-23.json');
      await expect(page.getByText(/Fichero descargado/)).toBeVisible();

      await page.getByRole('button', { name: 'Dar de baja' }).click();
      await page.getByRole('combobox', { name: 'Motivo de la baja' }).click();
      await page.getByRole('option', { name: 'Voluntaria' }).click();
      await page.getByRole('button', { name: 'Confirmar la baja' }).click();
      await expect(page.getByText('Baja registrada.')).toBeVisible();

      await page.getByRole('button', { name: 'Suprimir sus datos…' }).click();
      await expect(page.getByText('Esto no se puede deshacer.')).toBeVisible();
      await expect(page.getByText(/hasta el 31\/12\/2032/)).toBeVisible();
      await sinErroresAccesibilidad(page);
      await page.getByRole('spinbutton', { name: /Escribe su número de hermano \(2\)/ }).fill('2');
      await page.getByRole('button', { name: 'Suprimir sus datos', exact: true }).click();
      await expect(page.getByText('Datos suprimidos.')).toBeVisible();
      await expect(page.getByText(/se conserva bloqueado hasta el 31\/12\/2032/)).toBeVisible();
      await expect(page.getByRole('button', { name: 'Guardar cambios' })).toHaveCount(0);
      await sinErroresAccesibilidad(page);

      expect(llamadas.map((l) => `${l.metodo} ${l.ruta}`)).toContain(
        'POST /api/censo/hermanos/h-nueva/supresion',
      );
      expect(llamadas.at(-1)!.cuerpo).toEqual({ numero: 2 });
    });

    test('categorías de cuota, pagador y mandato SEPA', async ({ page }) => {
      const llamadas = await simularApi(page);
      await page.goto('/gestion/censo');

      // Categorías: las iniciales y una nueva.
      await page.getByRole('link', { name: 'Categorías de cuota' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Categorías de cuota' }),
      ).toBeVisible();
      await expect(page.getByText('Por defecto', { exact: true })).toBeVisible();
      await page.getByRole('textbox', { name: 'Nueva categoría' }).fill('Familia');
      await page.getByRole('button', { name: 'Añadir' }).click();
      await expect(page.getByText('Familia', { exact: true })).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Alta de Luis con cuenta: avisa de que falta el mandato y se registra con la referencia propuesta.
      await page.goto('/gestion/censo/nuevo');
      await page.getByRole('textbox', { name: 'Nombre', exact: true }).fill('Luis');
      await page.getByRole('textbox', { name: 'Primer apellido' }).fill('García');
      await page.getByRole('textbox', { name: 'IBAN' }).fill('ES91 2100 0418 4502 0005 1332');
      await page.getByRole('button', { name: 'Dar de alta' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'N.º 2 · García, Luis' }),
      ).toBeVisible();
      await expect(
        page.getByText('Tiene cuenta pero no mandato SEPA vigente', { exact: false }),
      ).toBeVisible();
      await page.getByRole('button', { name: 'Registrar mandato' }).click();
      await expect(page.getByRole('textbox', { name: 'Referencia del mandato' })).toHaveValue(
        'H000002-01',
      );
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Guardar mandato' }).click();
      await expect(page.getByText('Mandato registrado.')).toBeVisible();
      await expect(
        page.getByText('Tiene cuenta pero no mandato SEPA vigente', { exact: false }),
      ).toHaveCount(0);

      // Ana pasa a tener a Luis como pagador.
      await page.goto('/gestion/censo/h-ana');
      await page
        .getByRole('searchbox', { name: 'Buscar otro hermano como pagador' })
        .fill('garcía');
      await page.getByRole('button', { name: 'Buscar', exact: true }).click();
      await page.getByRole('button', { name: 'Elegir García, Luis' }).click();
      await page.getByRole('button', { name: 'Guardar cambios' }).click();
      await expect(page.getByText('Ficha guardada.')).toBeVisible();
      await expect(page.getByText('Sus cuotas las paga el n.º 2, García, Luis.')).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Dar de baja a Luis avisa de que Ana depende de él y de que su mandato se cancela.
      await page.goto('/gestion/censo/h-nueva');
      await expect(page.getByText('Paga también las cuotas de')).toBeVisible();
      await page.getByRole('button', { name: 'Dar de baja' }).click();
      await expect(
        page.getByText('Paga las cuotas de estos hermanos', { exact: false }),
      ).toBeVisible();
      await expect(page.getByText('Su mandato SEPA quedará cancelado.')).toBeVisible();
      await sinErroresAccesibilidad(page);

      expect(llamadas.map((l) => `${l.metodo} ${l.ruta}`)).toEqual([
        'POST /api/censo/categorias',
        'POST /api/censo/hermanos',
        'POST /api/censo/hermanos/h-nueva/mandatos',
        'PUT /api/censo/hermanos/h-ana',
      ]);
      expect(llamadas[1].cuerpo).toMatchObject({ categoriaId: 'c-adulto', pagadorId: null });
      expect(llamadas[2].cuerpo).toMatchObject({ referencia: 'H000002-01' });
      expect(llamadas[3].cuerpo).toMatchObject({ pagadorId: 'h-nueva', categoriaId: 'c-adulto' });
    });
    test('importar desde un fichero con errores, corregirlo y exportar a Excel', async ({
      page,
    }) => {
      await simularApi(page);
      const envios: string[] = [];
      const informe = (conErrores: boolean) => ({
        huella: 'c'.repeat(64),
        filas: 3,
        nuevas: conErrores ? 1 : 2,
        omitidas: 1,
        conErrores: conErrores ? 1 : 0,
        errores: conErrores
          ? [{ fila: 3, columna: 'fechaNacimiento', codigo: 'formato_fecha' }]
          : [],
        vistaPrevia: [
          { fila: 2, numero: 10, nombre: 'Rosa Gil', resultado: 'NUEVA' },
          {
            fila: 3,
            numero: conErrores ? null : 11,
            nombre: 'Pedro Gil',
            resultado: conErrores ? 'ERROR' : 'NUEVA',
          },
          { fila: 4, numero: 1, nombre: 'Ana Pérez', resultado: 'YA_EN_CENSO' },
        ],
      });
      const excel = {
        status: 200,
        contentType: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
        body: 'PK',
      };
      await page.route('**/api/censo/importacion**', async (ruta) => {
        const url = new URL(ruta.request().url());
        envios.push(`${ruta.request().method()} ${url.pathname}`);
        if (url.pathname.endsWith('/plantilla')) {
          await ruta.fulfill({
            ...excel,
            headers: { 'Content-Disposition': 'attachment; filename="plantilla-censo.xlsx"' },
          });
        } else if (url.pathname.endsWith('/validacion')) {
          await ruta.fulfill({ json: informe((ruta.request().postData() ?? '').includes('MAL')) });
        } else {
          await ruta.fulfill({ json: { creados: 2, omitidos: 1 } });
        }
      });
      await page.route('**/api/censo/exportacion**', async (ruta) => {
        envios.push(`GET /api/censo/exportacion?${new URL(ruta.request().url()).searchParams}`);
        await ruta.fulfill({
          ...excel,
          headers: { 'Content-Disposition': 'attachment; filename="censo-2026-12-15.xlsx"' },
        });
      });

      await page.goto('/gestion/censo');
      await page.getByRole('link', { name: 'Importar', exact: true }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Importar hermanos' }),
      ).toBeVisible();
      const plantilla = page.waitForEvent('download');
      await page.getByRole('button', { name: 'Descargar plantilla' }).click();
      expect((await plantilla).suggestedFilename()).toBe('plantilla-censo.xlsx');

      // Con un error: se explica y no se puede importar.
      const fichero = page.getByLabel('Fichero de Excel (.xlsx) o CSV');
      await fichero.setInputFiles({
        name: 'censo.csv',
        mimeType: 'text/csv',
        buffer: Buffer.from(
          'Nombre;Primer apellido;Fecha de nacimiento\nRosa;Gil;\nPedro;Gil;MAL\n',
        ),
      });
      await expect(
        page.getByText('3 filas: 1 nuevas, 1 ya en el censo y 1 con errores.'),
      ).toBeVisible();
      await expect(
        page.getByText('La fecha no se entiende. Escríbela como dd/mm/aaaa.'),
      ).toBeVisible();
      await expect(page.getByRole('button', { name: /Importar \d+ hermanos/ })).toHaveCount(0);
      await sinErroresAccesibilidad(page);

      // Corregido: vista previa, confirmación e importación.
      await fichero.setInputFiles({
        name: 'censo.csv',
        mimeType: 'text/csv',
        buffer: Buffer.from(
          'Nombre;Primer apellido;Fecha de nacimiento\nRosa;Gil;\nPedro;Gil;01/02/2003\n',
        ),
      });
      await expect(page.getByRole('cell', { name: 'Pedro Gil' })).toBeVisible();
      await page.getByRole('button', { name: 'Importar 2 hermanos' }).click();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Sí, importar 2' }).click();
      await expect(
        page.getByText('Hecho: 2 hermanos dados de alta y 1 que ya estaban en el censo.'),
      ).toBeVisible();

      // Exportar con los filtros de la lista.
      await page.getByRole('link', { name: 'Ver el censo' }).click();
      const exportacion = page.waitForEvent('download');
      await page.getByRole('button', { name: 'Exportar a Excel' }).click();
      expect((await exportacion).suggestedFilename()).toBe('censo-2026-12-15.xlsx');
      expect(envios).toEqual([
        'GET /api/censo/importacion/plantilla',
        'POST /api/censo/importacion/validacion',
        'POST /api/censo/importacion/validacion',
        'POST /api/censo/importacion',
        'GET /api/censo/exportacion?estado=ACTIVO&orden=NUMERO',
      ]);
    });
    test('filtrar por edad y antigüedad, volver atrás y sacar Excel, listado y etiquetas', async ({
      page,
    }) => {
      await simularApi(page);
      const envios: string[] = [];
      const pdf = (nombre: string) => ({
        status: 200,
        contentType: 'application/pdf',
        body: '%PDF-1.7',
        headers: { 'Content-Disposition': `attachment; filename="${nombre}"` },
      });
      const consulta = (url: string) => {
        const u = new URL(url);
        return `${u.pathname}?${u.searchParams}`;
      };
      page.on('request', (r) => {
        if (new URL(r.url()).pathname === '/api/censo/hermanos') envios.push(consulta(r.url()));
      });
      await page.route('**/api/censo/exportacion**', async (ruta) => {
        envios.push(consulta(ruta.request().url()));
        await ruta.fulfill({
          status: 200,
          contentType: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
          body: 'PK',
          headers: { 'Content-Disposition': 'attachment; filename="censo-2026-12-15.xlsx"' },
        });
      });
      await page.route('**/api/censo/recuento**', async (ruta) => {
        const familia = new URL(ruta.request().url()).searchParams.has('porFamilia');
        await ruta.fulfill({
          json: { total: 2, sinDireccion: 1, etiquetas: familia ? 1 : 1, maximo: 5000 },
        });
      });
      await page.route('**/api/censo/listado**', async (ruta) => {
        envios.push(consulta(ruta.request().url()));
        await ruta.fulfill(pdf('listado-2026-12-15.pdf'));
      });
      await page.route('**/api/censo/etiquetas**', async (ruta) => {
        envios.push(consulta(ruta.request().url()));
        await ruta.fulfill(pdf('etiquetas-2026-12-15.pdf'));
      });

      await page.goto('/gestion/censo');
      await page.getByRole('button', { name: 'Más filtros' }).click();
      const antiguedad = page.getByRole('group', { name: 'Antigüedad (años)' });
      await antiguedad.getByLabel('Desde').fill('25');
      const edad = page.getByRole('group', { name: 'Edad (años)', exact: true });
      await edad.getByLabel('Desde').fill('65');
      await edad.getByLabel('Hasta').fill('80');
      await page.getByRole('button', { name: 'Buscar', exact: true }).click();
      await expect(page).toHaveURL(/antiguedadDesde=25/);
      await expect(page.getByText('Edad (años): de 65 a 80')).toBeVisible();
      await expect(page.getByRole('button', { name: 'Quitar el filtro de edad' })).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Ir a una ficha y volver atrás conserva los filtros.
      await page.locator('a.hermano').first().click();
      await expect(page).toHaveURL(/\/gestion\/censo\/h-/);
      await page.goBack();
      await expect(page).toHaveURL(/edadDesde=65/);
      await expect(page.getByText('Edad (años): de 65 a 80')).toBeVisible();

      const excel = page.waitForEvent('download');
      await page.getByRole('button', { name: 'Exportar a Excel' }).click();
      expect((await excel).suggestedFilename()).toBe('censo-2026-12-15.xlsx');

      await page.getByRole('link', { name: 'Listados y etiquetas' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Listados y etiquetas' }),
      ).toBeVisible();
      await expect(page.getByText('Salen 2 hermanos.')).toBeVisible();
      await expect(page.getByText('1 hermanos no tienen dirección')).toBeVisible();
      await sinErroresAccesibilidad(page);

      await page.getByLabel('Título del listado').fill('Mayores de 65');
      await page.getByRole('checkbox', { name: 'Dirección' }).check();
      const listado = page.waitForEvent('download');
      await page.getByRole('button', { name: 'Descargar listado en PDF' }).click();
      expect((await listado).suggestedFilename()).toBe('listado-2026-12-15.pdf');

      await page.getByLabel('Empezar en la etiqueta nº').fill('4');
      await page.getByRole('checkbox', { name: 'Una etiqueta por familia' }).check();
      const etiquetas = page.waitForEvent('download');
      await page.getByRole('button', { name: 'Descargar etiquetas en PDF' }).click();
      expect((await etiquetas).suggestedFilename()).toBe('etiquetas-2026-12-15.pdf');

      const filtro = 'antiguedadDesde=25&edadDesde=65&edadHasta=80';
      expect(envios).toContain(`/api/censo/hermanos?pagina=0&estado=ACTIVO&orden=NUMERO&${filtro}`);
      expect(envios).toContain(`/api/censo/exportacion?estado=ACTIVO&orden=NUMERO&${filtro}`);
      expect(envios).toContain(
        `/api/censo/listado?estado=ACTIVO&orden=NUMERO&${filtro}` +
          '&columnas=NUMERO%2CNOMBRE%2CFECHA_ALTA%2CANTIGUEDAD%2CDIRECCION&titulo=Mayores+de+65',
      );
      expect(envios).toContain(
        `/api/censo/etiquetas?estado=ACTIVO&orden=NUMERO&${filtro}&inicio=4&porFamilia=true`,
      );
    });
  });
}
