import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { TranslateService, provideTranslateService } from '@ngx-translate/core';
import { erroresInterceptor } from '../../../core/api/interceptores';
import { SesionService } from '../../../core/sesion/sesion.service';
import { COLORES_POR_DEFECTO } from '../../../core/tema/tema.service';
import { ConfiguracionPagina } from './configuracion';
import { ConfiguracionEntidad } from './configuracion.service';

const API = '/api/entidad/configuracion';

const CONFIG: ConfiguracionEntidad = {
  tipo: 'CORPORACION',
  nombre: 'Corporación de prueba',
  cif: 'G12345674',
  direccion: null,
  localidad: 'Puente Genil',
  provincia: null,
  codigoPostal: null,
  telefono: null,
  emailContacto: null,
  emailRespuesta: null,
  colorPrimario: '#1D3B6B',
  colorSecundario: null,
  ibanFinal: '1332',
  acreedorSepa: null,
  inicioEjercicioMes: 1,
  inicioEjercicioDia: 1,
  nombreSede: null,
  logoUrl: null,
  modulos: [
    { modulo: 'RESERVAS', activo: false },
    { modulo: 'DONATIVOS', activo: true },
    { modulo: 'FACTURACION', activo: false },
  ],
  reglaAntiguedad: 'PERIODO_ACTUAL',
};

interface Interna {
  formulario: {
    patchValue: (v: object) => void;
    disabled: boolean;
    controls: Record<string, { markAsTouched: () => void; errors: unknown }>;
  };
  vistaPrevia: () => { primario: string; secundario: string };
  guardar: () => Promise<void>;
  alternarModulo: (m: string, activo: boolean) => void;
  confirmarDesactivar: () => void;
  reglaElegida: { setValue: (v: string) => void; value: string; disabled: boolean };
  guardarRegla: () => Promise<void>;
}

describe('ConfiguracionPagina', () => {
  let backend: HttpTestingController;
  let permisos: string[];
  const recargar = vi.fn();
  const entidadActiva = signal<{ tipo: string; nombreSede?: string | null } | null>(null);

  beforeEach(() => {
    permisos = ['CONFIGURACION:EDITAR'];
    entidadActiva.set({ tipo: 'CORPORACION' });
    recargar.mockReset().mockResolvedValue(null);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([erroresInterceptor])),
        provideHttpClientTesting(),
        provideTranslateService({ lang: 'es' }),
        {
          provide: SesionService,
          useValue: {
            yo: signal(null),
            entidadActiva,
            recargar,
            tienePermiso: (p: string) =>
              permisos.includes(p) || permisos.includes(p.replace(':VER', ':EDITAR')),
          },
        },
      ],
    });
    TestBed.inject(TranslateService).setTranslation('es', {
      configuracion: {
        revisar: 'Revisa los datos marcados.',
        iban_guardado: 'Hay una cuenta guardada que termina en {{final}}.',
        ayuda: { nombre_sede: 'Si lo dejas vacío, se usará «{{porDefecto}}».' },
      },
      termino: { sede: { CORPORACION: 'cuartel', COFRADIA: 'casa hermandad' } },
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  const SUSCRIPCION = {
    estado: 'ACTIVA',
    finPrueba: null,
    activaDesde: '2026-12-01',
    tramos: [
      { hastaHermanos: 50, importe: 15 },
      { hastaHermanos: null, importe: 25 },
    ],
    cuota: { planNombre: 'Plan general', hermanosActivos: 60, tramo: 2, importe: 25 },
    impago: null as null | Record<string, unknown>,
  };

  const COBROS = {
    mandato: {
      referencia: 'MNT-CORP-01',
      titular: 'Corporación de prueba',
      ibanFinal: '6789',
      fechaFirma: '2026-11-02',
      estado: 'VIGENTE',
    },
    acreedorNombre: 'Mananta',
    acreedorIdentificador: 'ES12000B12345678',
    cuotas: [
      { id: 'c1', mes: '2027-01', importe: 25, estado: 'COBRADA', fechaCobro: '2027-01-05' },
      { id: 'c2', mes: '2027-02', importe: 25, estado: 'DEVUELTA', fechaCobro: null },
    ],
  };

  it('muestra la domiciliación con Mananta y las últimas cuotas, con la cuenta enmascarada (S39)', async () => {
    const fixture = await abrir();
    const texto = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(texto).toContain('MNT-CORP-01');
    expect(texto).toContain('suscripcion.cuenta_terminada');
    expect(texto).not.toContain('****');
    expect(texto).toContain('suscripcion.estados_cuota.COBRADA');
    expect(texto).toContain('suscripcion.estados_cuota.DEVUELTA');
    expect(texto).toContain('05/01/2027');
  });

  it('muestra la suscripción a Mananta con el tramo de hoy', async () => {
    const fixture = await abrir();
    const texto = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(texto).toContain('Plan general');
    expect(texto).toContain('60');
    expect(texto).toContain('25,00');
    const aplicado = (fixture.nativeElement as HTMLElement).querySelector('.tramos .aplicado');
    expect(aplicado?.textContent).toContain('tramo_sin_limite');
  });

  it('avisa del impago con la fecha de solo lectura (S40)', async () => {
    const fixture = await abrir(CONFIG, {
      ...SUSCRIPCION,
      impago: {
        inicio: '2027-01-08',
        cuotas: 1,
        importe: 25,
        limite: '2027-02-07',
        soloLectura: null,
        suspendida: null,
      },
    });
    const aviso = (fixture.nativeElement as HTMLElement).querySelector('.aviso-impago');
    expect(aviso?.getAttribute('role')).toBe('alert');
    expect(aviso?.textContent).toContain('suscripcion.impago.titulo');
    expect(aviso?.textContent).toContain('suscripcion.impago.limite');
  });

  it('sin impago no hay aviso', async () => {
    const fixture = await abrir();
    expect((fixture.nativeElement as HTMLElement).querySelector('.aviso-impago')).toBeNull();
  });

  async function abrir(
    config = CONFIG,
    suscripcion = SUSCRIPCION,
  ): Promise<ComponentFixture<ConfiguracionPagina>> {
    const fixture = TestBed.createComponent(ConfiguracionPagina);
    fixture.detectChanges();
    backend.expectOne(API).flush(config);
    await fixture.whenStable();
    fixture.detectChanges();
    // Bloque de la suscripción a Mananta (S38), que se carga aparte.
    backend.expectOne('/api/entidad/suscripcion').flush(suscripcion);
    backend.expectOne('/api/entidad/suscripcion/cobros').flush(COBROS);
    await new Promise((r) => setTimeout(r));
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  const interna = (f: ComponentFixture<ConfiguracionPagina>) =>
    f.componentInstance as unknown as Interna;

  it('muestra los datos fijos y solo el final del IBAN', async () => {
    const fixture = await abrir();
    const texto: string = fixture.nativeElement.textContent;
    expect(texto).toContain('Corporación de prueba');
    expect(texto).toContain('G12345674');
    expect(texto).toContain('termina en 1332');
    const iban: HTMLInputElement = fixture.nativeElement.querySelector(
      'input[formcontrolname="iban"]',
    );
    expect(iban.value).toBe('');
  });

  it('al guardar no envía tipo, nombre ni CIF, mantiene el IBAN si no se escribe y recarga la sesión', async () => {
    const fixture = await abrir();
    interna(fixture).formulario.patchValue({ localidad: '  Lucena ', emailRespuesta: 'a@b.es' });

    const guardado = interna(fixture).guardar();
    const peticion = backend.expectOne(API);
    expect(peticion.request.method).toBe('PUT');
    const cuerpo = peticion.request.body as Record<string, unknown>;
    expect(cuerpo).not.toHaveProperty('tipo');
    expect(cuerpo).not.toHaveProperty('nombre');
    expect(cuerpo).not.toHaveProperty('cif');
    expect(cuerpo['localidad']).toBe('Lucena');
    expect(cuerpo['emailRespuesta']).toBe('a@b.es');
    expect(cuerpo['iban']).toBeNull();
    expect(cuerpo['quitarIban']).toBe(false);
    peticion.flush({ ...CONFIG, localidad: 'Lucena' });
    await guardado;
    expect(recargar).toHaveBeenCalledOnce();
  });

  it('quitar la cuenta envía quitarIban y nunca un IBAN', async () => {
    const fixture = await abrir();
    interna(fixture).formulario.patchValue({ iban: 'ES9121000418450200051332', quitarIban: true });

    const guardado = interna(fixture).guardar();
    const peticion = backend.expectOne(API);
    const cuerpo = peticion.request.body as Record<string, unknown>;
    expect(cuerpo['quitarIban']).toBe(true);
    expect(cuerpo['iban']).toBeNull();
    peticion.flush({ ...CONFIG, ibanFinal: null });
    await guardado;
  });

  it('el nombre de la sede por defecto depende del tipo de entidad (S11)', async () => {
    const corporacion = await abrir();
    expect(corporacion.nativeElement.textContent).toContain('se usará «cuartel»');

    entidadActiva.set({ tipo: 'COFRADIA', nombreSede: 'Casa de la calle Don Gonzalo' });
    const cofradia = await abrir({
      ...CONFIG,
      tipo: 'COFRADIA',
      nombreSede: 'Casa de la calle Don Gonzalo',
    });
    expect(cofradia.nativeElement.textContent).toContain('se usará «casa hermandad»');
    const campo: HTMLInputElement = cofradia.nativeElement.querySelector(
      'input[formcontrolname="nombreSede"]',
    );
    expect(campo.value).toBe('Casa de la calle Don Gonzalo');
  });

  it('un nombre de sede vacío se envía como null para volver al del tipo', async () => {
    const fixture = await abrir({ ...CONFIG, nombreSede: 'Mi cuartel' });
    interna(fixture).formulario.patchValue({ nombreSede: '   ' });

    const guardado = interna(fixture).guardar();
    const peticion = backend.expectOne(API);
    expect((peticion.request.body as Record<string, unknown>)['nombreSede']).toBeNull();
    peticion.flush(CONFIG);
    await guardado;
  });

  it('la vista previa usa los colores escritos y, si no se leen bien, los de Mananta', async () => {
    const fixture = await abrir();
    expect(interna(fixture).vistaPrevia().primario).toBe('#1D3B6B');
    expect(interna(fixture).vistaPrevia().secundario).toBe(COLORES_POR_DEFECTO.secundario);

    interna(fixture).formulario.patchValue({ colorPrimario: '#FFFF00' });
    expect(interna(fixture).vistaPrevia().primario).toBe(COLORES_POR_DEFECTO.primario);
  });

  it('un error del servidor en un campo se muestra en ese campo', async () => {
    const fixture = await abrir();
    interna(fixture).formulario.patchValue({ acreedorSepa: 'ES00000G00000000' });

    const guardado = interna(fixture).guardar();
    backend.expectOne(API).flush(
      {
        error: 'validacion',
        campos: [{ campo: 'acreedorSepa', mensaje: 'Debe llevar el CIF de la entidad.' }],
      },
      { status: 422, statusText: 'Unprocessable' },
    );
    await guardado;
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Debe llevar el CIF de la entidad.');
  });

  it('activar un módulo es inmediato; desactivarlo pide confirmación', async () => {
    const fixture = await abrir();

    interna(fixture).alternarModulo('RESERVAS', true);
    const activar = backend.expectOne(`${API}/modulos/RESERVAS`);
    expect(activar.request.method).toBe('PUT');
    expect(activar.request.body).toEqual({ activo: true });
    activar.flush(CONFIG);
    await fixture.whenStable();
    expect(recargar).toHaveBeenCalledOnce();

    interna(fixture).alternarModulo('DONATIVOS', false);
    fixture.detectChanges();
    backend.expectNone(`${API}/modulos/DONATIVOS`);
    expect(fixture.nativeElement.querySelector('[role="alertdialog"]')).not.toBeNull();

    interna(fixture).confirmarDesactivar();
    const desactivar = backend.expectOne(`${API}/modulos/DONATIVOS`);
    expect(desactivar.request.body).toEqual({ activo: false });
    desactivar.flush(CONFIG);
    await fixture.whenStable();
  });

  it('con permiso solo de ver, el formulario es de consulta y no se guarda', async () => {
    permisos = ['CONFIGURACION:VER'];
    const fixture = await abrir();

    expect(interna(fixture).formulario.disabled).toBe(true);
    expect(fixture.nativeElement.querySelector('button[type="submit"]')).toBeNull();
    await interna(fixture).guardar();
    backend.expectNone(API);
  });

  it('cambiar la regla de antigüedad la envía sola y avisa de que se ha recalculado (S16)', async () => {
    const fixture = await abrir();
    expect(interna(fixture).reglaElegida.value).toBe('PERIODO_ACTUAL');

    interna(fixture).reglaElegida.setValue('SUMA_PERIODOS');
    const guardado = interna(fixture).guardarRegla();
    const peticion = backend.expectOne(`${API}/antiguedad`);
    expect(peticion.request.method).toBe('PUT');
    expect(peticion.request.body).toEqual({ regla: 'SUMA_PERIODOS' });
    peticion.flush({ ...CONFIG, reglaAntiguedad: 'SUMA_PERIODOS' });
    await guardado;
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('configuracion.regla_guardada');
  });

  it('con permiso solo de ver, la regla de antigüedad no se puede cambiar', async () => {
    permisos = ['CONFIGURACION:VER'];
    const fixture = await abrir();

    expect(interna(fixture).reglaElegida.disabled).toBe(true);
    await interna(fixture).guardarRegla();
    backend.expectNone(`${API}/antiguedad`);
  });
});
