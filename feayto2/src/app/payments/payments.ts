import { ChangeDetectorRef, Component, ElementRef, OnDestroy, OnInit, ViewChild, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { FormsModule } from '@angular/forms';
import { firstValueFrom, forkJoin } from 'rxjs';
import { environment } from '../../environments/environment';
import { PaymentService, Purchase } from '../services/payments';

interface StripeCardElement {
  mount(element: HTMLElement): void;
  on(event: 'change', handler: (event: { complete: boolean; error?: { message: string } }) => void): void;
  destroy(): void;
}

interface StripeClient {
  elements(): { create(type: 'card'): StripeCardElement };
  confirmCardPayment(clientSecret: string, paymentData: { payment_method: { card: StripeCardElement } }): Promise<{
    error?: { message: string };
    paymentIntent?: { status: string };
  }>;
}

declare const Stripe: (publishableKey: string) => StripeClient;

@Component({
  selector: 'app-payments',
  standalone: true,
  imports: [FormsModule],
  styleUrl: './payments.css',
  templateUrl: './payments.html',
})
export class Payments implements OnInit, OnDestroy {
  @ViewChild('cardElement', { static: true })
  private cardElement!: ElementRef<HTMLDivElement>;

  private readonly service = inject(PaymentService);
  private readonly changeDetector = inject(ChangeDetectorRef);
  private stripe?: StripeClient;
  private card?: StripeCardElement;
  private destroyed = false;

  readonly purchase = signal<Purchase | null>(null);
  readonly unitPrice = signal<number | null>(null);
  readonly clientSecret = signal<string | null>(null);
  readonly authorized = signal(false);
  readonly cardComplete = signal(false);
  readonly busy = signal(false);
  readonly errorMessage = signal('');
  quantity = 1;

  ngOnInit(): void {
    void this.loadCheckout();
  }

  ngOnDestroy(): void {
    this.destroyed = true;
    this.clearCard();
  }

  async loadCheckout(): Promise<void> {
    await this.run(async () => {
      const { price, current } = await firstValueFrom(forkJoin({
        price: this.service.price(),
        current: this.service.current(),
      }));
      this.unitPrice.set(price.unitPriceInCents);
      this.purchase.set(current);
    }, 'No se pudo cargar la información de compra.');
  }

  async startPayment(): Promise<void> {
    if (!Number.isInteger(this.quantity) || this.quantity < 1 || this.quantity > 100) {
      this.errorMessage.set('Selecciona entre 1 y 100 bicicletas.');
      return;
    }
    await this.run(async () => {
      this.requireStripe();
      const reservation = await firstValueFrom(this.service.reserve(this.quantity));
      this.purchase.set(reservation);
      if (reservation.state === 'RESERVED') await this.prepare(reservation);
    }, 'No se pudo reservar la cantidad seleccionada.');
  }

  async resumePayment(): Promise<void> {
    const reservation = this.purchase();
    if (reservation?.state !== 'RESERVED') return;
    await this.run(() => this.prepare(reservation), 'No se pudo preparar el pago de la reserva.');
  }

  private async prepare(reservation: Purchase): Promise<void> {
    const form = await firstValueFrom(this.service.prepare(reservation.id));
    this.authorized.set(form.authorized);
    this.clientSecret.set(form.clientSecret);
    if (form.clientSecret && !form.authorized && !this.destroyed) {
      this.changeDetector.detectChanges();
      this.mountCard();
    }
  }

  async pay(): Promise<void> {
    const reservation = this.purchase();
    const stripe = this.stripe;
    const card = this.card;
    const secret = this.clientSecret();
    if (reservation?.state !== 'RESERVED' || !secret || !stripe || !card || !this.cardComplete()) return;

    await this.run(async () => {
      const result = await stripe.confirmCardPayment(secret, { payment_method: { card } });
      if (result.error) {
        this.errorMessage.set(result.error.message);
        return;
      }
      if (result.paymentIntent?.status !== 'requires_capture' && result.paymentIntent?.status !== 'succeeded') {
        this.errorMessage.set('Stripe todavía está procesando la autorización. Vuelve a consultar el pago.');
        this.clearCard();
        return;
      }
      this.authorized.set(true);
      await this.finalize(reservation.id);
    }, 'No se pudo completar la compra. Puedes consultar la misma reserva.');
  }

  async confirm(): Promise<void> {
    const reservation = this.purchase();
    if (!reservation) return;
    await this.run(() => this.finalize(reservation.id), 'No se pudo confirmar la compra. Puedes volver a intentarlo.');
  }

  async cancel(): Promise<void> {
    const reservation = this.purchase();
    if (reservation?.state !== 'RESERVED') return;
    await this.run(async () => {
      await firstValueFrom(this.service.cancel(reservation.id));
      this.expireCheckout();
      this.errorMessage.set('');
    }, 'No se pudo cancelar la reserva.');
  }

  formatEuro(amountInCents: number): string {
    return new Intl.NumberFormat('es-ES', { style: 'currency', currency: 'EUR' }).format(amountInCents / 100);
  }

  formatExpiry(expiresAt: string): string {
    return new Intl.DateTimeFormat('es-ES', { dateStyle: 'short', timeStyle: 'short' }).format(new Date(expiresAt));
  }

  private async finalize(id: string): Promise<void> {
    const confirmed = await firstValueFrom(this.service.complete(id));
    this.purchase.set(confirmed);
    if (confirmed.state !== 'RESERVED') this.clearCard();
  }

  private async run(task: () => Promise<void>, fallback: string): Promise<void> {
    if (this.busy()) return;
    this.errorMessage.set('');
    this.busy.set(true);
    try {
      await task();
    } catch (error) {
      if (error instanceof HttpErrorResponse && error.status === 410) this.expireCheckout();
      this.errorMessage.set(error instanceof HttpErrorResponse
        ? error.error?.message ?? fallback
        : error instanceof Error ? error.message : fallback);
    } finally {
      this.busy.set(false);
    }
  }

  private expireCheckout(): void {
    this.purchase.update((purchase) => purchase && { ...purchase, state: 'EXPIRED' });
    this.clearCard();
  }

  private clearCard(): void {
    this.card?.destroy();
    this.card = undefined;
    this.clientSecret.set(null);
    this.authorized.set(false);
    this.cardComplete.set(false);
  }

  private requireStripe(): StripeClient {
    if (!environment.stripePublishableKey || typeof Stripe === 'undefined') {
      throw new Error('No está disponible el formulario de Stripe.');
    }
    return this.stripe ??= Stripe(environment.stripePublishableKey);
  }

  private mountCard(): void {
    if (this.card) return;
    this.card = this.requireStripe().elements().create('card');
    this.card.mount(this.cardElement.nativeElement);
    this.card.on('change', (event) => {
      this.cardComplete.set(event.complete);
      this.errorMessage.set(event.error?.message ?? '');
    });
  }
}
