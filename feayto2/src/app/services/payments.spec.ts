import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { PaymentService } from './payments';
import { environment } from '../../environments/environment';

describe('PaymentService', () => {
  const base = `${environment.bealquileresUrl}/vehiculos`;
  let service: PaymentService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(PaymentService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('consulta el precio y reserva por cantidad sin enviar precio ni municipio', () => {
    service.price().subscribe(price => expect(price.unitPriceInCents).toBe(120000));
    http.expectOne(`${base}/precio`).flush({ unitPriceInCents: 120000 });

    service.reserve(2).subscribe();
    const request = http.expectOne(`${base}/reservas`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ quantity: 2 });
    expect(request.request.withCredentials).toBe(true);
    request.flush({});
  });

  it('prepara y confirma el pago de la misma reserva', () => {
    service.prepare('reserva-1').subscribe();
    const prepare = http.expectOne(`${base}/reservas/reserva-1/pago`);
    expect(prepare.request.body).toBeNull();
    expect(prepare.request.withCredentials).toBe(true);
    prepare.flush({ clientSecret: 'pi_test_secret', authorized: false });

    service.complete('reserva-1').subscribe();
    const confirm = http.expectOne(`${base}/reservas/reserva-1/confirmar`);
    expect(confirm.request.body).toBeNull();
    expect(confirm.request.withCredentials).toBe(true);
    confirm.flush({ state: 'COMPLETED' });
  });
});
