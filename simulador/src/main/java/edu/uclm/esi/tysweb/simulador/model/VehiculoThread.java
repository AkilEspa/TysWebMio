package edu.uclm.esi.tysweb.simulador.model;

import java.util.List;
import java.util.Locale;

import edu.uclm.esi.tysweb.simulador.dto.Instruction;

public class VehiculoThread {
    private static final int INTERVALO_SEGUNDOS = 10;

    private record Etapa(Instruction instruction, double metres) {
        Etapa(Instruction instruction) {
            this(instruction, parseDistance(instruction.distance()));
            validatePoint(instruction.orig());
            validatePoint(instruction.dest());
        }
    }

    private final Vehiculo vehiculo;
    private final List<Etapa> etapas;

    public VehiculoThread(Vehiculo vehiculo) {
        this.vehiculo = vehiculo;
        this.etapas = vehiculo.getInstrucciones().stream().map(Etapa::new).filter(etapa -> etapa.metres() > 0).toList();
        if (this.etapas.isEmpty()) throw new IllegalArgumentException("La ruta no tiene distancia.");
    }

    public boolean recorrer() {
        int index = 0;
        double offset = this.vehiculo.getPosicion().metres();
        // Al recuperar un alquiler, se salta la distancia ya persistida.
        while (index < this.etapas.size() && offset >= this.etapas.get(index).metres()) {
            offset -= this.etapas.get(index++).metres();
        }

        while (index < this.etapas.size()) {
            try {
                Thread.sleep(INTERVALO_SEGUNDOS * 1000L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return false;
            }
            double remaining = this.vehiculo.getMps() * INTERVALO_SEGUNDOS;
            while (remaining > 0 && index < this.etapas.size()) {
                Etapa stage = this.etapas.get(index);
                double available = stage.metres() - offset;
                double advance = Math.min(remaining, available);
                offset += advance;
                this.avanzar(stage.instruction(), offset / stage.metres(), advance);
                remaining -= advance;
                if (advance == available) {
                    index++;
                    offset = 0;
                }
            }
            this.vehiculo.recalculateKmh();
        }

        var destination = this.vehiculo.getDestino();
        this.vehiculo.avanzar(destination.getLatitude(), destination.getLongitude(), destination.getName(), 0);
        return true;
    }

    private void avanzar(Instruction instruction, double fraction, double metres) {
        double longitude = interpolate(instruction.orig().get(0), instruction.dest().get(0), fraction);
        double latitude = interpolate(instruction.orig().get(1), instruction.dest().get(1), fraction);
        this.vehiculo.avanzar(latitude, longitude, instruction.description(), metres);
    }

    private static double interpolate(double origin, double destination, double fraction) {
        return origin + (destination - origin) * fraction;
    }

    private static void validatePoint(List<Double> point) {
        if (point == null || point.size() < 2 || point.get(0) == null || point.get(1) == null
                || !Double.isFinite(point.get(0)) || !Double.isFinite(point.get(1))
                || Math.abs(point.get(0)) > 180 || Math.abs(point.get(1)) > 90) {
            throw new IllegalArgumentException("La ruta contiene coordenadas inválidas.");
        }
    }

    private static double parseDistance(String distance) {
        if (distance == null) throw new IllegalArgumentException("Falta la distancia de una instrucción.");
        String value = distance.strip().toLowerCase(Locale.ROOT).replace(',', '.');
        double metres = value.endsWith("km")
                ? Double.parseDouble(value.substring(0, value.length() - 2).strip()) * 1000
                : Double.parseDouble(value.replace("m", "").strip());
        if (!Double.isFinite(metres) || metres < 0) throw new IllegalArgumentException("La distancia de la ruta no es válida.");
        return metres;
    }
}
