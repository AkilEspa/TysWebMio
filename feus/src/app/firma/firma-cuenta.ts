import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize, switchMap, timeout } from 'rxjs';
import { Usuario } from '../services/usuario';
import { FirmaCanvas } from './firma-canvas';

@Component({
  selector: 'app-firma-cuenta',
  standalone: true,
  imports: [FirmaCanvas],
  template: `
    <section class="firma" aria-label="Firma de la cuenta">
      @if (image(); as png) {
        <span>Tu firma</span>
        <img [src]="png" alt="Firma registrada de tu cuenta" />
      } @else if (loaded()) {
        @if (editing()) {
          <p>Dibuja la firma de tu cuenta con el dedo o el ratón.</p>
          <app-firma-canvas [disabled]="busy()" (firmaChange)="draft.set($event)" />
          <button type="button" (click)="save()" [disabled]="busy() || !draft()">Guardar firma</button>
          <button type="button" (click)="editing.set(false); draft.set('')" [disabled]="busy()">Cancelar</button>
        } @else {
          <button type="button" (click)="editing.set(true)">Añadir mi firma</button>
        }
      } @else if (error()) {
        <button type="button" (click)="load()">Volver a consultar</button>
      } @else {
        <span role="status">Consultando firma…</span>
      }
      @if (error()) { <p role="alert">{{ error() }}</p> }
    </section>
  `,
  styles: `
    .firma { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 14px; padding: 10px clamp(16px, 4vw, 30px); }
    img { display: block; width: 140px; max-width: 100%; height: auto; border: 1px solid #d5e0da; border-radius: 6px; }
    p, app-firma-canvas { width: 100%; margin: 0; }
    button { min-height: 38px; padding: 4px 10px; font: inherit; }
  `,
})
export class FirmaCuenta implements OnInit {
  private readonly users = inject(Usuario);
  private readonly destroyRef = inject(DestroyRef);
  readonly image = signal<string | null>(null);
  readonly loaded = signal(false);
  readonly editing = signal(false);
  readonly busy = signal(false);
  readonly draft = signal('');
  readonly error = signal('');

  ngOnInit(): void { this.load(); }

  load(): void {
    this.error.set('');
    this.users.consultarFirma().pipe(timeout(15_000), takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (result) => this.show(result?.firmaPng),
      error: () => this.error.set('No se pudo consultar tu firma.'),
    });
  }

  save(): void {
    if (this.busy() || !this.draft()) return;
    this.busy.set(true);
    this.error.set('');
    this.users.guardarFirma(this.draft()).pipe(
      switchMap(() => this.users.consultarFirma()),
      timeout(15_000),
      takeUntilDestroyed(this.destroyRef),
      finalize(() => this.busy.set(false)),
    ).subscribe({
      next: (result) => this.show(result?.firmaPng),
      error: (error) => {
        if (error.status === 409) this.load();
        else this.error.set(error.error?.message ?? 'No se pudo guardar tu firma.');
      },
    });
  }

  private show(png?: string): void {
    this.image.set(png ? `data:image/png;base64,${png}` : null);
    this.loaded.set(true);
    this.editing.set(false);
    this.draft.set('');
  }
}
