import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { environment } from '../../environments/environment';

export interface Purchase {
  id: string;
  state: 'RESERVED' | 'CAPTURING' | 'COMPLETED' | 'EXPIRED';
  quantity: number;
  unitPriceInCents: number;
  amountInCents: number;
  expiresAt: string;
  municipio: string;
  vehicles: { id: number; matricula: string }[];
}

export interface PaymentForm {
  clientSecret: string | null;
  authorized: boolean;
}

@Injectable({ providedIn: 'root' })
export class PaymentService {
  private readonly http = inject(HttpClient);
  private readonly url = `${environment.bealquileresUrl}/vehiculos`;
  private readonly options = { withCredentials: true };

  price() {
    return this.http.get<{ unitPriceInCents: number }>(`${this.url}/precio`, this.options);
  }

  current() {
    return this.http.get<Purchase | null>(`${this.url}/reservas/actual`, this.options);
  }

  reserve(quantity: number) {
    return this.http.post<Purchase>(`${this.url}/reservas`, { quantity }, this.options);
  }

  prepare(id: string) {
    return this.http.post<PaymentForm>(`${this.url}/reservas/${encodeURIComponent(id)}/pago`, null, this.options);
  }

  complete(id: string) {
    return this.http.post<Purchase>(`${this.url}/reservas/${encodeURIComponent(id)}/confirmar`, null, this.options);
  }

  cancel(id: string) {
    return this.http.post<void>(`${this.url}/reservas/${encodeURIComponent(id)}/cancelar`, null, this.options);
  }
}
