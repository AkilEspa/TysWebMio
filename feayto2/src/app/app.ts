import { CommonModule } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectorRef, Component, EventEmitter, inject, OnInit, Output } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, finalize } from 'rxjs';
import * as QRCode from 'qrcode';
import { Usuario } from './services/usuario';
import { CrearVehiculosComponent } from './crear-vehiculos/crear-vehiculos.component';
import { UbicarEstacionComponent } from './estaciones/ubicar-estacion.component';
import { MapaComponent } from './mapa/mapa.component';
import { GestionarVehiculosComponent } from './vehiculos/gestionar-vehiculos.component';
import { Payments } from './payments/payments';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, RouterLink],
  template: `
    <section class="login">
      <div class="section-heading">
        @if (twoFactorStep === 'none') {
          <p class="eyebrow">Bienvenido de nuevo</p>
          <h1>Inicia sesión</h1>
          <p>Accede a tu espacio de gestión municipal.</p>
        } @else if (twoFactorStep === 'setup') {
          <p class="eyebrow">Protege tu cuenta</p>
          <h1>Activa el doble factor</h1>
          <p>Es obligatorio configurar una aplicación de autenticación antes de iniciar sesión.</p>
        } @else {
          <p class="eyebrow">Verificación adicional</p>
          <h1>Introduce el código 2FA</h1>
          <p>Usa el código de seis dígitos de tu aplicación de autenticación.</p>
        }
      </div>

      @if (twoFactorStep === 'none') {
        <form [formGroup]="loginForm" (ngSubmit)="onSubmit()" novalidate>
          <div class="form-group">
            <label for="login-email">Correo electrónico</label>
            <input
              id="login-email"
              type="email"
              formControlName="email"
              autocomplete="email"
              placeholder="nombre@ayuntamiento.es"
              [class.invalid]="loginForm.controls.email.invalid && loginForm.controls.email.touched"
              [attr.aria-invalid]="loginForm.controls.email.invalid && loginForm.controls.email.touched"
            >
            @if (loginForm.controls.email.invalid && loginForm.controls.email.touched) {
              <span class="error-msg">Introduce un correo electrónico válido.</span>
            }
          </div>

          <div class="form-group">
            <label for="login-password">Contraseña</label>
            <input
              id="login-password"
              type="password"
              formControlName="password"
              autocomplete="current-password"
              placeholder="Escribe tu contraseña"
              [class.invalid]="loginForm.controls.password.invalid && loginForm.controls.password.touched"
              [attr.aria-invalid]="loginForm.controls.password.invalid && loginForm.controls.password.touched"
            >
            @if (loginForm.controls.password.invalid && loginForm.controls.password.touched) {
              <span class="error-msg">La contraseña es obligatoria.</span>
            }
          </div>

          <button type="submit" class="btn-submit" [disabled]="isSubmitting">
            @if (isSubmitting) {
              <span class="spinner" role="status" aria-label="Iniciando sesión"></span>
            } @else {
              <span>Iniciar sesión</span>
            }
          </button>
        </form>
        <p><a routerLink="/recuperar-contrasena">¿Has olvidado la contraseña?</a></p>
      } @else if (twoFactorStep === 'setup') {
        @if (activationUrl) {
          <div class="two-factor-setup">
            <p>Escanea este código QR con Google Authenticator u otra aplicación compatible.</p>
            @if (qrCodeDataUrl) {
              <img class="two-factor-qr" [src]="qrCodeDataUrl" alt="Código QR para configurar el doble factor">
            }
            <p class="otp-auth-url">Si no puedes escanearlo, usa esta clave de configuración:</p>
            <code>{{ activationUrl }}</code>
            <form [formGroup]="twoFactorForm" (ngSubmit)="verifyCode()" novalidate>
              <div class="form-group">
                <label for="setup-code">Código de verificación</label>
                <input id="setup-code" type="text" inputmode="numeric" autocomplete="one-time-code"
                  formControlName="code" maxlength="6" placeholder="123456">
                @if (twoFactorForm.controls.code.invalid && twoFactorForm.controls.code.touched) {
                  <span class="error-msg">Introduce un código de seis dígitos.</span>
                }
              </div>
              <button type="submit" class="btn-submit" [disabled]="isSubmitting">Confirmar y activar</button>
            </form>
          </div>
        } @else {
          <p class="error-message" role="alert">
            No se recibió la configuración del autenticador. Vuelve a iniciar sesión para intentarlo de nuevo.
          </p>
        }
        <button type="button" class="btn-secondary" (click)="backToLogin()">Volver al inicio de sesión</button>
      } @else {
        <form [formGroup]="twoFactorForm" (ngSubmit)="verifyCode()" novalidate>
          <div class="form-group">
            <label for="login-code">Código de verificación</label>
            <input id="login-code" type="text" inputmode="numeric" autocomplete="one-time-code"
              formControlName="code" maxlength="6" placeholder="123456">
            @if (twoFactorForm.controls.code.invalid && twoFactorForm.controls.code.touched) {
              <span class="error-msg">Introduce un código de seis dígitos.</span>
            }
          </div>
          <button type="submit" class="btn-submit" [disabled]="isSubmitting">Verificar código</button>
        </form>
        <button type="button" class="btn-secondary" (click)="backToLogin()">Volver al inicio de sesión</button>
      }

      @if (successMessage) {
        <p class="success-message" role="status">{{ successMessage }}</p>
      }
      @if (errorMessage) {
        <p class="error-message" role="alert">{{ errorMessage }}</p>
      }
    </section>
  `,
  styleUrl: './app.css',
})
export class LoginComponent {
  private readonly cdr = inject(ChangeDetectorRef);
  private readonly fb = inject(FormBuilder);
  private readonly usuarioService = inject(Usuario);
  private readonly router = inject(Router);

  readonly loginForm = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', Validators.required],
  });
  readonly twoFactorForm = this.fb.nonNullable.group({
    code: ['', [Validators.required, Validators.pattern(/^\d{6}$/)]],
  });
  twoFactorStep: 'none' | 'setup' | 'login' = 'none';
  activationUrl = '';
  qrCodeDataUrl = '';
  isSubmitting = false;
  successMessage = '';
  errorMessage = '';

  @Output() authenticated = new EventEmitter<void>();

  onSubmit(): void {
    if (this.isSubmitting) {
      return;
    }

    if (this.loginForm.invalid) {
      this.loginForm.markAllAsTouched();
      return;
    }

    this.isSubmitting = true;
    this.errorMessage = '';
    this.successMessage = '';

    this.usuarioService.login(this.loginForm.getRawValue())
      .pipe(finalize(() => this.finishSubmission()))
      .subscribe({
        next: (response) => {
          if (response.status === 'AUTHENTICATED') {
            this.completeLogin();
            return;
          }
          this.twoFactorStep = response.status === 'SETUP_REQUIRED' ? 'setup' : 'login';
          if (response.status === 'SETUP_REQUIRED') {
            if (!response.activationUrl?.startsWith('otpauth://totp/')) {
              this.errorMessage = 'El servidor no devolvió una configuración válida para el autenticador.';
              return;
            }
            this.activationUrl = response.activationUrl;
            this.renderQrCode(response.activationUrl);
          }
          this.successMessage = response.status === 'SETUP_REQUIRED'
            ? 'Antes de continuar, activa el doble factor de autenticación.'
            : 'Han pasado 15 días desde la última verificación. Introduce un código de tu aplicación.';
        },
        error: (err: HttpErrorResponse) => {
          this.errorMessage = typeof err.error === 'string'
            ? err.error
            : err.error?.message
              ?? err.error?.detail
              ?? 'No se ha podido iniciar sesión. Comprueba tus credenciales y que la cuenta esté confirmada.';
        },
      });
  }

  private async renderQrCode(url: string): Promise<void> {
    try {
      this.qrCodeDataUrl = await QRCode.toDataURL(url, { width: 240, margin: 1 });
    } catch {
      this.errorMessage = 'No se pudo generar el código QR. Usa la clave de configuración mostrada.';
    } finally {
      this.cdr.markForCheck();
    }
  }

  verifyCode(): void {
    if (this.isSubmitting) {
      return;
    }
    if (this.twoFactorForm.invalid) {
      this.twoFactorForm.markAllAsTouched();
      return;
    }

    this.isSubmitting = true;
    this.errorMessage = '';
    this.usuarioService.verify2FACode({
      ...this.loginForm.getRawValue(),
      ...this.twoFactorForm.getRawValue(),
    })
      .pipe(finalize(() => this.finishSubmission()))
      .subscribe({
        next: (response) => {
          if (response.status === 'AUTHENTICATED') {
            this.completeLogin();
          }
        },
        error: (err: HttpErrorResponse) => {
          this.errorMessage = this.getErrorMessage(err);
        },
      });
  }

  backToLogin(): void {
    this.twoFactorStep = 'none';
    this.activationUrl = '';
    this.qrCodeDataUrl = '';
    this.twoFactorForm.reset();
    this.errorMessage = '';
    this.successMessage = '';
  }

  private getErrorMessage(err: HttpErrorResponse): string {
    return typeof err.error === 'string'
      ? err.error
      : err.error?.message
        ?? err.error?.detail
        ?? 'No se pudo completar la solicitud. Comprueba tus credenciales e inténtalo de nuevo.';
  }

  private completeLogin(): void {
    this.usuarioService.autoLogin().pipe(finalize(() => this.cdr.markForCheck())).subscribe({
      next: (session) => {
        if (!session) {
          this.errorMessage = 'No se pudo validar la sesión iniciada. Vuelve a intentarlo.';
          return;
        }
        this.authenticated.emit();
        this.router.navigateByUrl('/menu');
      },
      error: (err: HttpErrorResponse) => {
        this.errorMessage = this.getErrorMessage(err);
      },
    });
  }

  private finishSubmission(): void {
    this.isSubmitting = false;
    this.cdr.markForCheck();
  }
}

@Component({
  selector: 'app-menu',
  standalone: true,
  imports: [
    CommonModule,
    CrearVehiculosComponent,
    UbicarEstacionComponent,
    GestionarVehiculosComponent,
    MapaComponent,
    Payments,
  ],
  template: `
    <section class="portal-home" aria-labelledby="portal-title">
      @if (session$ | async; as session) {
        <p class="eyebrow">Sesión iniciada</p>
        <p class="welcome-message">Hola, {{ session.nombre }}</p>
      }
      <h1 id="portal-title">Opciones</h1>
      <ol class="portal-options">
        <li><button type="button" (click)="selectOption(1)">Crear vehículos</button></li>
        <li><button type="button" (click)="selectOption(2)">Cargar municipio</button></li>
        <li><button type="button" (click)="selectOption(3)">Ubicar estación</button></li>
        <li><button type="button" (click)="selectOption(4)">Gestionar vehículos</button></li>
        <li><button type="button" (click)="selectOption(5)">Gestionar tráfico</button></li>
        <li><button type="button" (click)="selectOption(6)">Comprar bicicletas</button></li>
      </ol>
      @if (selectedOption === 1) {
        <app-crear-vehiculos></app-crear-vehiculos>
      } @else if (selectedOption === 2) {
        <app-ubicar-estacion [soloCarga]="true"></app-ubicar-estacion>
      } @else if (selectedOption === 3) {
        <app-ubicar-estacion></app-ubicar-estacion>
      } @else if (selectedOption === 4) {
        <app-gestionar-vehiculos></app-gestionar-vehiculos>
      } @else if (selectedOption === 5) {
        @defer (when selectedOption === 5) {
          <app-mapa></app-mapa>
        } @placeholder {
          <p class="loading-message" role="status">Preparando el mapa…</p>
        }
      } @else if (selectedOption === 6) {
        <app-payments></app-payments>
      }
      @if (errorMessage) {
        <p class="error-message" role="alert">{{ errorMessage }}</p>
      }
      <button type="button" class="btn-submit" (click)="logout()" [disabled]="isLoggingOut">
        @if (isLoggingOut) {
          <span class="spinner" role="status" aria-label="Cerrando sesión"></span>
        } @else {
          <span>Cerrar sesión</span>
        }
      </button>
    </section>
  `,
  styleUrl: './app.css',
})
export class MenuComponent {
  private readonly usuario = inject(Usuario);
  private readonly router = inject(Router);

  readonly session$ = this.usuario.session$;
  selectedOption = 0;
  isLoggingOut = false;
  errorMessage = '';

  selectOption(option: number): void {
    this.selectedOption = option;
  }

  logout(): void {
    if (this.isLoggingOut) {
      return;
    }
    this.isLoggingOut = true;
    this.errorMessage = '';
    this.usuario.logout()
      .pipe(finalize(() => this.isLoggingOut = false))
      .subscribe({
        next: () => this.router.navigateByUrl('/login'),
        error: (error: HttpErrorResponse) => {
          this.errorMessage = typeof error.error === 'string'
            ? error.error
            : error.error?.message ?? 'No se pudo cerrar la sesión. Inténtalo de nuevo.';
        },
      });
  }
}

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [CommonModule, RouterOutlet, RouterLink, RouterLinkActive],
  templateUrl: './app.html',
  styleUrl: './app.css',
})
export class App implements OnInit {
  private readonly usuarioService = inject(Usuario);
  private readonly router = inject(Router);

  registrationConfirmed = false;
  isConfirmingRegistration = false;
  confirmationErrorMessage = '';
  isAuthRoute = false;
  readonly sessionLoading$ = this.usuarioService.sessionLoading$;

  ngOnInit(): void {
    this.usuarioService.autoLogin().subscribe({
      error: (error: HttpErrorResponse) => {
        this.confirmationErrorMessage = this.getErrorMessage(error);
      },
    });
    this.updateAuthRoute(this.router.url);
    this.router.events.pipe(filter((event) => event instanceof NavigationEnd))
      .subscribe((event) => this.updateAuthRoute(event.urlAfterRedirects));

    const url = new URL(window.location.href);
    this.registrationConfirmed = url.searchParams.get('confirmation') === 'success';
    const token = url.searchParams.get('confirmToken');

    if (!token) {
      return;
    }

    url.searchParams.delete('confirmToken');
    window.history.replaceState({}, '', `${url.pathname}${url.search}${url.hash}`);
    this.isConfirmingRegistration = true;

    this.usuarioService.confirmRegistration(token)
      .pipe(finalize(() => this.isConfirmingRegistration = false))
      .subscribe({
        next: () => {
          this.registrationConfirmed = true;
          this.router.navigateByUrl('/login');
        },
        error: (err: HttpErrorResponse) => {
          this.confirmationErrorMessage = typeof err.error === 'string'
            ? err.error
            : err.error?.message
              ?? err.error?.detail
              ?? 'No se pudo confirmar la cuenta. El enlace puede haber caducado o ya haber sido utilizado.';
        },
      });
  }

  private updateAuthRoute(url: string): void {
    const path = url.split(/[?#]/)[0];
    this.isAuthRoute = ['/login', '/registro', '/recuperar-contrasena', '/nueva-contrasena'].includes(path);
  }

  private getErrorMessage(error: HttpErrorResponse): string {
    return typeof error.error === 'string'
      ? error.error
      : error.error?.message ?? 'No se pudo validar la sesión. Comprueba que el servicio de usuarios está disponible.';
  }
}
