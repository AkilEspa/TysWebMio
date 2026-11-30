import { inject } from '@angular/core';
import { CanActivateFn, Routes, Router } from '@angular/router';
import { map } from 'rxjs';
import { LoginComponent } from './login/login';
import { RegistroComponent } from './registro/registro';
import { RentalsComponent } from './rentals/rentals';
import { Usuario } from './services/usuario';
import { PasswordRecoveryComponent } from './password-recovery/password-recovery';
import { RentalAccessComponent } from './rental-access/rental-access';
import { MunicipalStationsComponent } from './rentals/municipal-stations';

const authGuard: CanActivateFn = () => {
  const usuario = inject(Usuario);
  const router = inject(Router);
  return usuario.autoLogin().pipe(
    map((session) => session ? true : router.createUrlTree(['/login'])),
  );
};

const guestGuard: CanActivateFn = () => {
  const usuario = inject(Usuario);
  const router = inject(Router);
  return usuario.autoLogin().pipe(
    map((session) => session ? router.createUrlTree(['/menu']) : true),
  );
};

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'login' },
  { path: 'recuperar-contrasena', component: PasswordRecoveryComponent },
  { path: 'nueva-contrasena', component: PasswordRecoveryComponent, data: { reset: true } },
  { path: 'activar-cuenta', component: RentalAccessComponent, data: { registration: true } },
  { path: 'login', component: LoginComponent, canActivate: [guestGuard] },
  { path: 'registro', component: RegistroComponent, canActivate: [guestGuard] },
  { path: 'menu', component: RentalsComponent, canActivate: [authGuard] },
  { path: 'estaciones', component: MunicipalStationsComponent, canActivate: [authGuard] },
  { path: '**', redirectTo: 'login' },
];
