import { CommonModule } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, ViewChild, inject, signal } from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { TimeoutError, finalize, timeout } from 'rxjs';
import { Usuario } from '../services/usuario';
import { FirmaCanvas } from '../firma/firma-canvas';

@Component({
  selector: 'app-registro',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, FirmaCanvas],
  templateUrl: './registro.html',
  styleUrl: './registro.scss',
})
export class RegistroComponent {
  private readonly fb = inject(FormBuilder);
  private readonly usuario = inject(Usuario);
  @ViewChild(FirmaCanvas) private firma?: FirmaCanvas;

  readonly form = this.fb.nonNullable.group({
    nombre: ['', Validators.required],
    apellidos: ['', Validators.required],
    email: ['', [Validators.required, Validators.email]],
    password: ['', [
      Validators.required,
      Validators.pattern(/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d)(?=.*[^A-Za-z0-9]).{8,}$/),
    ]],
    confirmPassword: ['', Validators.required],
    firmaPng: ['', Validators.required],
  }, { validators: this.passwordMatchValidator });

  readonly isSubmitting = signal(false);
  readonly successMessage = signal('');
  readonly errorMessage = signal('');

  passwordMatchValidator(control: AbstractControl): ValidationErrors | null {
    const password = control.get('password')?.value;
    const confirmPassword = control.get('confirmPassword')?.value;
    return !password || !confirmPassword || password === confirmPassword
      ? null
      : { passwordMismatch: true };
  }

  onSubmit(): void {
    if (this.isSubmitting()) return;
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    const value = this.form.getRawValue();
    this.isSubmitting.set(true);
    this.errorMessage.set('');
    this.successMessage.set('');
    this.usuario.register(value)
      .pipe(timeout(30_000), finalize(() => this.isSubmitting.set(false)))
      .subscribe({
        next: () => {
          this.successMessage.set('Revisa tu correo. Abre el enlace para abonar la cuota y activar tu cuenta.');
          this.form.reset();
          this.firma?.clear();
        },
        error: (error: unknown) => {
          const message = error instanceof HttpErrorResponse ? error.error?.message ?? error.error?.detail : undefined;
          this.errorMessage.set(error instanceof TimeoutError
            ? 'El registro tarda demasiado. Comprueba si te ha llegado el correo antes de volver a intentarlo.'
            : message ?? 'No se pudo completar el registro. Comprueba tus datos e inténtalo de nuevo.');
        },
      });
  }
}
