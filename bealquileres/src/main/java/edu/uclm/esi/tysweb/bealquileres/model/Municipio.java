package edu.uclm.esi.tysweb.bealquileres.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.time.Instant;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;

@Entity
public class Municipio {
    @Id @Column(length = 36)
    private String id;

    @Column(unique = true, nullable = false)
    private String name;

    private Instant featuresLoadedAt;

    @OneToMany(mappedBy = "municipio", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Feature> features = new ArrayList<>();

    public Municipio() {
        this.id = UUID.randomUUID().toString();
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean hasLoadedFeatures() {
        return this.featuresLoadedAt != null;
    }

    public void markFeaturesLoaded(Instant loadedAt) {
        this.featuresLoadedAt = loadedAt;
    }

    public List<Feature> getFeatures() {
        return features;
    }

    public void setFeatures(List<Feature> features) {
        this.features = features;
    }

}
