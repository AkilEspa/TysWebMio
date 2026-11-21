import { inject, Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { VehiculoDto } from '../model/VehiculoDto';
import { environment } from '../../environments/environment';

@Injectable({ providedIn: 'root' })
export class VehiculoService {
  private readonly http = inject(HttpClient);
  private readonly urlAlquileres = `${environment.bealquileresUrl}/vehiculos`;

  createVehicles(numberOfVehicles: number) {
    return this.http.post<void>(`${this.urlAlquileres}/createVehicles`, numberOfVehicles, { withCredentials: true });
  }

  getVehiculos() {
    return this.http.get<VehiculoDto[]>(`${this.urlAlquileres}/getVehiculos`, { withCredentials: true });
  }

  getFlota() {
    return this.http.get<VehiculoDto[]>(`${this.urlAlquileres}/flota`, { withCredentials: true });
  }

  ubicar(estacionId: string, vehiculoIds: number[]) {
    return this.http.post<VehiculoDto[]>(`${this.urlAlquileres}/ubicaciones`, { estacionId, vehiculoIds },
      { withCredentials: true });
  }

  actualizarEstado(id: number, activo: boolean, observacion: string | null) {
    return this.http.put<VehiculoDto>(`${this.urlAlquileres}/${id}/estado`, { activo, observacion },
      { withCredentials: true });
  }
}
