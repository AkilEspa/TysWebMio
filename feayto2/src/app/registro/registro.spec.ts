import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { provideZonelessChangeDetection } from '@angular/core';
import { Subject } from 'rxjs';
import { Registro } from './registro';
import { Usuario } from '../services/usuario';

describe('Registro', () => {
  let component: Registro;
  let fixture: ComponentFixture<Registro>;
  let response: Subject<void>;

  beforeEach(async () => {
    response = new Subject<void>();
    await TestBed.configureTestingModule({
      imports: [Registro],
      providers: [provideZonelessChangeDetection(), { provide: Usuario, useValue: { register: () => response } }],
    }).compileComponents();

    fixture = TestBed.createComponent(Registro);
    component = fixture.componentInstance;
    await fixture.whenStable();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('retira el indicador y muestra el error cuando responde el servidor', async () => {
    component.registroForm.setValue({
      nombre: 'Ana', apellidos: 'Díaz', email: 'ana@example.com', municipio: 'Ciudad Real',
      latitud: 38.98, longitud: -3.92, password: 'Bici123!', confirmPassword: 'Bici123!',
    });
    fixture.detectChanges();
    (fixture.nativeElement.querySelector('button[type=submit]') as HTMLButtonElement).click();
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('.spinner')).toBeTruthy();

    response.error(new HttpErrorResponse({ status: 503, error: { message: 'No se pudo enviar el correo.' } }));
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelector('.spinner')).toBeNull();
    expect(fixture.nativeElement.querySelector('[role=alert]').textContent).toContain('No se pudo enviar el correo.');
  });
});
