import {
  AfterViewInit, Component, ElementRef, EventEmitter, Input, OnChanges, OnDestroy, Output, SimpleChanges, ViewChild,
} from '@angular/core';
import * as L from 'leaflet';
import { Feature } from '../services/municipio.service';

@Component({
  selector: 'app-consultar-mapa',
  styleUrl: './consultar-mapa.css',
  templateUrl: './consultar-mapa.html',
  standalone: true,
})
export class ConsultarMapa implements AfterViewInit, OnChanges, OnDestroy {
  @ViewChild('mapContainer', { static: true })
  private readonly mapContainer!: ElementRef<HTMLDivElement>;

  @Input() puntos: Feature[] = [];
  @Input() seleccionadoId: string | null = null;
  @Output() readonly puntoSeleccionado = new EventEmitter<Feature>();

  private map?: L.Map;
  private layer?: L.LayerGroup;
  private markers = new Map<string, { point: Feature; marker: L.CircleMarker }>();

  ngAfterViewInit(): void {
    this.map = L.map(this.mapContainer.nativeElement).setView([38.984, -3.928], 7);
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; OpenStreetMap contributors',
    }).addTo(this.map);
    this.layer = L.layerGroup().addTo(this.map);
    this.drawPoints();
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['puntos']) {
      this.drawPoints();
    } else if (changes['seleccionadoId']) {
      this.updateSelection();
    }
  }

  ngOnDestroy(): void {
    this.map?.remove();
  }

  private drawPoints(): void {
    const layer = this.layer;
    if (!layer || !this.map) return;

    layer.clearLayers();
    this.markers.clear();
    const bounds = L.latLngBounds([]);
    for (const point of this.puntos) {
      const position = L.latLng(point.latitud, point.longitud);
      const marker = L.circleMarker(position, {
        radius: 6,
        weight: 2,
        color: '#fff',
        fillOpacity: 1,
      }).addTo(layer);
      const label = document.createElement('span');
      label.textContent = [point.nombre || 'Punto sin nombre', point.numero].filter(Boolean).join(' ');
      marker.bindTooltip(label);
      if (point.capacidad === null) {
        marker.on('click', () => this.puntoSeleccionado.emit(point));
      }
      this.markers.set(point.id, { point, marker });
      bounds.extend(position);
    }
    if (bounds.isValid()) {
      this.map.fitBounds(bounds, { padding: [18, 18], maxZoom: 17 });
    }
    this.updateSelection();
  }

  private updateSelection(): void {
    for (const { point, marker } of this.markers.values()) {
      const selected = point.id === this.seleccionadoId;
      marker.setRadius(selected ? 10 : 6);
      marker.setStyle({ fillColor: selected ? '#b05b00' : point.capacidad === null ? '#2867bd' : '#198754' });
      if (selected) marker.bringToFront();
    }
  }
}
