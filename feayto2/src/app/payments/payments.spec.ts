import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { vi } from 'vitest';
import { environment } from '../../environments/environment';
import { PaymentService, Purchase } from '../services/payments';
import { Payments } from './payments';

describe('Payments', () => {
  const reservation: Purchase = {
    id: 'reserva-1', state: 'RESERVED', quantity: 2, unitPriceInCents: 120000, amountInCents: 240000,
    expiresAt: '2099-01-01T12:00:00Z', municipio: 'Ciudad Real', vehicles: [],
  };
  let fixture: ComponentFixture<Payments>;
  let service: {
    price: ReturnType<typeof vi.fn>;
    current: ReturnType<typeof vi.fn>;
    reserve: ReturnType<typeof vi.fn>;
    prepare: ReturnType<typeof vi.fn>;
    complete: ReturnType<typeof vi.fn>;
  };

  beforeEach(async () => {
    service = {
      price: vi.fn(() => of({ unitPriceInCents: 120000 })),
      current: vi.fn(() => of(null)),
      reserve: vi.fn(() => of(reservation)),
      prepare: vi.fn(() => of({ clientSecret: 'pi_test_secret', authorized: false })),
      complete: vi.fn(() => of({ ...reservation, state: 'COMPLETED', vehicles: [{ id: 1, matricula: '0001' }] })),
    };
    await TestBed.configureTestingModule({
      imports: [Payments],
      providers: [{ provide: PaymentService, useValue: service }],
    }).compileComponents();
    fixture = TestBed.createComponent(Payments);
    fixture.detectChanges();
    await fixture.whenStable();
  });

  afterEach(() => vi.unstubAllGlobals());

  it('reserva primero y confirma en el servidor cuando Stripe autoriza la tarjeta', async () => {
    const oldKey = environment.stripePublishableKey;
    environment.stripePublishableKey = 'pk_test_fixture';
    const confirmCardPayment = vi.fn(async () => ({ paymentIntent: { status: 'requires_capture' } }));
    const mount = vi.fn((element: HTMLElement) => {
      expect(element.closest('form')?.hidden).toBe(false);
    });
    vi.stubGlobal('Stripe', () => ({
      elements: () => ({
        create: () => ({
          mount,
          on: (_event: string, handler: (event: { complete: boolean }) => void) => handler({ complete: true }),
          destroy: vi.fn(),
        }),
      }),
      confirmCardPayment,
    }));

    try {
      const component = fixture.componentInstance;
      component.quantity = 2;
      await component.startPayment();
      expect(service.reserve).toHaveBeenCalledWith(2);
      expect(service.prepare).toHaveBeenCalledWith(reservation.id);
      expect(mount).toHaveBeenCalledOnce();
      expect(service.complete).not.toHaveBeenCalled();

      await component.pay();
      expect(confirmCardPayment).toHaveBeenCalledTimes(1);
      expect(service.prepare).toHaveBeenCalledOnce();
      expect(service.complete).toHaveBeenCalledWith(reservation.id);
      expect(component.purchase()?.state).toBe('COMPLETED');
    } finally {
      environment.stripePublishableKey = oldKey;
    }
  });

  it('reanuda una reserva ya autorizada sin volver a abrir la tarjeta', async () => {
    service.current.mockReturnValue(of(reservation));
    service.prepare.mockReturnValue(of({ clientSecret: null, authorized: true }));
    const component = fixture.componentInstance;
    await component.loadCheckout();
    await component.resumePayment();
    expect(component.authorized()).toBe(true);
    await component.confirm();
    expect(service.reserve).not.toHaveBeenCalled();
    expect(service.complete).toHaveBeenCalledWith(reservation.id);
  });
});
