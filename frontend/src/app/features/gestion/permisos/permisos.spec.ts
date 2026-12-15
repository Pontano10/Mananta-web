import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { PermisosPagina } from './permisos';
import { MatrizPermisos } from './permisos.service';

const API = '/api/entidad/permisos';
const PERSONALIZADOS = '/api/entidad/perfiles-personalizados';

const MATRIZ: MatrizPermisos = {
  modulos: ['CONFIGURACION', 'ACCESOS', 'TESORERIA', 'RESERVAS'],
  perfiles: [
    {
      id: 'admin',
      codigo: 'ADMINISTRADOR',
      nombre: 'Administrador',
      tipo: 'BASE',
      permisos: { CONFIGURACION: 'EDITAR', ACCESOS: 'EDITAR', TESORERIA: 'EDITAR' },
      fijos: ['CONFIGURACION', 'ACCESOS'],
    },
    {
      id: 'prioste',
      codigo: 'PRIOSTE',
      nombre: 'Prioste',
      tipo: 'CARGO',
      permisos: {},
      fijos: [],
    },
  ],
};

describe('PermisosPagina', () => {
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
            moduloActivo: () => false,
            tienePermiso: (p: string) =>
              permisos.includes(p) || permisos.includes(p.replace(':VER', ':EDITAR')),
          },
        },
      ],
    });
    TestBed.inject(TranslateService).setTranslation('es', {
      permisos: { nivel: { NINGUNO: 'Ninguno', VER: 'Ver', EDITAR: 'Editar' } },
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  async function abrir(): Promise<ComponentFixture<PermisosPagina>> {
    const fixture = TestBed.createComponent(PermisosPagina);
    fixture.detectChanges();
    backend.expectOne(API).flush(structuredClone(MATRIZ));
    backend.expectOne(PERSONALIZADOS).flush([]);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  const selects = (f: ComponentFixture<PermisosPagina>) =>
    Array.from(f.nativeElement.querySelectorAll('select') as NodeListOf<HTMLSelectElement>);

  function elegir(select: HTMLSelectElement, valor: string): void {
    select.value = valor;
    select.dispatchEvent(new Event('change'));
  }

  it('muestra una casilla por perfil y módulo con su nivel', async () => {
    const f = await abrir();
    const casillas = selects(f);
    expect(casillas).toHaveLength(8);
    expect(casillas.map((s) => s.value)).toEqual([
      'EDITAR',
      'EDITAR',
      'EDITAR',
      'NINGUNO',
      'NINGUNO',
      'NINGUNO',
      'NINGUNO',
      'NINGUNO',
    ]);
  });

  it('en una casilla fija no se puede elegir un nivel más bajo', async () => {
    const f = await abrir();
    const accesosAdmin = selects(f)[1];
    expect(Array.from(accesosAdmin.options).map((o) => o.value)).toEqual(['EDITAR']);
    expect(Array.from(selects(f)[2].options).map((o) => o.value)).toEqual([
      'NINGUNO',
      'VER',
      'EDITAR',
    ]);
  });

  it('guarda solo la fila cambiada, sin las casillas en Ninguno, y recarga la sesión', async () => {
    const f = await abrir();
    const guardar = () =>
      f.nativeElement.querySelectorAll('.acciones button')[1] as HTMLButtonElement;
    expect(guardar().disabled).toBe(true);

    elegir(selects(f)[6], 'VER'); // Prioste · Tesorería
    f.detectChanges();
    expect(guardar().disabled).toBe(false);
    guardar().click();

    const peticion = backend.expectOne(`${API}/prioste`);
    expect(peticion.request.method).toBe('PUT');
    expect(peticion.request.body).toEqual({ permisos: { TESORERIA: 'VER' } });
    peticion.flush({ ...MATRIZ.perfiles[1], permisos: { TESORERIA: 'VER' } });
    await f.whenStable();
    f.detectChanges();
    expect(guardar().disabled).toBe(true);
    expect(recargar).toHaveBeenCalled();
  });

  it('deshacer vuelve a lo guardado', async () => {
    const f = await abrir();
    elegir(selects(f)[6], 'EDITAR');
    f.detectChanges();
    (f.nativeElement.querySelector('.acciones button + button') as HTMLButtonElement).click();
    f.detectChanges();
    expect(selects(f)[6].value).toBe('NINGUNO');
  });

  it('un error al guardar se muestra y la fila sigue cambiada', async () => {
    const f = await abrir();
    elegir(selects(f)[4], 'EDITAR');
    f.detectChanges();
    (f.nativeElement.querySelectorAll('.acciones button')[1] as HTMLButtonElement).click();
    backend
      .expectOne(`${API}/prioste`)
      .flush({ error: 'validacion' }, { status: 422, statusText: 'Unprocessable Content' });
    await f.whenStable();
    f.detectChanges();
    expect(f.nativeElement.querySelector('[role=alert]')).not.toBeNull();
    expect(selects(f)[4].value).toBe('EDITAR');
  });

  it('sin Accesos de edición solo se consulta', async () => {
    permisos = ['ACCESOS:VER'];
    const f = await abrir();
    expect(selects(f)).toHaveLength(0);
    expect(f.nativeElement.querySelectorAll('.valor')).toHaveLength(8);
    expect(f.nativeElement.querySelector('.acciones')).toBeNull();
  });
});
