import { DecimalPipe } from '@angular/common';
import { AfterViewInit, Component, ElementRef, Input, OnChanges, OnDestroy, ViewChild, inject, signal } from '@angular/core';
import * as L from 'leaflet';
import { Subscription, map, timeout } from 'rxjs';
import { DevicePosition, Position, RentalsService } from '../services/rentals';

const WALKING_METRES_PER_MINUTE = 80;

type Directions = { state: 'loading' | 'unavailable' | 'arrived' }
  | { state: 'ready'; distance: number; minutes: number; points: L.LatLngTuple[] };

@Component({
  selector: 'app-rental-station-map',
  standalone: true,
  imports: [DecimalPipe],
  templateUrl: './rental-station-map.html',
  styleUrl: './rental-station-map.scss',
})
export class RentalStationMap implements AfterViewInit, OnChanges, OnDestroy {
  @Input({ required: true }) location!: DevicePosition;
  @Input() station: (Position & { id: string }) | null = null;
  @ViewChild('mapContainer', { static: true }) private mapContainer!: ElementRef<HTMLDivElement>;

  private readonly rentals = inject(RentalsService);
  private map?: L.Map;
  private layer?: L.LayerGroup;
  private routeRequest?: Subscription;
  readonly directions = signal<Directions | null>(null);

  ngOnChanges(): void {
    this.loadWalkingRoute();
    this.drawMap();
  }

  ngAfterViewInit(): void {
    this.map = L.map(this.mapContainer.nativeElement, { scrollWheelZoom: false });
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
    }).addTo(this.map);
    this.layer = L.layerGroup().addTo(this.map);
    this.drawMap();
  }

  ngOnDestroy(): void {
    this.routeRequest?.unsubscribe();
    this.map?.remove();
  }

  private loadWalkingRoute(): void {
    this.routeRequest?.unsubscribe();
    const station = this.station;
    if (!station) {
      this.directions.set(null);
      return;
    }

    const { latitud, longitud } = this.location;
    if (latitud === station.latitud && longitud === station.longitud) {
      this.directions.set({ state: 'arrived' });
      return;
    }

    this.directions.set({ state: 'loading' });
    this.routeRequest = this.rentals.getWalkingRoute(this.location, station.id).pipe(
      timeout(12000),
      map(({ distanciaMetros, trazado }) => ({ distance: distanciaMetros, points: this.decodePolyline(trazado) })),
    ).subscribe({
      next: ({ distance, points }) => {
        const minutes = Math.max(1, Math.round(distance / WALKING_METRES_PER_MINUTE));
        this.directions.set({ state: 'ready', distance, minutes, points });
        this.drawMap();
      },
      error: () => this.directions.set({ state: 'unavailable' }),
    });
  }

  private decodePolyline(encoded: string): L.LatLngTuple[] {
    let index = 0;
    const readDelta = () => {
      let value = 0;
      for (let shift = 0; shift < 30 && index < encoded.length; shift += 5) {
        const chunk = encoded.charCodeAt(index++) - 63;
        if (chunk < 0 || chunk > 63) break;
        value |= (chunk & 31) << shift;
        if (chunk < 32) return value & 1 ? ~(value >> 1) : value >> 1;
      }
      throw new Error('Trazado de CartoCiudad inválido');
    };

    const points: L.LatLngTuple[] = [];
    let latitude = 0;
    let longitude = 0;
    while (index < encoded.length) {
      latitude += readDelta();
      longitude += readDelta();
      if (Math.abs(latitude) > 9_000_000 || Math.abs(longitude) > 18_000_000) {
        throw new Error('Coordenadas de CartoCiudad inválidas');
      }
      points.push([latitude / 100_000, longitude / 100_000]);
    }
    if (points.length < 2) throw new Error('CartoCiudad devolvió un trazado incompleto');
    return points;
  }

  private drawMap(): void {
    const { map, layer, location, station } = this;
    if (!map || !layer) return;

    layer.clearLayers();
    const origin = L.latLng(location.latitud, location.longitud);
    const bounds = L.latLngBounds([origin]);

    if (location.accuracyMetres > 0) {
      L.circle(origin, {
        radius: location.accuracyMetres, color: '#2463a6', weight: 1, fillOpacity: .13, interactive: false,
      }).addTo(layer);
    }

    const directions = this.directions();
    if (directions?.state === 'ready') {
      const line = L.polyline(directions.points, {
        color: '#2463a6', weight: 5,
      }).addTo(layer);
      bounds.extend(line.getBounds());
    }

    if (station) {
      const destination = L.latLng(station.latitud, station.longitud);
      L.circleMarker(destination, { radius: 10, color: '#fff', weight: 2, fillColor: '#18724e', fillOpacity: 1 })
        .bindTooltip('Estación').addTo(layer);
      bounds.extend(destination);
    }
    L.circleMarker(origin, { radius: 7, color: '#fff', weight: 2, fillColor: '#2463a6', fillOpacity: 1 })
      .bindTooltip('Tu ubicación').addTo(layer);
    map.fitBounds(bounds, { padding: [24, 24], maxZoom: 17, animate: false });
  }
}
