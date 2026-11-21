import { Injectable } from '@angular/core';
import { environment } from '../../environments/environment';
import { Feature } from './municipio.service';
import { PuntoRutaDto } from '../model/PuntoRutaDto';

export interface BicicletaMapa {
  id: number;
  matricula: string;
  latitud: number | null;
  longitud: number | null;
  bateria: number;
  activo: boolean;
  estado: 'EN_VIAJE' | 'PREPARANDO_VIAJE' | 'ESTACIONADA' | 'SIN_UBICACION';
  estacion: string | null;
  destino: string | null;
  metros: number | null;
  kmh: number | null;
  direccion: string | null;
}

export interface EstadoMapa {
  municipio: string;
  centro: PuntoRutaDto | null;
  estaciones: Feature[];
  bicicletas: BicicletaMapa[];
}

export type MensajeMapa =
  | { tipo: 'mapa'; datos: EstadoMapa }
  | { tipo: 'ruta'; datos: { vehicleId: number; puntos: PuntoRutaDto[] } }
  | { tipo: 'error'; datos: string };

@Injectable({ providedIn: 'root' })
export class MapaSocket {
  open(): WebSocket {
    const url = new URL(environment.bealquileresUrl, window.location.origin);
    url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';
    url.pathname = url.pathname.replace(/\/api\/?$/, '') + '/ws';
    return new WebSocket(url);
  }
}
