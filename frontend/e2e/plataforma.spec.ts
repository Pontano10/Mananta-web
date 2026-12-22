import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/** Flujo del SuperAdmin en la plataforma de entidades (S08), con la API simulada. */

const YO = {
  usuario: { id: 'u1', nombre: 'Sofía', correo: 'sofia@example.test' },
  superAdmin: true,
  entidadActiva: null,
  entidades: [],
  permisos: [],
};

const FICHA = {
  entidad: {
    id: 'e9',
    tipo: 'COFRADIA',
    slug: 'cofradia-de-la-humildad',
    estado: 'PRUEBA',
    motivoEstado: null,
    finPrueba: null,
    logoFicheroId: null,
    datos: {
      nombre: 'Cofradía de la Humildad',
      cif: 'G12345674',
      direccion: null,
      localidad: 'Puente Genil',
      provincia: 'Córdoba',
      codigoPostal: '14500',
      telefono: null,
      emailContacto: null,
      colorPrimario: '#1F4E79',
      colorSecundario: null,
      iban: null,
      acreedorSepa: null,
      inicioEjercicioMes: 1,
      inicioEjercicioDia: 1,
    },
    creado: '2026-12-14T10:00:00Z',
    actualizado: '2026-12-14T10:00:00Z',
  },
  perfiles: [
    { id: 'p1', codigo: 'ADMINISTRADOR', nombre: 'Administrador', tipo: 'BASE', editable: false },
    { id: 'p2', codigo: 'PRESIDENCIA', nombre: 'Cofrade Mayor', tipo: 'BASE', editable: false },
    { id: 'p3', codigo: 'PRIOSTE', nombre: 'Prioste', tipo: 'CARGO', editable: true },
  ],
};

async function sinErroresAccesibilidad(page: Page) {
  const resultado = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze();
  expect(resultado.violations.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
}

async function sinDesplazamientoHorizontal(page: Page) {
  const anchos = await page.evaluate(() => ({
    contenido: document.documentElement.scrollWidth,
    ventana: window.innerWidth,
  }));
  expect(anchos.contenido).toBeLessThanOrEqual(anchos.ventana);
}

async function simularApi(page: Page) {
  let creada = false;
  await page.route('**/api/yo', (ruta) => ruta.fulfill({ json: YO }));
  await page.route('**/api/plataforma/entidades?*', (ruta) =>
    ruta.fulfill({
      json: {
        elementos: creada
          ? [
              {
                id: 'e9',
                tipo: 'COFRADIA',
                nombre: 'Cofradía de la Humildad',
                localidad: 'Puente Genil',
                estado: 'PRUEBA',
                finPrueba: null,
                creado: '2026-12-14T10:00:00Z',
              },
            ]
          : [],
        pagina: 0,
        tamano: 20,
        total: creada ? 1 : 0,
      },
    }),
  );
  await page.route('**/api/plataforma/entidades', async (ruta) => {
    expect(ruta.request().method()).toBe('POST');
    expect(ruta.request().postDataJSON()).toMatchObject({
      tipo: 'COFRADIA',
      datos: { nombre: 'Cofradía de la Humildad', cif: 'G12345674', colorPrimario: '#1F4E79' },
    });
    creada = true;
    await ruta.fulfill({ status: 201, json: FICHA });
  });
  await page.route('**/api/plataforma/entidades/e9', (ruta) => ruta.fulfill({ json: FICHA }));
  await simularPlanes(page);
  await simularCobros(page);
  const invitaciones: object[] = [];
  await page.route('**/api/plataforma/entidades/e9/invitaciones', async (ruta) => {
    if (ruta.request().method() === 'POST') {
      expect(ruta.request().postDataJSON()).toEqual({
        email: 'ana.admin@example.test',
        nombre: 'Ana Administradora',
      });
      const invitacion = {
        id: 'i1',
        email: 'ana.admin@example.test',
        nombre: 'Ana Administradora',
        perfiles: ['ADMINISTRADOR'],
        estado: 'PENDIENTE',
        envio: 'ENVIADA',
        error: null,
        creado: '2026-12-14T10:00:00Z',
        enviado: '2026-12-14T10:00:01Z',
        caduca: '2027-01-13T10:00:00Z',
        aceptado: null,
      };
      invitaciones.push(invitacion);
      await ruta.fulfill({ status: 201, json: invitacion });
      return;
    }
    await ruta.fulfill({ json: invitaciones });
  });
}

/** Planes, configuración de la prueba, resumen y suscripción de la entidad e9 (S38). */
async function simularPlanes(page: Page) {
  const planes: object[] = [];
  const tramos = [
    { hastaHermanos: 50, importe: 15 },
    { hastaHermanos: null, importe: 25 },
  ];
  let planEntidad: string | null = null;
  const suscripcion = () => ({
    entidadId: 'e9',
    estado: 'PRUEBA',
    finPrueba: '2027-01-20',
    activaDesde: null,
    tramos: planEntidad ? tramos : [],
    cuota: planEntidad
      ? { planId: 'p1', planNombre: 'Plan general', hermanosActivos: 12, tramo: 1, importe: 15 }
      : { planId: null, planNombre: null, hermanosActivos: 12, tramo: null, importe: null },
  });
  await page.route('**/api/plataforma/planes', async (ruta) => {
    if (ruta.request().method() === 'POST') {
      expect(ruta.request().postDataJSON()).toEqual({
        nombre: 'Plan general',
        descripcion: null,
        tramos,
      });
      const plan = {
        id: 'p1',
        nombre: 'Plan general',
        descripcion: null,
        tramos,
        entidades: 0,
        porDefecto: false,
      };
      planes.push(plan);
      await ruta.fulfill({ status: 201, json: plan });
      return;
    }
    await ruta.fulfill({ json: planes });
  });
  await page.route('**/api/plataforma/suscripcion/configuracion', (ruta) =>
    ruta.fulfill({ json: { diasPrueba: 30, planPorDefectoId: null } }),
  );
  await page.route('**/api/plataforma/suscripciones', (ruta) =>
    ruta.fulfill({
      json: {
        entidades: [
          {
            id: 'e9',
            nombre: 'Cofradía de la Humildad',
            tipo: 'COFRADIA',
            estado: 'PRUEBA',
            cuota: suscripcion().cuota,
          },
        ],
        totalMensual: 0,
        totalEnPrueba: planEntidad ? 15 : 0,
      },
    }),
  );
  await page.route('**/api/plataforma/entidades/e9/suscripcion', async (ruta) => {
    if (ruta.request().method() === 'PUT') {
      planEntidad = (ruta.request().postDataJSON() as { planId: string | null }).planId;
    }
    await ruta.fulfill({ json: suscripcion() });
  });
}

/** Acreedor, mandato de e9, remesa de enero y cuotas (S39). */
async function simularCobros(page: Page) {
  let acreedor = {
    nombre: null as string | null,
    ibanFinal: null as string | null,
    identificador: null as string | null,
    completo: false,
  };
  let estadoRemesa = 'GENERADA';
  const mandato = {
    id: 'm1',
    referencia: 'MNT-COFRADIA-DE-LA-HUMILDA-01',
    titular: 'Cofradia de la Humildad',
    ibanFinal: '6789',
    fechaFirma: '2026-12-01',
    estado: 'VIGENTE',
    fechaUltimoCobro: null,
    caducado: false,
    motivoCancelacion: null,
    creado: '2026-12-21T10:00:00Z',
  };
  let vigente: object | null = null;
  const remesa = () => ({
    remesa: {
      id: 'r1',
      referencia: 'MAN-2027-0001',
      mes: '2027-01',
      fechaCobro: '2027-01-05',
      estado: estadoRemesa,
      adeudos: 1,
      cuotas: 1,
      total: 25,
      devueltos: 0,
      importeDevuelto: 0,
      creado: '2026-12-28T10:00:00Z',
    },
    descargada: null,
    cargada: null,
    anulada: null,
    motivoAnulacion: null,
    adeudos: [
      {
        id: 'ad1',
        entidadId: 'e9',
        titular: 'Cofradia de la Humildad',
        secuencia: 'FRST',
        mandatoReferencia: mandato.referencia,
        ibanFinal: '6789',
        concepto: 'Cuota Mananta Cofradia de la Humildad 01/2027',
        importe: 25,
        meses: ['2027-01'],
        devueltoFecha: null,
        devueltoMotivo: null,
      },
    ],
  });
  await page.route('**/api/plataforma/cobros/acreedor', async (ruta) => {
    if (ruta.request().method() === 'PUT') {
      const cuerpo = ruta.request().postDataJSON() as { nombre: string; identificador: string };
      acreedor = {
        nombre: cuerpo.nombre,
        ibanFinal: '1332',
        identificador: cuerpo.identificador,
        completo: true,
      };
    }
    await ruta.fulfill({ json: acreedor });
  });
  await page.route('**/api/plataforma/cobros/configuracion', (ruta) =>
    ruta.fulfill({
      json: {
        mesSugerido: '2027-01',
        mesMaximo: '2027-01',
        fechaMinima: '2026-12-30',
        fechaSugerida: '2027-01-05',
        acreedorCompleto: acreedor.completo,
      },
    }),
  );
  await page.route('**/api/plataforma/cobros/remesas?*', (ruta) =>
    ruta.fulfill({ json: { elementos: [], total: 0, pagina: 0, tamano: 20 } }),
  );
  await page.route('**/api/plataforma/cobros/remesas/vista-previa', (ruta) =>
    ruta.fulfill({
      json: {
        mes: '2027-01',
        fechaCobro: '2027-01-05',
        cargos: [
          {
            entidadId: 'e9',
            entidad: 'Cofradía de la Humildad',
            secuencia: 'FRST',
            mandatoReferencia: mandato.referencia,
            ibanFinal: '6789',
            cuotas: [
              { mes: '2027-01', importe: 25, plan: 'Plan general', hermanos: 40, nueva: true },
            ],
            importe: 25,
          },
        ],
        excluidas: [
          { entidadId: 'e8', entidad: 'Corporación Nueva', motivo: 'SIN_MANDATO', desde: null },
        ],
        cuotas: 1,
        total: 25,
      },
    }),
  );
  await page.route('**/api/plataforma/cobros/remesas', async (ruta) => {
    expect(ruta.request().postDataJSON()).toMatchObject({ mes: '2027-01', totalEsperado: 25 });
    await ruta.fulfill({ status: 201, json: remesa() });
  });
  await page.route('**/api/plataforma/cobros/remesas/r1', (ruta) =>
    ruta.fulfill({ json: remesa() }),
  );
  await page.route('**/api/plataforma/cobros/remesas/r1/carga', async (ruta) => {
    estadoRemesa = 'CARGADA';
    await ruta.fulfill({ json: remesa() });
  });
  await page.route('**/api/plataforma/cobros/cuotas?*', (ruta) =>
    ruta.fulfill({ json: { elementos: [], total: 0, pagina: 0, tamano: 50 } }),
  );
  // Impagos (S40): una entidad con una cuota devuelta.
  await page.route('**/api/plataforma/impagos/configuracion', (ruta) =>
    ruta.fulfill({ json: { diasGracia: 30, diasAviso: 7 } }),
  );
  await page.route('**/api/plataforma/impagos', (ruta) =>
    ruta.fulfill({
      json: [
        {
          id: 'i1',
          entidadId: 'e9',
          entidad: 'Corporación Nueva',
          estadoEntidad: 'ACTIVA',
          inicio: '2027-01-08',
          dias: 5,
          cuotas: 1,
          importe: 25,
          limite: '2027-02-07',
          soloLectura: null,
          suspendida: null,
          avisos: 1,
          ultimoAviso: '2027-01-08',
        },
      ],
    }),
  );
  await page.route('**/api/plataforma/entidades/e9/mandatos', async (ruta) => {
    if (ruta.request().method() === 'POST') {
      vigente = mandato;
      await ruta.fulfill({ status: 201, json: mandato });
      return;
    }
    await ruta.fulfill({
      json: {
        vigente,
        historial: vigente ? [vigente] : [],
        referenciaSugerida: mandato.referencia,
        titularSugerido: mandato.titular,
      },
    });
  });
}

for (const [nombre, tamano] of [
  ['móvil', { width: 360, height: 740 }],
  ['escritorio', { width: 1440, height: 900 }],
] as const) {
  test.describe(`Plataforma de entidades (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('el SuperAdmin da de alta una cofradía y ve su ficha', async ({ page }) => {
      await simularApi(page);
      await page.goto('/plataforma');

      await expect(page.getByRole('heading', { level: 1, name: 'Entidades' })).toBeVisible();
      await expect(page.getByText('No hay entidades que cumplan la búsqueda.')).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: 'Nueva entidad' }).click();
      await expect(page.getByRole('heading', { level: 1, name: 'Nueva entidad' })).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      await page.getByRole('combobox', { name: 'Tipo' }).click();
      await page.getByRole('option', { name: 'Cofradía' }).click();
      await page.getByRole('textbox', { name: 'Nombre' }).fill('Cofradía de la Humildad');
      await page.getByRole('textbox', { name: 'CIF' }).fill('G12345674');
      // Un color claro se avisa antes de enviar.
      await page.getByRole('textbox', { name: 'Color principal' }).fill('#FFFF00');
      await page.getByRole('button', { name: 'Dar de alta' }).click();
      await expect(page.getByText('Este color es demasiado claro')).toBeVisible();
      await page.getByRole('textbox', { name: 'Color principal' }).fill('#1F4E79');
      await page.getByRole('button', { name: 'Dar de alta' }).click();

      await expect(
        page.getByRole('heading', { level: 1, name: 'Cofradía de la Humildad' }),
      ).toBeVisible();
      await expect(page.getByText('Cofrade Mayor')).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      // Invita a su Administrador (S09).
      await expect(page.getByText('Todavía no se ha invitado a nadie.')).toBeVisible();
      await page
        .getByRole('textbox', { name: 'Correo de la persona' })
        .fill('ana.admin@example.test');
      await page
        .getByRole('textbox', { name: 'Nombre completo (opcional)' })
        .fill('Ana Administradora');
      await page.getByRole('button', { name: 'Invitar Administrador' }).click();
      await expect(page.getByText('Invitación enviada.')).toBeVisible();
      await expect(page.getByText('ana.admin@example.test')).toBeVisible();
      await expect(
        page.getByRole('button', { name: 'Anular la invitación a ana.admin@example.test' }),
      ).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: 'Volver a las entidades' }).click();
      await expect(page.getByRole('link', { name: /Cofradía de la Humildad/ })).toBeVisible();
    });

    test('el SuperAdmin crea un plan por tramos y se lo asigna a una entidad', async ({ page }) => {
      await simularApi(page);
      await page.goto('/plataforma/planes');

      await expect(page.getByRole('heading', { level: 1, name: 'Planes' })).toBeVisible();
      await expect(page.getByText('Todavía no hay planes.')).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      await page.getByRole('button', { name: 'Nuevo plan' }).click();
      await page.getByRole('textbox', { name: 'Nombre del plan' }).fill('Plan general');
      await page.getByRole('button', { name: 'Añadir tramo' }).click();
      await page.getByRole('textbox', { name: 'Tramo 1: hasta cuántos hermanos' }).fill('50');
      await page.getByRole('textbox', { name: 'Tramo 1: importe al mes' }).fill('15');
      await page.getByRole('textbox', { name: 'Tramo 2: importe al mes' }).fill('25');
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Guardar plan' }).click();
      await expect(page.getByText('Plan guardado.')).toBeVisible();
      await expect(page.getByText('Hasta 50 hermanos: 15,00 € al mes')).toBeVisible();
      await expect(page.getByText('Desde 51 hermanos: 25,00 € al mes')).toBeVisible();
      await sinErroresAccesibilidad(page);

      await page.goto('/plataforma/entidades/e9');
      await expect(page.getByRole('heading', { level: 2, name: 'Suscripción' })).toBeVisible();
      await page.getByRole('combobox', { name: 'Plan de la entidad' }).click();
      await page.getByRole('option', { name: 'Plan general' }).click();
      await page.getByRole('button', { name: 'Cambiar el plan' }).click();
      await expect(page.getByText('Plan cambiado.')).toBeVisible();
      await expect(page.getByText('tramo de hoy')).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: 'Suscripciones' }).click();
      await expect(page.getByRole('heading', { level: 1, name: 'Suscripciones' })).toBeVisible();
      await expect(page.getByRole('cell', { name: '15,00 €' })).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);
    });

    test('el SuperAdmin registra el mandato de una entidad y genera la remesa del mes', async ({
      page,
    }) => {
      await simularApi(page);
      await page.goto('/plataforma/entidades/e9');
      await expect(
        page.getByRole('heading', { level: 2, name: 'Domiciliación y cuotas' }),
      ).toBeVisible();
      await page
        .getByRole('textbox', { name: 'IBAN de la entidad' })
        .fill('ES7921000813610123456789');
      await page.getByRole('textbox', { name: 'Fecha de firma' }).fill('2026-12-01');
      await page.getByRole('button', { name: 'Registrar mandato' }).click();
      await expect(page.getByText('Mandato registrado.')).toBeVisible();
      await expect(page.getByText('Terminada en 6789')).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: 'Cobros' }).click();
      await expect(page.getByRole('heading', { level: 1, name: 'Cobros' })).toBeVisible();
      await expect(page.getByText('Faltan los datos de Mananta como acreedor')).toBeVisible();
      await page.getByRole('textbox', { name: 'Titular de la cuenta de Mananta' }).fill('Mananta');
      await page
        .getByRole('textbox', { name: 'IBAN de la cuenta de Mananta' })
        .fill('ES9121000418450200051332');
      await page
        .getByRole('textbox', { name: 'Identificador de acreedor SEPA' })
        .fill('ES12000B12345678');
      await page.getByRole('button', { name: 'Guardar datos del acreedor' }).click();
      await expect(page.getByText('Datos del acreedor guardados.')).toBeVisible();
      await expect(page.getByRole('heading', { level: 2, name: 'Impagos' })).toBeVisible();
      await expect(page.getByRole('button', { name: 'Suspender' })).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      await page.getByRole('link', { name: 'Nueva remesa' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Nueva remesa de cuotas' }),
      ).toBeVisible();
      await page.getByRole('button', { name: 'Ver vista previa' }).click();
      await expect(
        page.getByRole('cell', { name: 'Cofradía de la Humildad', exact: true }),
      ).toBeVisible();
      await expect(page.getByText('Corporación Nueva: no tiene mandato vigente')).toBeVisible();
      await expect(page.getByText('1 cargo, en total 25,00 €')).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      await page.getByRole('button', { name: 'Generar remesa' }).click();
      await expect(
        page.getByRole('heading', { level: 1, name: 'Remesa MAN-2027-0001' }),
      ).toBeVisible();
      await expect(page.getByText('Remesa generada.')).toBeVisible();
      await sinDesplazamientoHorizontal(page);
      await sinErroresAccesibilidad(page);

      // Confirmación en la página, con verbo (E9): sin aviso del navegador.
      await page.getByRole('button', { name: 'Marcar como cargada' }).click();
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Sí, el banco la ha cobrado' }).click();
      await expect(page.getByText('Remesa marcada como cargada.')).toBeVisible();
      await expect(page.getByRole('button', { name: 'Marcar devuelto' })).toBeVisible();
      await sinErroresAccesibilidad(page);
    });
  });
}
