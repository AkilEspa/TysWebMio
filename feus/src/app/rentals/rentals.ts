import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, OnInit, ViewChild, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { EMPTY, catchError, exhaustMap, filter, firstValueFrom, interval } from 'rxjs';
import { RentalAccessComponent } from '../rental-access/rental-access';
import { RentalAccess } from '../services/payments';
import { CreateRentalRequest, DevicePosition, Position, Rental, RentalsService, StationAvailability } from '../services/rentals';
import { browserPosition, readTestPosition } from './device-location';
import { RentalStationMap } from './rental-station-map';

@Component({
  selector: 'app-rentals',
  standalone: true,
  imports: [FormsModule, DatePipe, DecimalPipe, RentalAccessComponent, RentalStationMap],
  templateUrl: './rentals.html',
  styleUrl: './rentals.scss',
})
export class RentalsComponent implements OnInit {
  @ViewChild(RentalAccessComponent) private fee?: RentalAccessComponent;

  private readonly rentalsService = inject(RentalsService);
  private readonly destroyRef = inject(DestroyRef);
  private position?: Position;

  readonly access = signal<RentalAccess | null>(null);
  readonly locating = signal(false);
  readonly renting = signal(false);
  readonly devicePosition = signal<DevicePosition | null>(null);
  readonly mapPosition = signal<DevicePosition | null>(null);
  readonly availability = signal<StationAvailability | null>(null);
  readonly fueraDeLaEstacion = computed(() => {
    const result = this.availability();
    return !!result?.estacion && result.estacion.distanciaMetros > (result.radioAlquilerMetros ?? 75);
  });
  readonly rentals = signal<Rental[] | null>(null);
  readonly activeRental = computed(() => this.rentals()?.find(
    (rental) => rental.state === 'START_PENDING' || rental.state === 'IN_PROGRESS',
  ));
  readonly rentalError = signal('');
  readonly historyError = signal('');
  readonly pendingAttempt = signal<CreateRentalRequest | null>(null);

  useTestCoordinates = false;
  latitude: number | null = null;
  longitude: number | null = null;

  ngOnInit(): void {
    void this.loadHistory();
    interval(5000).pipe(
      filter(() => !!this.activeRental()),
      exhaustMap(() => this.rentalsService.getMyRentals().pipe(catchError(() => EMPTY))),
      takeUntilDestroyed(this.destroyRef),
    ).subscribe((rentals) => this.rentals.set(rentals));
  }

  async searchStation(): Promise<void> {
    this.rentalError.set('');
    this.availability.set(null);
    this.devicePosition.set(null);
    this.mapPosition.set(null);
    this.position = undefined;
    const test = this.useTestCoordinates ? readTestPosition(this.latitude, this.longitude) : undefined;
    if (this.useTestCoordinates && !test) {
      this.rentalError.set('Introduce una latitud entre −90 y 90 y una longitud entre −180 y 180.');
      return;
    }
    this.locating.set(true);
    try {
      const location = await browserPosition();
      if (typeof location === 'string') {
        this.rentalError.set(location);
        return;
      }
      this.devicePosition.set(location);
      const { latitud, longitud } = location;
      const position = test ?? { latitud, longitud };
      this.position = position;
      this.mapPosition.set(test ? { ...test, accuracyMetres: 0 } : location);
      this.availability.set(await firstValueFrom(this.rentalsService.getAvailableVehicles(position)));
    } catch (error) {
      this.rentalError.set(this.readError(error, 'No se pudo consultar la estación.'));
    } finally {
      this.locating.set(false);
    }
  }

  async rent(vehicleId: number): Promise<void> {
    const station = this.availability()?.estacion;
    if (!this.access()?.paid || this.renting() || this.activeRental() || this.pendingAttempt()
      || !station || !this.position || this.fueraDeLaEstacion()) return;
    this.pendingAttempt.set({ ...this.position, requestId: crypto.randomUUID(), vehicleId, estacionId: station.id });
    await this.retryRental();
  }

  async retryRental(): Promise<void> {
    const request = this.pendingAttempt();
    if (this.renting() || !request) return;
    this.renting.set(true);
    this.rentalError.set('');
    try {
      const rental = await firstValueFrom(this.rentalsService.createRental(request));
      this.pendingAttempt.set(null);
      this.availability.set(null);
      this.rentals.update((rentals) => [rental, ...(rentals ?? []).filter((previous) => previous.id !== rental.id)]);
      if (rental.state === 'CANCELLED') {
        this.rentalError.set('La ruta no pudo iniciarse. La bicicleta sigue en la estación.');
      }
    } catch (error) {
      if (error instanceof HttpErrorResponse && error.status >= 400 && error.status < 500 && error.status !== 429) {
        this.pendingAttempt.set(null);
        this.availability.set(null);
        if (error.status === 402) void this.fee?.loadAccess();
        if (error.status === 409) void this.loadHistory();
      }
      this.rentalError.set(this.readError(error, 'No se pudo confirmar el alquiler. Comprueba el resultado de la misma solicitud.'));
    } finally {
      this.renting.set(false);
    }
  }

  async loadHistory(): Promise<void> {
    this.historyError.set('');
    try {
      this.rentals.set(await firstValueFrom(this.rentalsService.getMyRentals()));
    } catch (error) {
      this.historyError.set(this.readError(error, 'No se pudo cargar tu historial de alquileres.'));
    }
  }

  private readError(error: unknown, fallback: string): string {
    if (!(error instanceof HttpErrorResponse)) return fallback;
    return error.error?.message ?? error.error?.detail ?? fallback;
  }
}
