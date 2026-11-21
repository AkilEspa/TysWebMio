import { Location } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectorRef, Component, inject, OnInit } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { finalize, timeout } from 'rxjs';
import { Usuario } from '../services/usuario';

const invalidLink = 'El enlace no es válido o ha caducado. Solicita uno nuevo.';

@Component({
  standalone: true,
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './password-recovery.html',
  styleUrl: './password-recovery.css',
})
export class PasswordRecoveryComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly location = inject(Location);
  private readonly usuario = inject(Usuario);
  private readonly fb = inject(FormBuilder);
  private readonly cdr = inject(ChangeDetectorRef);
  private readonly token = new URLSearchParams(this.route.snapshot.fragment ?? '').get('token');

  readonly isReset = this.route.snapshot.data['reset'] === true;
  readonly emailForm = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
  });
  readonly passwordForm = this.fb.nonNullable.group({
    password: ['', [
      Validators.required,
      Validators.pattern(/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d)(?=.*[^A-Za-z0-9]).{8,}$/),
      (control: AbstractControl) => new TextEncoder().encode(control.value).length > 72 ? { tooLong: true } : null,
    ]],
    confirmPassword: ['', Validators.required],
  }, {
    validators: (form) => form.value.password === form.value.confirmPassword ? null : { mismatch: true },
  });

  linkValid = !!this.token;
  submitting = false;
  successMessage = '';
  errorMessage = '';

  ngOnInit(): void {
    if (this.isReset && this.token) {
      this.location.replaceState('/nueva-contrasena');
    }
  }

  requestLink(): void {
    if (this.submitting) return;
    if (this.emailForm.invalid) {
      this.emailForm.markAllAsTouched();
      return;
    }

    this.submitting = true;
    this.errorMessage = '';
    this.usuario.requestPasswordRecovery(this.emailForm.getRawValue().email)
      .pipe(timeout(15_000), finalize(() => this.finishRequest()))
      .subscribe({
        next: () => {
          this.emailForm.reset();
          this.successMessage = 'Si existe una cuenta activa con ese correo, recibirás un enlace para cambiar la contraseña.';
        },
        error: () => {
          this.errorMessage = 'No se pudo solicitar el enlace. Inténtalo de nuevo.';
        },
      });
  }

  changePassword(): void {
    if (this.submitting || !this.linkValid || !this.token) return;
    if (this.passwordForm.invalid) {
      this.passwordForm.markAllAsTouched();
      return;
    }

    const { password, confirmPassword } = this.passwordForm.getRawValue();
    this.submitting = true;
    this.errorMessage = '';
    this.usuario.resetPassword(this.token, password, confirmPassword)
      .pipe(timeout(15_000), finalize(() => this.finishRequest()))
      .subscribe({
        next: () => {
          this.passwordForm.reset();
          this.successMessage = 'Contraseña actualizada. Ya puedes iniciar sesión.';
        },
        error: (error: HttpErrorResponse) => {
          if (error.status === 410) {
            this.linkValid = false;
            this.passwordForm.reset();
            return;
          }
          this.errorMessage = error.error?.message ?? 'No se pudo actualizar la contraseña. Inténtalo de nuevo.';
        },
      });
  }

  readonly invalidLinkMessage = invalidLink;

  private finishRequest(): void {
    this.submitting = false;
    this.cdr.markForCheck();
  }
}
