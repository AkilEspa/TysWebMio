import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { PaymentService } from '../services/payments';
import { Rental, RentalsService, StationAvailability } from '../services/rentals';
import { RentalsComponent } from './rentals';

describe('RentalsComponent', () => {
  let component: RentalsComponent;
  let rentals: jasmine.SpyObj<RentalsService>;
  let location: jasmine.Spy<Geolocation['getCurrentPosition']>;

  const browserPosition = { coords: { latitude: 39, longitude: -4, accuracy: 15 } } as GeolocationPosition;
  const timeout: GeolocationPositionError = {
    code: 3, message: '', PERMISSION_DENIED: 1, POSITION_UNAVAILABLE: 2, TIMEOUT: 3,
  };
  const nearbyStation = {
    id: 'estacion', nombre: 'Centro', numero: null, municipio: 'Ciudad Real',
    latitud: 39.001, longitud: -4, distanciaMetros: 20,
  };
  const station: StationAvailability = {
    estacion: nearbyStation,
    bicicletas: [{ id: 1, matricula: '0001', bateria: 75 }],
  };
  const active: Rental = {
    id: 1, vehicleId: 1, matricula: '0001', horaInicio: '2026-01-01T10:00:00',
    horaFin: null, state: 'START_PENDING', origen: 'Centro', destino: 'Centro',
  };

  beforeEach(() => {
    rentals = jasmine.createSpyObj<RentalsService>('RentalsService', ['getAvailableVehicles', 'createRental']);
    rentals.getAvailableVehicles.and.returnValue(of(station));
    TestBed.configureTestingModule({
      imports: [RentalsComponent],
      providers: [
        provideRouter([]),
        { provide: RentalsService, useValue: rentals },
        { provide: PaymentService, useValue: { getRentalAccess: () => of({ paid: true, amountInCents: 10000, clientSecret: null }) } },
      ],
    });
    component = TestBed.createComponent(RentalsComponent).componentInstance;
    location = spyOn(navigator.geolocation, 'getCurrentPosition').and.callFake((callback) => {
      callback(browserPosition);
    });
  });

  it('consulta la geolocalización y permite sustituirla por coordenadas de prueba', async () => {
    await component.searchStation();
    expect(rentals.getAvailableVehicles).toHaveBeenCalledWith({ latitud: 39, longitud: -4 });
    expect(component.devicePosition()).toEqual({ latitud: 39, longitud: -4, accuracyMetres: 15 });

    component.useTestCoordinates = true;
    component.latitude = 38.98;
    component.longitude = -3.92;
    await component.searchStation();

    expect(location).toHaveBeenCalledTimes(2);
    expect(rentals.getAvailableVehicles).toHaveBeenCalledWith({ latitud: 38.98, longitud: -3.92 });
    expect(component.devicePosition()).toEqual({ latitud: 39, longitud: -4, accuracyMetres: 15 });
  });

  it('reintenta la lectura del dispositivo con más tiempo y mayor precisión', async () => {
    location.and.callFake((found, failed, options) => {
      if (options?.enableHighAccuracy) found(browserPosition);
      else failed?.(timeout);
    });

    await component.searchStation();

    expect(location).toHaveBeenCalledTimes(2);
    expect(component.devicePosition()).toEqual({ latitud: 39, longitud: -4, accuracyMetres: 15 });
    expect(rentals.getAvailableVehicles).toHaveBeenCalledOnceWith({ latitud: 39, longitud: -4 });
  });

  it('exige la geolocalización aunque se hayan introducido coordenadas de prueba', async () => {
    location.and.callFake((_, onError) => onError?.(timeout));
    component.useTestCoordinates = true;
    component.latitude = 38.98;
    component.longitude = -3.92;
    component.access.set({ paid: true, amountInCents: 10000, clientSecret: null });

    await component.searchStation();

    expect(location).toHaveBeenCalledTimes(2);
    expect(rentals.getAvailableVehicles).not.toHaveBeenCalled();
    expect(component.availability()).toBeNull();
    expect(component.devicePosition()).toBeNull();
    expect(component.rentalError()).toContain('La ubicación tardó demasiado');

    await component.rent(1);

    expect(rentals.createRental).not.toHaveBeenCalled();
  });

  it('pide el permiso de ubicación si el navegador deniega el acceso', async () => {
    location.and.callFake((_, onError) => onError?.({ ...timeout, code: timeout.PERMISSION_DENIED }));

    await component.searchStation();

    expect(location).toHaveBeenCalledTimes(1);
    expect(rentals.getAvailableVehicles).not.toHaveBeenCalled();
    expect(component.rentalError()).toContain('Permite el acceso a la ubicación');
  });

  it('permite iniciar el alquiler simulado desde una estación lejana', async () => {
    const distantStation = { ...nearbyStation, distanciaMetros: 200000 };
    rentals.getAvailableVehicles.and.returnValue(of({ ...station, estacion: distantStation }));
    rentals.createRental.and.returnValue(of(active));
    component.access.set({ paid: true, amountInCents: 10000, clientSecret: null });

    await component.searchStation();
    expect(component.availability()?.estacion).toEqual(distantStation);

    await component.rent(1);
    expect(rentals.createRental).toHaveBeenCalledOnceWith({
      requestId: jasmine.any(String), vehicleId: 1, estacionId: nearbyStation.id, latitud: 39, longitud: -4,
    });
    expect(component.activeRental()).toEqual(active);
  });

  it('reintenta el alquiler con el mismo identificador tras perder la respuesta', async () => {
    component.access.set({ paid: true, amountInCents: 10000, clientSecret: null });
    rentals.createRental.and.returnValues(throwError(() => new HttpErrorResponse({ status: 0 })), of(active));

    await component.searchStation();
    await component.rent(1);
    const request = rentals.createRental.calls.first().args[0];
    expect(request.estacionId).toBe('estacion');
    expect(component.pendingAttempt()).toEqual(request);

    await component.retryRental();

    expect(rentals.createRental.calls.mostRecent().args[0]).toEqual(request);
    expect(component.activeRental()).toEqual(active);
    expect(component.pendingAttempt()).toBeNull();
  });
});
