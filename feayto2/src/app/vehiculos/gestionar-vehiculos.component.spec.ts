import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { vi } from 'vitest';
import { VehiculoDto } from '../model/VehiculoDto';
import { MunicipioService } from '../services/municipio.service';
import { VehiculoService } from '../services/vehiculo.service';
import { GestionarVehiculosComponent } from './gestionar-vehiculos.component';

describe('GestionarVehiculosComponent', () => {
  const bike = {
    id: 1, matricula: '0001', bateria: 100, activo: true, estacionId: null, observacion: null,
  } as VehiculoDto;
  const station = {
    id: 'estacion-1', nombre: 'Plaza Mayor', numero: '2', latitud: 38.98, longitud: -3.92,
    capacidad: 3, ocupadas: 1,
  };

  let fixture: ComponentFixture<GestionarVehiculosComponent>;
  let ubicar: ReturnType<typeof vi.fn>;
  let actualizarEstado: ReturnType<typeof vi.fn>;
  let getEstaciones: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    ubicar = vi.fn(() => of([{ ...bike, estacionId: station.id }, { ...bike, id: 2, estacionId: station.id }]));
    actualizarEstado = vi.fn(() => of({ ...bike, activo: false, observacion: 'Pinchada' }));
    getEstaciones = vi.fn(() => of([station]));
    await TestBed.configureTestingModule({
      imports: [GestionarVehiculosComponent],
      providers: [
        { provide: VehiculoService, useValue: {
          getFlota: () => of([bike, { ...bike, id: 2, matricula: '0002' }]), ubicar, actualizarEstado,
        } },
        { provide: MunicipioService, useValue: { getEstaciones } },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(GestionarVehiculosComponent);
    fixture.detectChanges();
    await fixture.whenStable();
  });

  it('ubica la selección en una estación y actualiza su ocupación', async () => {
    const panel = fixture.nativeElement as HTMLElement;
    expect(panel.querySelector('#fleet-station')?.textContent).toContain('1 de 3 ocupadas');
    panel.querySelectorAll<HTMLInputElement>('input[type="checkbox"]').forEach((checkbox) => checkbox.click());
    const stationSelect = panel.querySelector<HTMLSelectElement>('#fleet-station')!;
    stationSelect.value = station.id;
    stationSelect.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    panel.querySelector<HTMLFormElement>('#placement-title + form')!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(ubicar).toHaveBeenCalledWith(station.id, [1, 2]);
    expect(getEstaciones).toHaveBeenCalledTimes(2);
    expect(fixture.componentInstance.seleccion().size).toBe(0);
  });

  it('edita el estado y guarda la observación de la bicicleta elegida', async () => {
    const panel = fixture.nativeElement as HTMLElement;
    panel.querySelector<HTMLButtonElement>('button[aria-label="Editar estado de la bicicleta 0001"]')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    const active = panel.querySelector<HTMLSelectElement>('#fleet-active')!;
    active.selectedIndex = 1;
    active.dispatchEvent(new Event('change'));
    const note = panel.querySelector<HTMLTextAreaElement>('#fleet-observation')!;
    note.value = '  Pinchada  ';
    note.dispatchEvent(new Event('input'));
    panel.querySelector<HTMLFormElement>('#administrative-title + form')!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(actualizarEstado).toHaveBeenCalledWith(1, false, 'Pinchada');
    expect(panel.textContent).toContain('Pinchada');
  });
});
