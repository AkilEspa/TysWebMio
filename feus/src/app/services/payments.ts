import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { environment } from '../../environments/environment';

export interface RentalAccess {
  paid: boolean;
  amountInCents: number;
  clientSecret: string | null;
}

@Injectable({ providedIn: 'root' })
export class PaymentService {
  private readonly http = inject(HttpClient);
  private readonly apiUrl = `${environment.beusuUrl}/payments/alta`;
  private readonly options = { withCredentials: true };

  getRentalAccess() {
    return this.http.get<RentalAccess>(this.apiUrl, this.options);
  }

  prepareRentalAccess(token?: string) {
    return this.post('intento', token);
  }

  confirmRentalAccess(token?: string) {
    return this.post('confirmar', token);
  }

  private post(operation: 'intento' | 'confirmar', token?: string) {
    return token
      ? this.http.post<RentalAccess>(`${this.apiUrl}/registro/${operation}`, { token })
      : this.http.post<RentalAccess>(`${this.apiUrl}/${operation}`, null, this.options);
  }
}
