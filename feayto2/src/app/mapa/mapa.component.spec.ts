import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { BicicletaMapa, MapaSocket } from '../services/mapa-socket.service';
import { MapaComponent } from './mapa.component';

const leaflet = vi.hoisted(() => {
  const map = { setView: vi.fn().mockReturnThis(), createPane: vi.fn(() => ({ style: {} })),
    fitBounds: vi.fn(), remove: vi.fn() };
  const marker = { addTo: vi.fn().mockReturnThis(), bindTooltip: vi.fn().mockReturnThis(),
    setLatLng: vi.fn().mockReturnThis(), setTooltipContent: vi.fn().mockReturnThis(), setStyle: vi.fn() };
  return { map, marker };
});

vi.mock('leaflet', () => ({
  map: () => leaflet.map,
  tileLayer: () => ({ addTo: vi.fn() }),
  latLngBounds: () => ({ extend: vi.fn(), isValid: () => true }),
  latLng: (latitude: number, longitude: number) => ({ latitude, longitude }),
  circleMarker: () => leaflet.marker,
}));

describe('Mapa de bicicletas', () => {
  it('mueve el marcador de una bicicleta y muestra su devolución con los datos del WebSocket', () => {
    const socket = { onmessage: (_event: { data: string }) => {}, onclose: null, close: vi.fn() };
    TestBed.configureTestingModule({
      imports: [MapaComponent],
      providers: [{ provide: MapaSocket, useValue: { open: () => socket } }],
    });
    const fixture = TestBed.createComponent(MapaComponent);
    fixture.detectChanges();
    const publish = (bike: BicicletaMapa) => {
      socket.onmessage({ data: JSON.stringify({ tipo: 'mapa', datos: {
        municipio: 'Daimiel', centro: null, estaciones: [], bicicletas: [bike],
      } }) });
      fixture.detectChanges();
    };
    const bike: BicicletaMapa = {
      id: 42, matricula: '0042', latitud: 39.07, longitud: -3.613, bateria: 90, activo: true,
      estado: 'EN_VIAJE', estacion: null, destino: 'Centro', metros: 5000, kmh: 12, direccion: 'Calle Mayor',
    };
    publish(bike);
    expect(fixture.nativeElement.textContent).toContain('En viaje');
    publish({ ...bike, latitud: 39.071, bateria: 88 });
    expect(leaflet.marker.setLatLng).toHaveBeenLastCalledWith({ latitude: 39.071, longitude: -3.613 });
    expect(fixture.nativeElement.textContent).toContain('88 %');

    publish({ ...bike, estado: 'ESTACIONADA', estacion: 'Centro', destino: null, metros: null, kmh: null });
    expect(fixture.nativeElement.textContent).toContain('Estacionada');
    expect(fixture.nativeElement.querySelector('table button')).toBeNull();
    fixture.destroy();
    expect(socket.close).toHaveBeenCalledOnce();
  });
});
