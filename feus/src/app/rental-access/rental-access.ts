import { CurrencyPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectorRef, Component, DestroyRef, ElementRef, EventEmitter, OnDestroy, OnInit, Output, ViewChild, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { firstValueFrom, timeout } from 'rxjs';
import { environment } from '../../environments/environment';
import { PaymentService, RentalAccess } from '../services/payments';

interface StripeCard {
  mount(element: HTMLElement): void;
  destroy(): void;
  on(event: 'change', handler: (event: { complete: boolean; error?: { message: string } }) => void): void;
}

interface StripeClient {
  elements(): { create(type: 'card'): StripeCard };
  confirmCardPayment(secret: string, data: { payment_method: { card: StripeCard } }):
    Promise<{ error?: { message: string }; paymentIntent?: { status: string } }>;
}

declare const Stripe: (key: string) => StripeClient;

@Component({
  selector: 'app-rental-access',
  standalone: true,
  imports: [CurrencyPipe, FormsModule, RouterLink],
  templateUrl: './rental-access.html',
  styleUrl: './rental-access.scss',
})
export class RentalAccessComponent implements OnInit, OnDestroy {
  private readonly payments = inject(PaymentService);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private readonly cdr = inject(ChangeDetectorRef);
  @ViewChild('cardElement', { static: true }) private cardElement!: ElementRef<HTMLDivElement>;
  @Output() readonly accessChanged = new EventEmitter<RentalAccess>();

  readonly registration = this.route.snapshot.data['registration'] === true;
  readonly token = this.registration
    ? new URLSearchParams(this.route.snapshot.fragment ?? '').get('token') ?? undefined
    : undefined;
  readonly access = signal<RentalAccess | null>(null);
  readonly busy = signal(false);
  readonly checkout = signal<string | null>(null);
  readonly cardComplete = signal(false);
  readonly error = signal('');
  readonly message = signal('');
  private stripe?: StripeClient;
  private card?: StripeCard;

  ngOnInit(): void {
    if (!this.registration) void this.loadAccess();
  }

  ngOnDestroy(): void {
    this.card?.destroy();
  }

  async loadAccess(): Promise<void> {
    await this.run(async () => {
      const access = await firstValueFrom(this.payments.getRentalAccess().pipe(timeout(15_000)));
      this.applyAccess(access);
    }, 'No se pudo consultar la cuota de alta.');
  }

  async prepare(): Promise<void> {
    if (this.registration && !this.token) return;
    await this.run(async () => {
      const access = await firstValueFrom(this.payments.prepareRentalAccess(this.token).pipe(
        timeout(20_000), takeUntilDestroyed(this.destroyRef),
      ), { defaultValue: null });
      if (!access) return;
      this.applyAccess(access);
      this.checkout.set(access.clientSecret);
      if (access.clientSecret) {
        this.cdr.detectChanges();
        this.mountCard();
      } else if (!access.paid) {
        this.message.set('Stripe está procesando el pago. Puedes comprobarlo de nuevo.');
      }
    }, 'No se pudo preparar el pago. Vuelve a intentarlo.');
  }

  async pay(): Promise<void> {
    const secret = this.checkout();
    const stripe = this.stripe;
    const card = this.card;
    if (!secret || !stripe || !card || !this.cardComplete()) return;
    await this.run(async () => {
      const result = await stripe.confirmCardPayment(secret, { payment_method: { card } });
      if (result.error) {
        this.error.set(result.error.message);
        return;
      }
      this.checkout.set(null);
      if (result.paymentIntent?.status === 'succeeded') {
        const access = await firstValueFrom(this.payments.confirmRentalAccess(this.token).pipe(timeout(20_000)));
        this.applyAccess(access);
      } else {
        this.message.set('Stripe está procesando el pago. Puedes comprobarlo de nuevo.');
      }
    }, 'No se pudo verificar el pago. Pulsa «Comprobar pago» para recuperar el resultado.');
  }

  private applyAccess(access: RentalAccess): void {
    this.access.set(access);
    this.accessChanged.emit(access);
  }

  private mountCard(): void {
    if (this.card) return;
    if (!environment.stripePublishableKey || typeof Stripe === 'undefined') {
      this.error.set('No se pudo cargar el formulario de Stripe.');
      return;
    }
    this.stripe = Stripe(environment.stripePublishableKey);
    this.card = this.stripe.elements().create('card');
    this.card.on('change', ({ complete, error }) => {
      this.cardComplete.set(complete);
      this.error.set(error?.message ?? '');
    });
    this.card.mount(this.cardElement.nativeElement);
  }

  private async run(action: () => Promise<void>, fallback: string): Promise<void> {
    if (this.busy()) return;
    this.busy.set(true);
    this.error.set('');
    this.message.set('');
    try {
      await action();
    } catch (error) {
      this.error.set(error instanceof HttpErrorResponse ? error.error?.message ?? fallback : fallback);
    } finally {
      this.busy.set(false);
    }
  }
}
