import { DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { firstValueFrom, timeout } from 'rxjs';
import { DevicePosition, MunicipalStations, RentalsService, Station } from '../services/rentals';
import { browserPosition, readTestPosition } from './device-location';
import { RentalStationMap } from './rental-station-map';

@Component({
  selector: 'app-municipal-stations',
  standalone: true,
  imports: [FormsModule, DecimalPipe, RentalStationMap],
  templateUrl: './municipal-stations.html',
  styleUrls: ['./rentals.scss', './municipal-stations.scss'],
})
export class MunicipalStationsComponent {
  private readonly rentals = inject(RentalsService);
  private readonly destroyRef = inject(DestroyRef);
  readonly position = signal<DevicePosition | null>(null);
  readonly result = signal<MunicipalStations | null>(null);
  readonly selected = signal<Station | null>(null);
  readonly loading = signal(false);
  readonly error = signal('');
  useTestCoordinates = false;
  latitude: number | null = null;
  longitude: number | null = null;

  async search(): Promise<void> {
    if (this.loading()) return;
    this.error.set('');
    this.result.set(null);
    this.selected.set(null);
    this.position.set(null);
    const test = this.useTestCoordinates ? readTestPosition(this.latitude, this.longitude) : undefined;
    if (this.useTestCoordinates && !test) {
      this.error.set('Introduce una latitud entre −90 y 90 y una longitud entre −180 y 180.');
      return;
    }

    this.loading.set(true);
    try {
      const real = await browserPosition();
      if (typeof real === 'string') {
        this.error.set(real);
        return;
      }
      const position = test ? { ...test, accuracyMetres: 0 } : real;
      this.position.set(position);
      const result = await firstValueFrom(this.rentals.getMunicipalStations(position).pipe(
        timeout(25_000), takeUntilDestroyed(this.destroyRef),
      ), { defaultValue: null });
      this.result.set(result);
      this.selected.set(result?.estaciones[0] ?? null);
    } catch (error) {
      this.error.set(error instanceof HttpErrorResponse
        ? error.error?.message ?? 'No se pudieron consultar las estaciones.'
        : 'No se pudieron consultar las estaciones.');
    } finally {
      this.loading.set(false);
    }
  }
}
