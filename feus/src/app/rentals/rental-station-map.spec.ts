import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed, fakeAsync, flush, tick } from '@angular/core/testing';
import * as L from 'leaflet';
import { RentalStationMap } from './rental-station-map';

describe('RentalStationMap', () => {
  it('muestra la ubicación y dibuja el trayecto peatonal hasta la estación', fakeAsync(() => {
    TestBed.configureTestingModule({
      imports: [RentalStationMap],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    spyOn(L.TileLayer.prototype, 'getTileUrl').and.returnValue(L.Util.emptyImageUrl);
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(RentalStationMap);
    fixture.componentRef.setInput('location', { latitud: 39, longitud: -4, accuracyMetres: 15 });
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('Tu ubicación · precisión ±15 m');
    http.expectNone(() => true);

    fixture.componentRef.setInput('station', { id: 'estacion', latitud: 39.001, longitud: -4.002 });
    fixture.detectChanges();

    const request = http.expectOne((req) => req.url.endsWith('/alquileres/ruta-a-pie'));
    expect(request.request.params.get('estacionId')).toBe('estacion');
    expect(request.request.params.get('latitud')).toBe('39');
    expect(request.request.params.get('longitud')).toBe('-4');
    request.flush({ distanciaMetros: 240, trazado: '_e`mF~flWwBfEoAfE' });
    fixture.detectChanges();
    tick(100);

    const map = fixture.nativeElement.querySelector('.map');
    expect(map.querySelector('.leaflet-overlay-pane path[stroke-width="5"]')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('[role="status"]').textContent).toMatch(/A pie\s*·\s*240 m\s*·\s*3 min/);
    expect(fixture.componentInstance.directions()).toEqual({
      state: 'ready', distance: 240, minutes: 3, points: [[39, -4], [39.0006, -4.001], [39.001, -4.002]],
    });
    http.verify();
    fixture.destroy();
    flush();
  }));
});
