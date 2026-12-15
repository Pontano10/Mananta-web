import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { MatrizPermisos } from '../permisos/permisos.service';
import { UsuariosPagina } from './usuarios';
import { PaginaUsuarios, UsuarioEntidad } from './usuarios.service';

const USUARIOS = '/api/entidad/usuarios';
const INVITACIONES = '/api/entidad/invitaciones';
const PERMISOS = '/api/entidad/permisos';

const MATRIZ: MatrizPermisos = {
  modulos: [],
  perfiles: [
    {
      id: 'a',
      codigo: 'ADMINISTRADOR',
      nombre: 'Administrador',
      tipo: 'BASE',
      permisos: {},
      fijos: [],
    },
    { id: 'h', codigo: 'HERMANO', nombre: 'Hermano', tipo: 'BASE', permisos: {}, fijos: [] },
    { id: 't', codigo: 'TESORERIA', nombre: 'Tesorería', tipo: 'BASE', permisos: {}, fijos: [] },
  ],
};

const YO: UsuarioEntidad = {
  id: 'm-yo',
  nombre: 'Ana Admin',
  email: 'ana@ejemplo.test',
  perfiles: ['ADMINISTRADOR'],
  estado: 'ACTIVA',
  desde: '2026-12-01',
  motivo: null,
  yo: true,
  hermanoId: null,
};

const LUIS: UsuarioEntidad = {
  id: 'm-luis',
  nombre: 'Luis Hermano',
  email: 'luis@ejemplo.test',
  perfiles: ['HERMANO'],
  estado: 'ACTIVA',
  desde: '2026-12-02',
  motivo: null,
  yo: false,
  hermanoId: null,
};

function pagina(elementos: UsuarioEntidad[], total = elementos.length): PaginaUsuarios {
  return { elementos, pagina: 0, tamano: 50, total };
}

describe('UsuariosPagina', () => {
  let backend: HttpTestingController;
  let permisos: string[];
  const recargar = vi.fn();

  beforeEach(() => {
    permisos = ['ACCESOS:EDITAR'];
    recargar.mockReset().mockResolvedValue(null);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideTranslateService({ lang: 'es' }),
        {
          provide: SesionService,
          useValue: {
            yo: signal(null),
            recargar,
            tienePermiso: (p: string) =>
              permisos.includes(p) || permisos.includes(p.replace(':VER', ':EDITAR')),
          },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  async function abrir(usuarios = pagina([YO, LUIS])): Promise<ComponentFixture<UsuariosPagina>> {
    const fixture = TestBed.createComponent(UsuariosPagina);
    fixture.detectChanges();
    backend.expectOne(PERMISOS).flush(structuredClone(MATRIZ));
    backend.expectOne((r) => r.url === USUARIOS).flush(structuredClone(usuarios));
    backend.expectOne(INVITACIONES).flush([]);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  async function estabilizar(f: ComponentFixture<UsuariosPagina>): Promise<void> {
    await f.whenStable();
    f.detectChanges();
  }

  const botones = (f: ComponentFixture<UsuariosPagina>, texto: string) =>
    Array.from(f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>).filter(
      (b) => b.textContent?.includes(texto),
    );

  const tarjetas = (f: ComponentFixture<UsuariosPagina>) =>
    Array.from(f.nativeElement.querySelectorAll('li.usuario') as NodeListOf<HTMLElement>);

  it('muestra cada persona con los nombres de sus perfiles y su estado', async () => {
    const f = await abrir();
    const [ana, luis] = tarjetas(f);
    expect(ana.textContent).toContain('Ana Admin');
    expect(ana.textContent).toContain('Administrador');
    expect(luis.textContent).toContain('Hermano');
    expect(luis.textContent).toContain('usuarios.estado.ACTIVA');
  });

  it('no ofrece bloquear ni retirar a la propia persona', async () => {
    const f = await abrir();
    const [ana, luis] = tarjetas(f);
    expect(ana.textContent).not.toContain('usuarios.bloquear');
    expect(ana.textContent).not.toContain('usuarios.retirar');
    expect(luis.textContent).toContain('usuarios.bloquear');
    expect(luis.textContent).toContain('usuarios.retirar');
  });

  it('sin ACCESOS:EDITAR solo consulta: ni invitar ni acciones', async () => {
    permisos = ['ACCESOS:VER'];
    const f = await abrir();
    expect(f.nativeElement.querySelector('#titulo-invitar')).toBeNull();
    expect(botones(f, 'usuarios.cambiar_perfiles')).toHaveLength(0);
  });

  it('retirar el acceso pide confirmación antes de llamar al backend', async () => {
    const f = await abrir();
    const luis = tarjetas(f)[1];
    (luis.querySelector('button[aria-label="usuarios.retirar_a"]') as HTMLButtonElement).click();
    f.detectChanges();
    backend.expectNone(`${USUARIOS}/m-luis`);
    expect(f.nativeElement.textContent).toContain('usuarios.confirmar_retirar');

    botones(f, 'usuarios.si_retirar')[0].click();
    const peticion = backend.expectOne(`${USUARIOS}/m-luis`);
    expect(peticion.request.method).toBe('DELETE');
    peticion.flush(null, { status: 204, statusText: 'No Content' });
    await new Promise((r) => setTimeout(r));
    backend.expectOne((r) => r.url === USUARIOS).flush(pagina([YO]));
    await estabilizar(f);
    expect(tarjetas(f)).toHaveLength(1);
    expect(f.nativeElement.textContent).toContain('usuarios.retirado');
  });

  it('bloquear envía el motivo escrito', async () => {
    const f = await abrir();
    (
      tarjetas(f)[1].querySelector('button[aria-label="usuarios.bloquear_a"]') as HTMLButtonElement
    ).click();
    f.detectChanges();
    const motivo = f.nativeElement.querySelector('.confirmacion input') as HTMLInputElement;
    motivo.value = '  Impago  ';
    motivo.dispatchEvent(new Event('input'));
    botones(f, 'usuarios.si_bloquear')[0].click();

    const peticion = backend.expectOne(`${USUARIOS}/m-luis/bloquear`);
    expect(peticion.request.body).toEqual({ motivo: 'Impago' });
    peticion.flush({ ...LUIS, estado: 'BLOQUEADA', motivo: 'Impago' });
    await new Promise((r) => setTimeout(r));
    backend
      .expectOne((r) => r.url === USUARIOS)
      .flush(pagina([YO, { ...LUIS, estado: 'BLOQUEADA' }]));
    await estabilizar(f);
    expect(botones(f, 'usuarios.desbloquear')).toHaveLength(1);
  });

  it('cambia los perfiles y muestra el mensaje del backend si no se puede', async () => {
    const f = await abrir();
    (
      tarjetas(f)[1].querySelector(
        'button[aria-label="usuarios.cambiar_perfiles_de"]',
      ) as HTMLButtonElement
    ).click();
    f.detectChanges();
    const casillas = Array.from(
      tarjetas(f)[1].querySelectorAll('input[type="checkbox"]') as NodeListOf<HTMLInputElement>,
    );
    expect(casillas.map((c) => c.checked)).toEqual([false, true, false]);
    casillas[0].click();
    f.detectChanges();
    botones(f, 'usuarios.guardar_perfiles')[0].click();

    const peticion = backend.expectOne(`${USUARIOS}/m-luis/perfiles`);
    expect(peticion.request.body).toEqual({ perfiles: ['HERMANO', 'ADMINISTRADOR'] });
    peticion.flush(
      { error: 'solo_administrador', status: 403 },
      { status: 403, statusText: 'Forbidden' },
    );
    await estabilizar(f);
    expect(f.nativeElement.querySelector('[role="alert"]').textContent).toContain(
      'errores.solo_administrador',
    );
  });

  it('no guarda una persona sin perfiles', async () => {
    const f = await abrir();
    (
      tarjetas(f)[1].querySelector(
        'button[aria-label="usuarios.cambiar_perfiles_de"]',
      ) as HTMLButtonElement
    ).click();
    f.detectChanges();
    (tarjetas(f)[1].querySelectorAll('input[type="checkbox"]')[1] as HTMLInputElement).click();
    f.detectChanges();
    botones(f, 'usuarios.guardar_perfiles')[0].click();
    f.detectChanges();
    backend.expectNone(`${USUARIOS}/m-luis/perfiles`);
    expect(f.nativeElement.textContent).toContain('usuarios.perfiles_obligatorios');
  });

  it('invita con Hermano marcado por defecto y los perfiles elegidos', async () => {
    const f = await abrir();
    const email = f.nativeElement.querySelector('input[type="email"]') as HTMLInputElement;
    email.value = ' nueva@ejemplo.test ';
    email.dispatchEvent(new Event('input'));
    const invitar = f.nativeElement.querySelector('#titulo-invitar').parentElement as HTMLElement;
    const casillas = invitar.querySelectorAll(
      'input[type="checkbox"]',
    ) as NodeListOf<HTMLInputElement>;
    expect(Array.from(casillas).map((c) => c.checked)).toEqual([false, true, false]);
    casillas[2].click();
    f.detectChanges();
    botones(f, 'usuarios.invitar.boton')[0].click();

    const peticion = backend.expectOne((r) => r.url === INVITACIONES && r.method === 'POST');
    expect(peticion.request.body).toEqual({
      email: 'nueva@ejemplo.test',
      nombre: null,
      perfiles: ['HERMANO', 'TESORERIA'],
    });
    peticion.flush({ id: 'i1', envio: 'ENVIADA' });
    await new Promise((r) => setTimeout(r));
    backend.expectOne((r) => r.url === INVITACIONES && r.method === 'GET').flush([]);
    await estabilizar(f);
    expect(f.nativeElement.textContent).toContain('plataforma.invitaciones.enviada');
  });

  it('busca por texto y vuelve a la primera página', async () => {
    const f = await abrir();
    const buscar = f.nativeElement.querySelector('input[type="search"]') as HTMLInputElement;
    buscar.value = 'luis';
    buscar.dispatchEvent(new Event('input'));
    botones(f, 'usuarios.buscar_boton')[0].click();
    const peticion = backend.expectOne((r) => r.url === USUARIOS);
    expect(peticion.request.params.get('buscar')).toBe('luis');
    expect(peticion.request.params.get('pagina')).toBe('0');
    peticion.flush(pagina([LUIS]));
    await estabilizar(f);
    expect(tarjetas(f)).toHaveLength(1);
  });
});
