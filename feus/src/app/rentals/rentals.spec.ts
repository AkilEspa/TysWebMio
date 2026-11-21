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

  const station: StationAvailability = {
    estacion: { id: 'estacion', nombre: 'Centro', numero: null, municipio: 'Ciudad Real' },
    bicicletas: [{ id: 1, matricula: '0001', bateria: 75 }],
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
      callback({ coords: { latitude: 39, longitude: -4 } } as GeolocationPosition);
    });
  });

  it('consulta la geolocalización y permite sustituirla por coordenadas de prueba', async () => {
    await component.searchStation();
    expect(rentals.getAvailableVehicles).toHaveBeenCalledWith({ latitud: 39, longitud: -4 });

    component.useTestCoordinates = true;
    component.latitude = 38.98;
    component.longitude = -3.92;
    await component.searchStation();

    expect(location).toHaveBeenCalledTimes(2);
    expect(rentals.getAvailableVehicles).toHaveBeenCalledWith({ latitud: 38.98, longitud: -3.92 });
  });

  it('reintenta el alquiler con el mismo identificador tras perder la respuesta', async () => {
    component.access.set({ paid: true, amountInCents: 10000, clientSecret: null });
    const active: Rental = {
      id: 1, vehicleId: 1, matricula: '0001', horaInicio: '2026-01-01T10:00:00',
      horaFin: null, state: 'START_PENDING', origen: 'Centro', destino: 'Centro',
    };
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
