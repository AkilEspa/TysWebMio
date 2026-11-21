import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { VehiculoDto } from '../model/VehiculoDto';
import { Feature, MunicipioService } from '../services/municipio.service';
import { VehiculoService } from '../services/vehiculo.service';

@Component({
  selector: 'app-gestionar-vehiculos',
  standalone: true,
  imports: [FormsModule],
  templateUrl: './gestionar-vehiculos.component.html',
  styleUrl: './gestionar-vehiculos.component.css',
})
export class GestionarVehiculosComponent implements OnInit {
  private readonly vehiculoService = inject(VehiculoService);
  private readonly municipioService = inject(MunicipioService);
  private readonly destroyRef = inject(DestroyRef);

  readonly vehiculos = signal<VehiculoDto[]>([]);
  readonly estaciones = signal<Feature[]>([]);
  readonly seleccion = signal<Set<number>>(new Set());
  readonly editando = signal<VehiculoDto | null>(null);
  readonly loadingFleet = signal(true);
  readonly loadingStations = signal(true);
  readonly saving = signal(false);
  readonly fleetError = signal('');
  readonly stationError = signal('');
  readonly errorMessage = signal('');
  readonly successMessage = signal('');
  private readonly stationNames = computed(() =>
    new Map(this.estaciones().map((station) => [station.id, this.nombreEstacion(station)])),
  );

  estacionId = '';
  activo = true;
  observacion = '';

  ngOnInit(): void {
    this.cargarFlota();
    this.cargarEstaciones();
  }

  cargarFlota(): void {
    this.loadingFleet.set(true);
    this.fleetError.set('');
    this.vehiculoService.getFlota().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (fleet) => {
        this.vehiculos.set(fleet);
        this.loadingFleet.set(false);
      },
      error: (error: HttpErrorResponse) => {
        this.fleetError.set(this.readError(error, 'No se pudieron cargar las bicicletas del municipio.'));
        this.loadingFleet.set(false);
      },
    });
  }

  cargarEstaciones(): void {
    this.loadingStations.set(true);
    this.stationError.set('');
    this.municipioService.getEstaciones().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (stations) => {
        this.estaciones.set(stations);
        this.loadingStations.set(false);
      },
      error: (error: HttpErrorResponse) => {
        this.stationError.set(this.readError(error, 'No se pudieron cargar las estaciones.'));
        this.loadingStations.set(false);
      },
    });
  }

  seleccionar(id: number, selected: boolean): void {
    const selection = new Set(this.seleccion());
    if (selected) {
      selection.add(id);
    } else {
      selection.delete(id);
    }
    this.seleccion.set(selection);
  }

  ubicar(): void {
    const vehicleIds = [...this.seleccion()];
    if (this.saving() || !this.estacionId || vehicleIds.length === 0) return;

    this.iniciarGuardado();
    this.vehiculoService.ubicar(this.estacionId, vehicleIds)
      .pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        next: (updated) => {
          this.actualizarFlota(updated);
          this.seleccion.set(new Set());
          this.successMessage.set(
            updated.length === 1 ? 'Bicicleta ubicada correctamente.' : `${updated.length} bicicletas ubicadas correctamente.`,
          );
          this.saving.set(false);
          this.cargarEstaciones();
        },
        error: (error: HttpErrorResponse) => {
          this.errorMessage.set(this.readError(error, 'No se pudieron ubicar las bicicletas.'));
          this.saving.set(false);
          if (error.status === 409) this.cargarEstaciones();
        },
      });
  }

  editar(vehiculo: VehiculoDto): void {
    this.activo = vehiculo.activo === true;
    this.observacion = vehiculo.observacion ?? '';
    this.errorMessage.set('');
    this.successMessage.set('');
    this.editando.set(vehiculo);
  }

  guardarEstado(): void {
    const vehicle = this.editando();
    if (!vehicle || this.saving() || this.observacion.length > 500) return;

    this.iniciarGuardado();
    this.vehiculoService.actualizarEstado(vehicle.id, this.activo, this.observacion.trim() || null)
      .pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        next: (updated) => {
          this.actualizarFlota([updated]);
          this.editando.set(null);
          this.successMessage.set(`Estado de la bicicleta ${updated.matricula} actualizado.`);
          this.saving.set(false);
        },
        error: (error: HttpErrorResponse) => {
          this.errorMessage.set(this.readError(error, 'No se pudo guardar el estado de la bicicleta.'));
          this.saving.set(false);
        },
      });
  }

  nombreEstacion(station: Feature): string {
    return [station.nombre || 'Punto sin nombre', station.numero].filter(Boolean).join(' ');
  }

  ubicacion(vehiculo: VehiculoDto): string {
    return vehiculo.estacionId ? this.stationNames().get(vehiculo.estacionId) ?? 'En estación' : 'Sin estación';
  }

  private iniciarGuardado(): void {
    this.saving.set(true);
    this.errorMessage.set('');
    this.successMessage.set('');
  }

  private actualizarFlota(updated: VehiculoDto[]): void {
    const byId = new Map(updated.map((vehicle) => [vehicle.id, vehicle]));
    this.vehiculos.update((fleet) => fleet.map((vehicle) => byId.get(vehicle.id) ?? vehicle));
  }

  private readError(error: HttpErrorResponse, fallback: string): string {
    return typeof error.error === 'string'
      ? error.error
      : error.error?.message ?? error.error?.detail ?? fallback;
  }
}
