import { DevicePosition, Position } from '../services/rentals';

export async function browserPosition(): Promise<DevicePosition | string> {
  if (!window.isSecureContext) return 'Abre la página por HTTPS o desde localhost para usar la ubicación.';
  const geolocation = navigator.geolocation;
  if (!geolocation) return 'Este navegador no permite consultar la ubicación del dispositivo.';

  return new Promise((resolve) => {
    const found: PositionCallback = ({ coords }) => resolve({
      latitud: coords.latitude, longitud: coords.longitude, accuracyMetres: coords.accuracy,
    });
    const failed: PositionErrorCallback = ({ code, PERMISSION_DENIED, TIMEOUT }) => {
      if (code === PERMISSION_DENIED) {
        resolve('Permite el acceso a la ubicación en el navegador y en el dispositivo.');
      } else if (code === TIMEOUT) {
        resolve('La ubicación tardó demasiado. Comprueba que los servicios de ubicación estén activados y vuelve a buscar.');
      } else {
        resolve('El dispositivo no pudo determinar su ubicación. Revisa los ajustes de ubicación y vuelve a buscar.');
      }
    };
    geolocation.getCurrentPosition(found, (error) => {
      if (error.code === error.PERMISSION_DENIED) {
        failed(error);
        return;
      }
      geolocation.getCurrentPosition(found, failed, { enableHighAccuracy: true, timeout: 25000 });
    }, { maximumAge: 60000, timeout: 15000 });
  });
}

export function readTestPosition(latitud: number | null, longitud: number | null): Position | undefined {
  if (latitud === null || longitud === null || !Number.isFinite(latitud) || !Number.isFinite(longitud)
    || Math.abs(latitud) > 90 || Math.abs(longitud) > 180) return;
  return { latitud, longitud };
}
