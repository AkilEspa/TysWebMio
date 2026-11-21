import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { environment } from '../../environments/environment';

export interface AvailableVehicle {
  id: number;
  matricula: string;
  bateria: number;
}

export interface Position {
  latitud: number;
  longitud: number;
}

export interface StationAvailability {
  estacion: { id: string; nombre: string | null; numero: string | null; municipio: string } | null;
  bicicletas: AvailableVehicle[];
}

export interface Rental {
  id: number;
  vehicleId: number;
  matricula: string;
  horaInicio: string;
  horaFin: string | null;
  state: 'START_PENDING' | 'IN_PROGRESS' | 'ENDED';
  origen: string | null;
  destino: string | null;
}

export interface CreateRentalRequest extends Position {
  requestId: string;
  vehicleId: number;
  estacionId: string;
}

@Injectable({ providedIn: 'root' })
export class RentalsService {
  private readonly http = inject(HttpClient);
  private readonly apiUrl = `${environment.bealquileresUrl}/alquileres`;

  getAvailableVehicles({ latitud, longitud }: Position) {
    return this.http.get<StationAvailability>(`${this.apiUrl}/disponibles`, {
      withCredentials: true,
      params: { latitud, longitud },
    });
  }

  getMyRentals() {
    return this.http.get<Rental[]>(`${this.apiUrl}/mios`, { withCredentials: true });
  }

  createRental(request: CreateRentalRequest) {
    return this.http.post<Rental>(this.apiUrl, request, { withCredentials: true });
  }
}
