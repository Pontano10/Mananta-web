import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { FichaHermano } from './censo.service';
import { FichaHermanoPagina } from './ficha-hermano';

const HERMANOS = '/api/censo/hermanos';

// Datos inventados.
const FICHA: FichaHermano = {
  id: 'h-ana',
  numero: 7,
  nombre: 'Ana',
  apellido1: 'Pérez',
  apellido2: null,
  dni: '12345678Z',
  fechaNacimiento: '1980-05-01',
  sexo: 'MUJER',
  fechaAlta: '2000-01-01',
  estado: 'ACTIVO',
  email: 'ana@ejemplo.test',
  telefono: '600111222',
  direccion: null,
  codigoPostal: null,
  localidad: null,
  provincia: null,
  ibanFinal: '1332',
  observaciones: null,
  actualizado: '2026-12-15T10:00:00Z',
  acceso: {
    estado: 'SIN_ACCESO',
    membresiaId: null,
    invitacionId: null,
    email: null,
    perfiles: [],
    caduca: null,
  },
  fechaBaja: null,
  motivoBaja: null,
  antiguedad: { desde: '2000-01-01', anios: 26, meses: 11 },
  periodos: [
    { id: 'p1', fechaAlta: '2000-01-01', fechaBaja: null, motivoBaja: null, observacionBaja: null },
  ],
};

describe('FichaHermanoPagina', () => {
  let backend: HttpTestingController;
  let permisos: string[];

  beforeEach(() => {
    permisos = ['CENSO:EDITAR', 'ACCESOS:EDITAR'];
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideTranslateService({ lang: 'es' }),
        {
          provide: SesionService,
          useValue: {
            yo: signal(null),
            tienePermiso: (p: string) =>
              permisos.includes(p) || permisos.includes(p.replace(':VER', ':EDITAR')),
          },
        },
      ],
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  async function estabilizar(f: ComponentFixture<FichaHermanoPagina>): Promise<void> {
    await new Promise((r) => setTimeout(r));
    await f.whenStable();
    f.detectChanges();
  }

  async function abrir(
    ficha: FichaHermano | null = FICHA,
  ): Promise<ComponentFixture<FichaHermanoPagina>> {
    const fixture = TestBed.createComponent(FichaHermanoPagina);
    if (ficha) fixture.componentRef.setInput('id', ficha.id);
    fixture.detectChanges();
    if (ficha) {
      backend.expectOne(`${HERMANOS}/${ficha.id}`).flush(structuredClone(ficha));
    } else {
      backend.expectOne(`${HERMANOS}/siguiente-numero`).flush({ numero: 41 });
    }
    await estabilizar(fixture);
    return fixture;
  }

  const boton = (f: ComponentFixture<FichaHermanoPagina>, texto: string) =>
    Array.from(f.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>).find(
      (b) => b.textContent?.includes(texto),
    );

  const escribir = (f: ComponentFixture<FichaHermanoPagina>, control: string, valor: string) => {
    const entrada = f.nativeElement.querySelector(
      `[formcontrolname="${control}"]`,
    ) as HTMLInputElement;
    entrada.value = valor;
    entrada.dispatchEvent(new Event('input'));
  };

  it('en el alta propone el siguiente número y, al guardar, abre la ficha creada', async () => {
    const f = await abrir(null);
    const numero = f.nativeElement.querySelector('[formcontrolname="numero"]') as HTMLInputElement;
    expect(numero.value).toBe('41');
    escribir(f, 'nombre', 'Luis');
    escribir(f, 'apellido1', 'García');
    escribir(f, 'iban', 'ES91 2100 0418 4502 0005 1332');
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    boton(f, 'censo.ficha.dar_de_alta')!.click();
    const alta = backend.expectOne(HERMANOS);
    expect(alta.request.method).toBe('POST');
    expect(alta.request.body).toMatchObject({
      numero: 41,
      nombre: 'Luis',
      apellido1: 'García',
      apellido2: null,
      iban: 'ES91 2100 0418 4502 0005 1332',
    });
    alta.flush({ ...FICHA, id: 'h-nuevo' });
    await estabilizar(f);
    expect(navegar).toHaveBeenCalledWith(['/gestion/censo', 'h-nuevo']);
  });

  it('no envía un DNI con la letra equivocada ni un IBAN mal', async () => {
    const f = await abrir(null);
    escribir(f, 'nombre', 'Luis');
    escribir(f, 'apellido1', 'García');
    escribir(f, 'dni', '12345678A');
    escribir(f, 'iban', 'ES9121000418450200051333');
    boton(f, 'censo.ficha.dar_de_alta')!.click();
    f.detectChanges();
    backend.expectNone(HERMANOS);
    expect(f.nativeElement.textContent).toContain('censo.error.dni');
    expect(f.nativeElement.textContent).toContain('censo.error.iban');
  });

  it('muestra solo el final del IBAN y no lo reenvía si no se escribe otro', async () => {
    const f = await abrir();
    expect(f.nativeElement.textContent).toContain('censo.iban_guardado');
    expect(f.nativeElement.textContent).not.toContain('ES91');
    escribir(f, 'telefono', '699999999');
    boton(f, 'censo.ficha.guardar')!.click();
    const guardado = backend.expectOne(`${HERMANOS}/h-ana`);
    expect(guardado.request.method).toBe('PUT');
    expect(guardado.request.body.iban).toBeNull();
    expect(guardado.request.body.quitarIban).toBe(false);
    guardado.flush({ ...FICHA, telefono: '699999999' });
    await estabilizar(f);
    expect(f.nativeElement.textContent).toContain('censo.ficha.guardada');
  });

  it('muestra los errores del backend en su campo', async () => {
    const f = await abrir();
    boton(f, 'censo.ficha.guardar')!.click();
    backend.expectOne(`${HERMANOS}/h-ana`).flush(
      {
        error: 'validacion',
        campos: [{ campo: 'fechaAlta', mensaje: 'Anterior al nacimiento' }],
      },
      { status: 422, statusText: 'Unprocessable' },
    );
    await estabilizar(f);
    expect(f.nativeElement.textContent).toContain('Anterior al nacimiento');
    expect(f.nativeElement.textContent).toContain('censo.ficha.revisar');
  });

  it('sin CENSO:EDITAR la ficha es de solo lectura y sin acciones de acceso', async () => {
    permisos = ['CENSO:VER', 'ACCESOS:EDITAR'];
    const f = await abrir();
    const nombre = f.nativeElement.querySelector('[formcontrolname="nombre"]') as HTMLInputElement;
    expect(nombre.disabled).toBe(true);
    expect(boton(f, 'censo.ficha.guardar')).toBeUndefined();
    expect(boton(f, 'censo.acceso_ficha.invitar')).toBeUndefined();
  });

  it('sin ACCESOS:EDITAR no ofrece dar acceso aunque pueda editar la ficha', async () => {
    permisos = ['CENSO:EDITAR'];
    const f = await abrir();
    expect(boton(f, 'censo.ficha.guardar')).toBeDefined();
    expect(boton(f, 'censo.acceso_ficha.invitar')).toBeUndefined();
  });

  it('da acceso con el correo de la ficha y muestra la invitación pendiente', async () => {
    const f = await abrir();
    boton(f, 'censo.acceso_ficha.invitar')!.click();
    const invitar = backend.expectOne(`${HERMANOS}/h-ana/acceso`);
    expect(invitar.request.method).toBe('POST');
    invitar.flush({ id: 'i1', envio: 'ENVIADA' });
    await estabilizar(f);
    backend.expectOne(`${HERMANOS}/h-ana`).flush({
      ...FICHA,
      acceso: { ...FICHA.acceso, estado: 'INVITACION_PENDIENTE', email: 'ana@ejemplo.test' },
    });
    await estabilizar(f);
    expect(f.nativeElement.textContent).toContain('censo.acceso_ficha.invitacion_enviada');
    expect(f.nativeElement.textContent).toContain('censo.acceso.INVITACION_PENDIENTE');
  });

  it('desvincular pide confirmación antes de llamar al backend', async () => {
    const f = await abrir({
      ...FICHA,
      acceso: {
        ...FICHA.acceso,
        estado: 'CON_ACCESO',
        membresiaId: 'm1',
        email: 'ana@ejemplo.test',
      },
    });
    boton(f, 'censo.acceso_ficha.desvincular')!.click();
    f.detectChanges();
    backend.expectNone(`${HERMANOS}/h-ana/acceso`);
    expect(f.nativeElement.textContent).toContain('censo.acceso_ficha.confirmar_desvincular');

    (f.nativeElement.querySelector('button.peligro') as HTMLButtonElement).click();
    const peticion = backend.expectOne(`${HERMANOS}/h-ana/acceso`);
    expect(peticion.request.method).toBe('DELETE');
    peticion.flush(null, { status: 204, statusText: 'No Content' });
    await estabilizar(f);
    backend.expectOne(`${HERMANOS}/h-ana`).flush(FICHA);
    await estabilizar(f);
    expect(f.nativeElement.textContent).toContain('censo.acceso_ficha.desvinculada');
  });

  it('vincula con una persona que ya entra elegida de las que no tienen ficha', async () => {
    const f = await abrir();
    boton(f, 'censo.acceso_ficha.vincular')!.click();
    const candidatos = backend.expectOne((r) => r.url === '/api/entidad/usuarios');
    expect(candidatos.request.params.get('sinFicha')).toBe('true');
    candidatos.flush({
      elementos: [
        {
          id: 'm-luis',
          nombre: 'Luis',
          email: 'luis@ejemplo.test',
          perfiles: ['HERMANO'],
          estado: 'ACTIVA',
          desde: '2026-12-01',
          motivo: null,
          yo: false,
          hermanoId: null,
        },
      ],
      pagina: 0,
      tamano: 50,
      total: 1,
    });
    await estabilizar(f);
    f.componentInstance['membresiaElegida'].setValue('m-luis');
    boton(f, 'censo.acceso_ficha.vincular_boton')!.click();
    const vincular = backend.expectOne(`${HERMANOS}/h-ana/acceso`);
    expect(vincular.request.method).toBe('PUT');
    expect(vincular.request.body).toEqual({ membresiaId: 'm-luis' });
    vincular.flush({ ...FICHA.acceso, estado: 'CON_ACCESO' });
    await estabilizar(f);
    backend.expectOne(`${HERMANOS}/h-ana`).flush(FICHA);
    await estabilizar(f);
    expect(f.nativeElement.textContent).toContain('censo.acceso_ficha.vinculada');
  });
});
