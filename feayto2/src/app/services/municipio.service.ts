import { inject, Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { environment } from '../../environments/environment';

export interface EstadoMunicipio {
  cargado: boolean;
  totalPuntos: number;
}

export interface Feature {
  id: string;
  nombre: string | null;
  numero: string | null;
  capacidad: number | null;
  latitud: number;
  longitud: number;
  ocupadas?: number | null;
  reservadas?: number | null;
}

export interface PaginaPuntos {
  puntos: Feature[];
  pagina: number;
  totalPaginas: number;
  totalPuntos: number;
}

@Injectable({ providedIn: 'root' })
export class MunicipioService {
  private readonly http = inject(HttpClient);
  private readonly urlMunicipios = `${environment.bealquileresUrl}/municipios`;

  getEstado() {
    return this.http.get<EstadoMunicipio>(`${this.urlMunicipios}/estado`, { withCredentials: true });
  }

  cargarMunicipio() {
    return this.http.post<EstadoMunicipio>(`${this.urlMunicipios}/load`, null, { withCredentials: true });
  }

  getPuntos(q: string, page: number) {
    return this.http.get<PaginaPuntos>(`${this.urlMunicipios}/puntos`, {
      withCredentials: true,
      params: { q, page, size: 30 },
    });
  }

  setEstacion(puntoId: string, capacidad: number) {
    return this.http.post<Feature>(`${this.urlMunicipios}/estaciones`, { puntoId, capacidad }, {
      withCredentials: true,
    });
  }

  getEstaciones() {
    return this.http.get<Feature[]>(`${this.urlMunicipios}/estaciones`, { withCredentials: true });
  }
}
