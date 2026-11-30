package edu.uclm.esi.tysweb.simulador.dto;

import java.util.Objects;

public record InicioAlquilerRequest(Long vehicleId, String originStationId, String destinationStationId,
        String waypointStationId, Double battery, Double metres) {

    public boolean sameTrip(InicioAlquilerRequest request) {
        return this.vehicleId.equals(request.vehicleId) && this.originStationId.equals(request.originStationId)
                && this.destinationStationId.equals(request.destinationStationId)
                && Objects.equals(this.waypointStationId, request.waypointStationId);
    }
}
