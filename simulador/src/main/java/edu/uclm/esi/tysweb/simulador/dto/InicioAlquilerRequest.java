package edu.uclm.esi.tysweb.simulador.dto;

public record InicioAlquilerRequest(Long vehicleId, String originStationId, String destinationStationId,
        Double battery, Double metres) {

    public boolean sameTrip(InicioAlquilerRequest request) {
        return this.vehicleId.equals(request.vehicleId) && this.originStationId.equals(request.originStationId)
                && this.destinationStationId.equals(request.destinationStationId);
    }
}
