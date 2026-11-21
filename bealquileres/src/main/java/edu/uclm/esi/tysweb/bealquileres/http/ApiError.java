package edu.uclm.esi.tysweb.bealquileres.http;

record ApiError(int status, String message) {
    static ApiError forStatus(int status) {
        String message = switch (status) {
            case 400 -> "La petición contiene datos inválidos o incompletos.";
            case 401 -> "Inicia sesión para continuar.";
            case 403 -> "No tienes permiso para realizar esta operación.";
            case 404 -> "El recurso solicitado no existe.";
            case 405 -> "El método HTTP no está permitido para este recurso.";
            case 406 -> "El recurso no puede devolverse en el formato solicitado.";
            case 409 -> "La operación entra en conflicto con el estado actual del recurso.";
            case 410 -> "El recurso solicitado ya no está disponible.";
            case 413 -> "La petición supera el tamaño permitido.";
            case 415 -> "El formato del contenido de la petición no es compatible.";
            case 502 -> "Un servicio externo no respondió correctamente.";
            case 503 -> "Un servicio necesario no está disponible temporalmente.";
            default -> status >= 500
                    ? "No se pudo completar la operación por un error interno."
                    : "No se pudo procesar la petición.";
        };
        return new ApiError(status, message);
    }
}
