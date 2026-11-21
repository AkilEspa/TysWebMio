import { AfterViewInit, ChangeDetectorRef, Component, ElementRef, OnDestroy, ViewChild, inject } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import * as L from 'leaflet';
import { BicicletaMapa, EstadoMapa, MapaSocket, MensajeMapa } from '../services/mapa-socket.service';

@Component({
  selector: 'app-mapa',
  standalone: true,
  imports: [DecimalPipe],
  templateUrl: './mapa.component.html',
  styleUrl: './mapa.component.css',
})
export class MapaComponent implements AfterViewInit, OnDestroy {
  @ViewChild('mapContainer', { static: true })
  private readonly mapContainer!: ElementRef<HTMLDivElement>;

  private readonly cdr = inject(ChangeDetectorRef);
  private readonly mapaSocket = inject(MapaSocket);
  private readonly bikeMarkers = new Map<number, L.CircleMarker>();
  private readonly stationMarkers = new Map<string, L.CircleMarker>();
  private map?: L.Map;
  private route?: L.Polyline;
  private selectedBike?: number;
  private socket?: WebSocket;
  private reconnect?: ReturnType<typeof setTimeout>;
  private centered = false;
  private destroyed = false;

  snapshot?: EstadoMapa;
  status = 'Conectando con el mapa…';
  routeError = '';
  connected = false;

  ngAfterViewInit(): void {
    this.map = L.map(this.mapContainer.nativeElement).setView([38.984, -3.928], 7);
    this.map.createPane('bicicletas').style.zIndex = '450';
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; OpenStreetMap contributors',
    }).addTo(this.map);
    this.conectar();
  }

  private conectar(): void {
    if (this.destroyed) return;
    try {
      const socket = this.mapaSocket.open();
      this.socket = socket;
      socket.onmessage = (event) => {
        if (this.socket === socket && !this.destroyed) this.recibir(event.data);
      };
      socket.onclose = (event) => {
        if (this.socket !== socket || this.destroyed) return;
        this.connected = false;
        if (event.code === 1008) {
          this.status = 'Vuelve a iniciar sesión para consultar el mapa.';
        } else {
          this.reintentarConexion();
        }
        this.cdr.markForCheck();
      };
    } catch {
      this.reintentarConexion();
    }
  }

  private reintentarConexion(): void {
    this.status = 'Conexión perdida. Reconectando con el mapa…';
    this.reconnect = setTimeout(() => this.conectar(), 3000);
  }

  private recibir(payload: string): void {
    let message: MensajeMapa;
    try {
      message = JSON.parse(payload) as MensajeMapa;
    } catch {
      return;
    }
    switch (message.tipo) {
      case 'mapa':
        this.status = '';
        this.connected = true;
        this.snapshot = message.datos;
        this.actualizarMapa(message.datos);
        break;
      case 'ruta':
        if (this.selectedBike === message.datos.vehicleId && this.map) {
          this.route?.remove();
          const positions: L.LatLngTuple[] = message.datos.puntos.map((point) => [point.latitude, point.longitude]);
          if (positions.length) {
            this.route = L.polyline(positions, { weight: 4, opacity: 0.8 }).addTo(this.map);
          } else {
            this.routeError = 'La ruta de esta bicicleta ya no está disponible.';
          }
        }
        break;
      case 'error':
        this.routeError = message.datos;
        break;
    }
    this.cdr.markForCheck();
  }

  mostrarRuta(bike: BicicletaMapa): void {
    if (this.socket?.readyState !== WebSocket.OPEN || bike.estado !== 'EN_VIAJE') return;
    this.selectedBike = bike.id;
    this.routeError = '';
    this.route?.remove();
    this.socket.send(JSON.stringify({ tipo: 'consultar_ruta', vehicleId: bike.id }));
  }

  ngOnDestroy(): void {
    this.destroyed = true;
    clearTimeout(this.reconnect);
    this.socket?.close();
    this.map?.remove();
  }

  private actualizarMapa(snapshot: EstadoMapa): void {
    const map = this.map;
    if (!map) return;
    const locations = L.latLngBounds([]);
    const stations = new Set<string>();
    for (const station of snapshot.estaciones) {
      if (!Number.isFinite(station.latitud) || !Number.isFinite(station.longitud)) continue;
      stations.add(station.id);
      const position = L.latLng(station.latitud, station.longitud);
      locations.extend(position);
      const label = [station.nombre || 'Estación', station.numero].filter(Boolean).join(' ');
      const reserved = station.reservadas ? ` · ${station.reservadas} reservadas` : '';
      const tooltip = this.tooltip(`${label} · ${station.ocupadas ?? 0} de ${station.capacidad} plazas ocupadas${reserved}`);
      const marker = this.stationMarkers.get(station.id);
      if (marker) {
        marker.setLatLng(position).setTooltipContent(tooltip);
      } else {
        const marker = L.circleMarker(position, {
          radius: 12, color: '#166453', fillColor: '#51a38c', fillOpacity: 0.35,
        }).bindTooltip(tooltip).addTo(map);
        this.stationMarkers.set(station.id, marker);
      }
    }

    const bikes = new Set<number>();
    for (const bike of snapshot.bicicletas) {
      if (bike.latitud === null || bike.longitud === null
        || !Number.isFinite(bike.latitud) || !Number.isFinite(bike.longitud)) continue;
      bikes.add(bike.id);
      const position = L.latLng(bike.latitud, bike.longitud);
      locations.extend(position);
      const color = !bike.activo ? '#657184' : bike.estado === 'EN_VIAJE' ? '#2867bd' : '#166453';
      const label = this.tooltip(`${bike.matricula} · ${Math.round(bike.bateria)} %`);
      const marker = this.bikeMarkers.get(bike.id);
      if (marker) {
        marker.setLatLng(position).setTooltipContent(label);
        marker.setStyle({ fillColor: color });
      } else {
        const marker = L.circleMarker(position, {
          pane: 'bicicletas', radius: 6, weight: 2, color: '#fff', fillColor: color, fillOpacity: 1,
        }).bindTooltip(label).addTo(map);
        this.bikeMarkers.set(bike.id, marker);
      }
    }

    this.removeMissing(this.stationMarkers, stations);
    this.removeMissing(this.bikeMarkers, bikes);
    if (this.selectedBike && !snapshot.bicicletas.some((bike) => bike.id === this.selectedBike && bike.estado === 'EN_VIAJE')) {
      this.selectedBike = undefined;
      this.routeError = '';
      this.route?.remove();
    }
    if (!this.centered && locations.isValid()) {
      map.fitBounds(locations, { padding: [20, 20], maxZoom: 16 });
      this.centered = true;
    } else if (!this.centered && snapshot.centro) {
      map.setView([snapshot.centro.latitude, snapshot.centro.longitude], 14);
      this.centered = true;
    }
  }

  private tooltip(text: string): HTMLElement {
    const label = document.createElement('span');
    label.textContent = text;
    return label;
  }

  private removeMissing<T>(markers: Map<T, L.CircleMarker>, visible: Set<T>): void {
    for (const [id, marker] of markers) {
      if (!visible.has(id)) {
        marker.remove();
        markers.delete(id);
      }
    }
  }
}
