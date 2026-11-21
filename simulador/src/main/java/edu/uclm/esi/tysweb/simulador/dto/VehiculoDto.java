package edu.uclm.esi.tysweb.simulador.dto;

/**
 * VehiculoDto
 */
public record VehiculoDto(String matricula, 
        Double latitudOrigen, Double longitudOrigen, String nombreOrigen, 
        Double latitudDestino, Double longitudDestino, String nombreDestino,
        Double latitudActual, Double longitudActual, String direccion, 
        Double kmh, Double distanciaRecorrida, Double bateria) {
}



