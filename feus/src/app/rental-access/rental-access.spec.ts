import { TestBed } from '@angular/core/testing';
import { registerLocaleData } from '@angular/common';
import localeEs from '@angular/common/locales/es';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { PaymentService } from '../services/payments';
import { RentalAccessComponent } from './rental-access';

describe('Activación ciudadana', () => {
  it('muestra la tarjeta y espera la verificación de beusu antes de dar el alta', async () => {
    registerLocaleData(localeEs);
    const payment = jasmine.createSpyObj<PaymentService>('PaymentService', ['prepareRentalAccess', 'confirmRentalAccess']);
    payment.prepareRentalAccess.and.returnValue(of({ paid: false, amountInCents: 10000, clientSecret: 'pi_alta_secret' }));
    payment.confirmRentalAccess.and.returnValue(of({ paid: true, amountInCents: 10000, clientSecret: null }));
    const stripe = jasmine.createSpy('confirmCardPayment').and.resolveTo({ paymentIntent: { status: 'succeeded' } });
    const mount = jasmine.createSpy('mount').and.callFake((element: HTMLElement) => {
      expect(element.closest('form')?.hidden).toBeFalse();
    });
    const previous = Object.getOwnPropertyDescriptor(window, 'Stripe');
    Object.defineProperty(window, 'Stripe', { configurable: true, value: () => ({
      confirmCardPayment: stripe,
      elements: () => ({ create: () => ({
        mount, destroy: () => {},
        on: (_: string, callback: (event: { complete: boolean }) => void) => callback({ complete: true }),
      }) }),
    }) });

    try {
      TestBed.configureTestingModule({
        imports: [RentalAccessComponent],
        providers: [
          provideRouter([]),
          { provide: PaymentService, useValue: payment },
        ],
      });
      const route = TestBed.inject(ActivatedRoute);
      route.snapshot.data = { registration: true };
      route.snapshot.fragment = 'token=alta';
      const fixture = TestBed.createComponent(RentalAccessComponent);
      fixture.detectChanges();
      await fixture.componentInstance.prepare();
      expect(payment.prepareRentalAccess).toHaveBeenCalledWith('alta');
      expect(mount).toHaveBeenCalledTimes(1);
      expect(payment.confirmRentalAccess).not.toHaveBeenCalled();

      await fixture.componentInstance.pay();
      fixture.detectChanges();
      expect(stripe).toHaveBeenCalledTimes(1);
      expect(payment.confirmRentalAccess).toHaveBeenCalledWith('alta');
      expect(fixture.nativeElement.textContent).toContain('Cuota abonada y cuenta activada.');
    } finally {
      if (previous) Object.defineProperty(window, 'Stripe', previous);
      else Reflect.deleteProperty(window, 'Stripe');
    }
  });
});
