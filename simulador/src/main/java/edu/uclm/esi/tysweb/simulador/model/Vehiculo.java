package edu.uclm.esi.tysweb.simulador.model;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import edu.uclm.esi.tysweb.simulador.auxiliares.Poisson;
import edu.uclm.esi.tysweb.simulador.dto.Instruction;
import edu.uclm.esi.tysweb.simulador.dto.PuntoRutaDto;

public class Vehiculo {
    public record Posicion(double latitude, double longitude, String street, double metres, double battery, double kmh) {}

    private final Feature origen;
    private final Feature destino;
    private List<Instruction> ruta;

    private volatile Posicion posicion;
    private final long matricula;
    private double kmh;

    public Vehiculo(long matricula, Feature origen, Feature destino) {
        this(matricula, origen, destino, 100, 0);
    }

    public Vehiculo(long matricula, Feature origen, Feature destino, double battery, double metres) {
        this.matricula = matricula;
        this.origen = origen;
        this.destino = destino;
        this.recalculateKmh();
        this.posicion = new Posicion(origen.getLatitude(), origen.getLongitude(), null, metres, battery, this.kmh);
    }

    public double getMps() {
        return kmh / 3.6;
    }

    public double getKmh() {
        return kmh;
    }

    public void recalculateKmh() {
        this.kmh = Poisson.velocidadAleatoria();
    }

    public Feature getOrigen() {
        return origen;
    }

    public Feature getDestino() {
        return destino;
    }

    public void setRuta(List<Instruction> ruta) {
        this.ruta = ruta;
    }

    public List<Instruction> getInstrucciones() {
        return this.ruta;
    }

    public Posicion getPosicion() {
        return this.posicion;
    }

    void avanzar(double latitude, double longitude, String street, double metres) {
        Posicion previous = this.posicion;
        double battery = Math.max(0, previous.battery() - metres * 100 / 50_000);
        this.posicion = new Posicion(latitude, longitude, street, previous.metres() + metres, battery, this.kmh);
    }

    public long getMatricula() {
        return matricula;
    }

    public void arrancar(Consumer<Boolean> onFinish) {
        var recorrido = new VehiculoThread(this);
        Thread thread = new Thread(() -> {
            boolean arrived = false;
            try {
                arrived = recorrido.recorrer();
            } finally {
                onFinish.accept(arrived);
            }
        }, "simulacion-bicicleta-" + this.matricula);
        thread.setDaemon(true);
        thread.start();
    }

    public List<PuntoRutaDto> getRuta() {
        List<PuntoRutaDto> puntos = new ArrayList<>();
        if (this.ruta == null || this.ruta.isEmpty()) 
            return puntos;

        Instruction primera = this.ruta.get(0);
        puntos.add(
                new PuntoRutaDto(
                        primera.orig().get(1),
                        primera.orig().get(0)));

        for (Instruction instruction : this.ruta) {
            puntos.add(
                    new PuntoRutaDto(
                            instruction.dest().get(1),
                            instruction.dest().get(0)));
        }

        return puntos;
    }
}
