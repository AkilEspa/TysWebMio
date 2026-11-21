package edu.uclm.esi.tysweb.bealquileres.dto;

import edu.uclm.esi.tysweb.bealquileres.model.Vehiculo;

/**
 * VehiculoDto
 */
public record VehiculoDto(Long id, String matricula, Double latitudActual, Double longitudActual,
    Double distanciaTotal, Double bateria, Boolean activo, String municipio, String estadoCompra,
    String estacionId, String observacion) {

    public static VehiculoDto from(Vehiculo vehicle) {
        String state = vehicle.getMunicipio() != null ? "ASIGNADA"
                : vehicle.getReservaCompra() != null ? "PREASIGNADA" : "SIN_ASIGNAR";
        return new VehiculoDto(vehicle.getId(), vehicle.getMatricula(), vehicle.getLatitud(), vehicle.getLongitud(),
                vehicle.getDistanciaTotal(), vehicle.getBateria(), vehicle.getActivo(),
                vehicle.getMunicipio() == null ? null : vehicle.getMunicipio().getName(), state,
                vehicle.getEstacion() == null ? null : vehicle.getEstacion().getId(), vehicle.getObservacion());
    }
}
