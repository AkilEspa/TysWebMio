import { AsyncPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, Input, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { Observable } from 'rxjs';
import { ConsultarMapa } from '../consultar-mapa/consultar-mapa';
import { EstadoMunicipio, Feature, MunicipioService, PaginaPuntos } from '../services/municipio.service';
import { Usuario } from '../services/usuario';
import { UbicarEstaciones } from '../ubicar-estaciones/ubicar-estaciones';

type Operation = 'estado' | 'cargar' | 'buscar' | 'guardar';

@Component({
  selector: 'app-ubicar-estacion',
  standalone: true,
  imports: [AsyncPipe, FormsModule, ConsultarMapa, UbicarEstaciones],
  templateUrl: './ubicar-estacion.component.html',
  styleUrl: './ubicar-estacion.component.css',
})
export class UbicarEstacionComponent implements OnInit {
  @Input() soloCarga = false;
  private readonly municipioService = inject(MunicipioService);
  private readonly destroyRef = inject(DestroyRef);

  readonly session$ = inject(Usuario).session$;
  readonly estado = signal<EstadoMunicipio | null>(null);
  readonly pagina = signal<PaginaPuntos | null>(null);
  readonly seleccionado = signal<Feature | null>(null);
  readonly operacion = signal<Operation | null>(null);
  readonly errorMessage = signal('');
  readonly successMessage = signal('');
  readonly verEstaciones = signal(false);

  busqueda = '';
  capacidad: number | null = null;
  private busquedaAplicada = '';

  ngOnInit(): void {
    this.consultarEstado();
  }

  consultarEstado(): void {
    this.request('estado', this.municipioService.getEstado(), (estado) => {
      this.estado.set(estado);
      if (estado.cargado && !this.soloCarga) this.buscarPuntos();
    }, 'No se pudo consultar el municipio.');
  }

  cargarMunicipio(): void {
    if (this.operacion() || this.estado()?.cargado !== false) return;
    this.request('cargar', this.municipioService.cargarMunicipio(), (estado) => {
      this.estado.set(estado);
      this.successMessage.set('Municipio cargado. Ya puedes ubicar estaciones.');
    }, 'No se pudieron cargar los puntos de interés.');
  }

  buscarPuntos(): void {
    if (this.operacion()) return;
    this.busquedaAplicada = this.busqueda.trim();
    this.verPagina(0);
  }

  verPagina(page: number): void {
    if (this.operacion() || page < 0) return;
    this.seleccionado.set(null);
    this.successMessage.set('');
    this.request('buscar', this.municipioService.getPuntos(this.busquedaAplicada, page), (pagina) => {
      this.pagina.set(pagina);
    }, 'No se pudieron consultar los puntos de interés.');
  }

  seleccionarPunto(punto: Feature): void {
    if (this.operacion() || punto.capacidad !== null) return;
    this.seleccionado.set(punto);
    this.errorMessage.set('');
    this.successMessage.set('');
  }

  ubicarEstacion(): void {
    const point = this.seleccionado();
    const capacity = this.capacidad;
    if (this.operacion() || !point || capacity === null) return;

    if (!Number.isInteger(capacity) || capacity < 1 || capacity > 2147483647) {
      this.errorMessage.set('Indica una capacidad entera de al menos una bicicleta.');
      return;
    }

    this.request('guardar', this.municipioService.setEstacion(point.id, capacity), (station) => {
      this.pagina.update((page) => page && {
        ...page,
        puntos: page.puntos.map((candidate) => candidate.id === station.id ? station : candidate),
      });
      this.seleccionado.set(null);
      this.capacidad = null;
      this.successMessage.set('Estación ubicada correctamente.');
    }, 'No se pudo ubicar la estación.');
  }

  private request<T>(operation: Operation, task: Observable<T>, success: (value: T) => void, fallback: string): void {
    if (this.operacion()) return;

    this.operacion.set(operation);
    this.errorMessage.set('');
    task.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (value) => {
        this.operacion.set(null);
        success(value);
      },
      error: (error: HttpErrorResponse) => {
        this.operacion.set(null);
        this.errorMessage.set(error.error?.message ?? error.error?.detail ?? fallback);
      },
    });
  }
}
