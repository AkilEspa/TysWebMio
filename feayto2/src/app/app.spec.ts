import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideHttpClient } from '@angular/common/http';
import { provideRouter, Router } from '@angular/router';
import { BehaviorSubject, Observable, of } from 'rxjs';
import { vi } from 'vitest';
import { App, LoginComponent } from './app';
import { routes } from './app.routes';
import { Usuario, SessionUser } from './services/usuario';
import { VehiculoService } from './services/vehiculo.service';
import { MunicipioService } from './services/municipio.service';
import { PaymentService } from './services/payments';

describe('App authentication routes', () => {
  let session: BehaviorSubject<SessionUser | null>;
  let municipalityLoaded: boolean;
  let usuario: {
    autoLogin: ReturnType<typeof vi.fn>;
    session$: BehaviorSubject<SessionUser | null>;
    sessionLoading$: Observable<boolean>;
    confirmRegistration: ReturnType<typeof vi.fn>;
    login: ReturnType<typeof vi.fn>;
    verify2FACode: ReturnType<typeof vi.fn>;
    register: ReturnType<typeof vi.fn>;
    logout: ReturnType<typeof vi.fn>;
  };

  beforeEach(async () => {
    municipalityLoaded = false;
    session = new BehaviorSubject<SessionUser | null>(null);
    usuario = {
      autoLogin: vi.fn(() => of(session.value)),
      session$: session,
      sessionLoading$: of(false),
      confirmRegistration: vi.fn(() => of('Cuenta confirmada')),
      login: vi.fn(() => of({ status: 'CODE_REQUIRED', token: null, activationUrl: null })),
      verify2FACode: vi.fn(() => of({ status: 'AUTHENTICATED', token: null, activationUrl: null })),
      register: vi.fn(() => of({})),
      logout: vi.fn(() => {
        session.next(null);
        return of(undefined);
      }),
    };

    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideHttpClient(),
        provideRouter(routes),
        { provide: Usuario, useValue: usuario },
        {
          provide: VehiculoService,
          useValue: {
            getVehiculos: () => of([]),
            getFlota: () => of([]),
            createVehicles: () => of(undefined),
          },
        },
        {
          provide: PaymentService,
          useValue: { price: () => of({ unitPriceInCents: 120000 }), current: () => of(null) },
        },
        {
          provide: MunicipioService,
          useValue: {
            getEstado: () => of({ cargado: municipalityLoaded, totalPuntos: municipalityLoaded ? 1 : 0 }),
            getPuntos: () => of({ puntos: [], pagina: 0, totalPaginas: 0, totalPuntos: 0 }),
            setEstacion: () => of(undefined),
            getEstaciones: () => of([]),
          },
        },
      ],
    }).compileComponents();
  });

  async function navigateTo(path: string) {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await TestBed.inject(Router).navigateByUrl(path);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('renders login and registration as separate routes', async () => {
    let fixture = await navigateTo('/login');
    expect(fixture.nativeElement.querySelector('app-login input[type="email"]')).toBeTruthy();
    expect(fixture.nativeElement.querySelector('a[routerlink="/registro"]')).toBeTruthy();

    fixture = await navigateTo('/registro');
    expect(fixture.nativeElement.querySelector('app-registro input#nombre')).toBeTruthy();
  });

  it('redirects unauthenticated users away from the private menu', async () => {
    const fixture = await navigateTo('/menu');

    expect(TestBed.inject(Router).url).toBe('/login');
    expect(fixture.nativeElement.querySelector('app-menu')).toBeFalsy();
  });

  it('shows the account name and logs out from the protected menu', async () => {
    session.next({ nombre: 'María', municipio: 'Ciudad Real' });
    usuario.autoLogin.mockImplementation(() => of(session.value));
    const fixture = await navigateTo('/menu');

    expect(fixture.nativeElement.querySelector('.welcome-message')?.textContent).toContain('Hola, María');
    expect(fixture.nativeElement.querySelector('.portal-options')).toBeTruthy();

    const municipalButton = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.portal-options button'),
    ).find((button) => button.textContent?.includes('Cargar municipio'));
    municipalButton?.click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('app-ubicar-estacion button')?.textContent)
      .toContain('Cargar municipio');

    municipalityLoaded = true;
    const stationsButton = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.portal-options button'),
    ).find((button) => button.textContent?.includes('Ubicar estación'));
    stationsButton?.click();
    fixture.detectChanges();
    const existingButton = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('app-ubicar-estacion button'),
    ).find((button) => button.textContent?.includes('Ver estaciones existentes'));
    existingButton?.click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('app-ubicar-estaciones')).toBeTruthy();

    const fleetButton = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.portal-options button'),
    ).find((button) => button.textContent?.includes('Gestionar vehículos'));
    fleetButton?.click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('app-gestionar-vehiculos')).toBeTruthy();

    const purchaseButton = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.portal-options button'),
    ).find((button) => button.textContent?.includes('Comprar bicicletas'));
    expect(purchaseButton).toBeTruthy();
    purchaseButton?.click();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('app-payments input#quantity')).toBeTruthy();

    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('.portal-home > .btn-submit')?.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(usuario.logout).toHaveBeenCalled();
    expect(TestBed.inject(Router).url).toBe('/login');
  });

  it('renders the required 2FA setup after login when none is configured', async () => {
    const setupUrl = 'otpauth://totp/TySWeb:usuario%40municipio.es?secret=ABC&issuer=TySWeb';
    usuario.login.mockReturnValue(of({
      status: 'SETUP_REQUIRED',
      token: null,
      activationUrl: setupUrl,
    }));
    const fixture = await navigateTo('/login');
    const login = fixture.debugElement.query(By.directive(LoginComponent)).componentInstance as LoginComponent;
    login.loginForm.setValue({ email: 'usuario@municipio.es', password: 'Clave123!' });
    login.onSubmit();
    fixture.detectChanges();

    expect(login.activationUrl).toBe(setupUrl);
    expect(fixture.nativeElement.querySelector('.two-factor-setup')).toBeTruthy();
  });
});
