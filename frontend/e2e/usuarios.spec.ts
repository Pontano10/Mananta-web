import AxeBuilder from '@axe-core/playwright';
import { Page, expect, test } from '@playwright/test';

/**
 * Usuarios de la entidad (S13), con la API simulada: el Administrador invita a una persona con
 * «Hermano» y un cargo, cambia los perfiles de otra, la bloquea y le retira el acceso (con
 * confirmación). En móvil y en escritorio, sin errores de accesibilidad.
 */

interface Usuario {
  id: string;
  nombre: string;
  email: string;
  perfiles: string[];
  estado: 'ACTIVA' | 'BLOQUEADA';
  desde: string;
  motivo: string | null;
  yo: boolean;
}

async function simularApi(page: Page) {
  const entidad = { id: 'e1', nombre: 'Corporación de prueba', tipo: 'CORPORACION' };
  const llamadas: { metodo: string; ruta: string; cuerpo: unknown }[] = [];
  let usuarios: Usuario[] = [
    {
      id: 'm-ana',
      nombre: 'Ana Administradora',
      email: 'ana@example.test',
      perfiles: ['ADMINISTRADOR'],
      estado: 'ACTIVA',
      desde: '2026-12-01',
      motivo: null,
      yo: true,
    },
    {
      id: 'm-luis',
      nombre: 'Luis Hermano',
      email: 'luis@example.test',
      perfiles: ['HERMANO'],
      estado: 'ACTIVA',
      desde: '2026-12-02',
      motivo: null,
      yo: false,
    },
  ];
  let invitaciones: unknown[] = [];
  await page.route('**/api/yo', (ruta) =>
    ruta.fulfill({
      json: {
        usuario: { id: 'u1', nombre: 'Ana', correo: 'ana@example.test' },
        superAdmin: false,
        entidadActiva: entidad,
        entidades: [entidad],
        permisos: ['ACCESOS:EDITAR', 'CONFIGURACION:EDITAR'],
        modulos: [],
      },
    }),
  );
  await page.route('**/api/entidad/permisos', (ruta) =>
    ruta.fulfill({
      json: {
        modulos: [],
        perfiles: [
          ['ADMINISTRADOR', 'Administrador', 'BASE'],
          ['HERMANO', 'Hermano', 'BASE'],
          ['TESORERIA', 'Tesorería', 'BASE'],
          ['VOCAL', 'Vocal', 'CARGO'],
        ].map(([codigo, nombre, tipo]) => ({
          id: `p-${codigo}`,
          codigo,
          nombre,
          tipo,
          permisos: {},
          fijos: [],
        })),
      },
    }),
  );
  await page.route('**/api/entidad/usuarios**', async (ruta) => {
    const peticion = ruta.request();
    const url = new URL(peticion.url());
    const partes = url.pathname.split('/');
    const metodo = peticion.method();
    if (metodo === 'GET' && url.pathname === '/api/entidad/usuarios') {
      await ruta.fulfill({
        json: { elementos: usuarios, pagina: 0, tamano: 50, total: usuarios.length },
      });
      return;
    }
    const id = partes[4];
    const accion = partes[5];
    llamadas.push({ metodo, ruta: url.pathname, cuerpo: peticion.postDataJSON() });
    if (metodo === 'DELETE') {
      usuarios = usuarios.filter((u) => u.id !== id);
      await ruta.fulfill({ status: 204 });
      return;
    }
    const usuario = usuarios.find((u) => u.id === id)!;
    if (accion === 'perfiles') usuario.perfiles = peticion.postDataJSON().perfiles;
    if (accion === 'bloquear') {
      usuario.estado = 'BLOQUEADA';
      usuario.motivo = peticion.postDataJSON()?.motivo ?? null;
    }
    await ruta.fulfill({ json: usuario });
  });
  await page.route('**/api/entidad/invitaciones', async (ruta) => {
    if (ruta.request().method() === 'POST') {
      const cuerpo = ruta.request().postDataJSON();
      llamadas.push({ metodo: 'POST', ruta: '/api/entidad/invitaciones', cuerpo });
      const nueva = {
        id: 'i1',
        email: cuerpo.email,
        nombre: cuerpo.nombre,
        perfiles: cuerpo.perfiles,
        estado: 'PENDIENTE',
        envio: 'ENVIADA',
        error: null,
        creado: '2026-12-15T10:00:00Z',
        enviado: '2026-12-15T10:00:01Z',
        caduca: '2026-12-22T10:00:00Z',
        aceptado: null,
      };
      invitaciones = [nueva];
      await ruta.fulfill({ status: 201, json: nueva });
      return;
    }
    await ruta.fulfill({ json: invitaciones });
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
  test.describe(`Usuarios (${nombre})`, () => {
    test.use({ viewport: tamano });

    test('invitar, cambiar perfiles, bloquear y retirar el acceso', async ({ page }) => {
      const llamadas = await simularApi(page);
      await page.goto('/gestion/usuarios');

      await expect(page.getByRole('heading', { level: 1, name: 'Usuarios' })).toBeVisible();
      await expect(page.getByText('Luis Hermano')).toBeVisible();
      await sinErroresAccesibilidad(page);

      // Invitar con Hermano (marcado por defecto) y Vocal.
      await page.getByRole('textbox', { name: 'Correo de la persona' }).fill('marta@example.test');
      const invitar = page.getByRole('group', { name: 'Perfiles', exact: true });
      await expect(invitar.getByRole('checkbox', { name: 'Hermano' })).toBeChecked();
      await invitar.getByRole('checkbox', { name: 'Vocal' }).check();
      await page.getByRole('button', { name: 'Invitar', exact: true }).click();
      await expect(page.getByText('Invitación enviada.', { exact: false })).toBeVisible();
      await expect(page.getByText('marta@example.test')).toBeVisible();

      // Cambiar perfiles de Luis.
      await page.getByRole('button', { name: 'Cambiar perfiles de Luis Hermano' }).click();
      await page
        .getByRole('group', { name: 'Perfiles de Luis Hermano' })
        .getByRole('checkbox', { name: 'Tesorería' })
        .check();
      await page.getByRole('button', { name: 'Guardar perfiles' }).click();
      await expect(page.getByText('Perfiles de Luis Hermano guardados.')).toBeVisible();

      // Bloquear con confirmación y motivo.
      await page.getByRole('button', { name: 'Bloquear a Luis Hermano' }).click();
      await page.getByRole('textbox', { name: 'Motivo (opcional)' }).fill('Cuota pendiente');
      await sinErroresAccesibilidad(page);
      await page.getByRole('button', { name: 'Sí, bloquear' }).click();
      await expect(page.getByText('Motivo del bloqueo: Cuota pendiente')).toBeVisible();

      // Retirar el acceso con confirmación.
      await page.getByRole('button', { name: 'Retirar acceso a Luis Hermano' }).click();
      await page.getByRole('button', { name: 'Sí, retirar el acceso' }).click();
      await expect(page.getByText('Se ha retirado el acceso a Luis Hermano.')).toBeVisible();
      await expect(page.getByRole('listitem').filter({ hasText: 'Luis Hermano' })).toHaveCount(0);

      // La propia persona no puede bloquearse ni retirarse.
      await expect(page.getByRole('button', { name: 'Bloquear a Ana Administradora' })).toHaveCount(
        0,
      );

      expect(llamadas).toEqual([
        {
          metodo: 'POST',
          ruta: '/api/entidad/invitaciones',
          cuerpo: { email: 'marta@example.test', nombre: null, perfiles: ['HERMANO', 'VOCAL'] },
        },
        {
          metodo: 'PUT',
          ruta: '/api/entidad/usuarios/m-luis/perfiles',
          cuerpo: { perfiles: ['HERMANO', 'TESORERIA'] },
        },
        {
          metodo: 'POST',
          ruta: '/api/entidad/usuarios/m-luis/bloquear',
          cuerpo: { motivo: 'Cuota pendiente' },
        },
        { metodo: 'DELETE', ruta: '/api/entidad/usuarios/m-luis', cuerpo: null },
      ]);
    });
  });
}
