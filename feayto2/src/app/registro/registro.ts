import { CommonModule } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { TimeoutError, finalize, timeout } from 'rxjs';
import { Usuario } from '../services/usuario';

@Component({
  selector: 'app-registro',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule],
  templateUrl: './registro.html',
  styleUrl: './registro.css',
})
export class Registro {
  private readonly fb = inject(FormBuilder);
  private readonly usuarioService = inject(Usuario);

  registroForm: FormGroup;
  readonly successMessage = signal('');
  readonly errorMessage = signal('');
  readonly isSubmitting = signal(false);

  constructor() {
    this.registroForm = this.fb.group({
      nombre: ['', Validators.required],
      apellidos: ['', Validators.required],
      email: ['', [Validators.required, Validators.email]],
      municipio: ['', Validators.required],
      latitud: [0, [Validators.required, Validators.min(-90), Validators.max(90)]],
      longitud: [0, [Validators.required, Validators.min(-180), Validators.max(180)]],
      password: [
        '',
        [
          Validators.required,
          Validators.pattern(/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d)(?=.*[^A-Za-z\d\s]).{8,}$/),
        ],
      ],
      confirmPassword: ['', Validators.required],
    }, { validators: this.passwordMatchValidator });
  }

  passwordMatchValidator(control: AbstractControl): ValidationErrors | null {
    const password = control.get('password')?.value;
    const confirmPassword = control.get('confirmPassword')?.value;

    if (!password || !confirmPassword) {
      return null;
    }

    return password === confirmPassword ? null : { passwordMismatch: true };
  }

  get f() {
    return this.registroForm.controls;
  }

  onSubmit(): void {
    if (this.isSubmitting()) {
      return;
    }

    if (this.registroForm.invalid) {
      this.registroForm.markAllAsTouched();
      return;
    }

    const formValue = {
      ...this.registroForm.value,
      latitud: Number(this.registroForm.value.latitud),
      longitud: Number(this.registroForm.value.longitud),
    };

    this.isSubmitting.set(true);
    this.errorMessage.set('');
    this.successMessage.set('');

    this.usuarioService.register(formValue)
      .pipe(timeout(45_000), finalize(() => this.isSubmitting.set(false)))
      .subscribe({
        next: () => {
          this.successMessage.set('Registro enviado. Abre el enlace de confirmación que te hemos enviado por correo.');
          this.errorMessage.set('');
          this.registroForm.reset({ latitud: 0, longitud: 0 });
        },
        error: (err: unknown) => {
          const message = err instanceof HttpErrorResponse ? err.error?.message ?? err.error?.detail : undefined;
          this.errorMessage.set(err instanceof TimeoutError
            ? 'El registro tarda demasiado. Comprueba si te ha llegado el correo antes de volver a intentarlo.'
            : message ?? 'No se pudo completar el registro. Comprueba el servicio y vuelve a intentarlo.');
          this.successMessage.set('');
        },
      });
  }
}
