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

export interface DevicePosition extends Position {
  accuracyMetres: number;
}

export interface WalkingRoute {
  distanciaMetros: number;
  trazado: string;
}

export interface Station extends Position {
  id: string;
  nombre: string | null;
  numero: string | null;
  municipio: string;
  distanciaMetros: number;
}

export interface StationAvailability {
  estacion: Station | null;
  bicicletas: AvailableVehicle[];
  radioAlquilerMetros?: number;
}

export interface MunicipalStations {
  municipio: string | null;
  estaciones: Station[];
}

export interface Rental {
  id: number;
  vehicleId: number;
  matricula: string;
  horaInicio: string;
  horaFin: string | null;
  state: 'START_PENDING' | 'IN_PROGRESS' | 'ENDED' | 'CANCELLED';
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

  getMunicipalStations({ latitud, longitud }: Position) {
    return this.http.get<MunicipalStations>(`${this.apiUrl}/estaciones`, {
      withCredentials: true,
      params: { latitud, longitud },
    });
  }

  getWalkingRoute({ latitud, longitud }: Position, estacionId: string) {
    return this.http.get<WalkingRoute>(`${this.apiUrl}/ruta-a-pie`, {
      withCredentials: true,
      params: { latitud, longitud, estacionId },
    });
  }

  createRental(request: CreateRentalRequest) {
    return this.http.post<Rental>(this.apiUrl, request, { withCredentials: true });
  }
}
