package com.duoc.ms_mascotas.repository;

import java.util.List;

import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import com.duoc.ms_mascotas.model.Estado;
import com.duoc.ms_mascotas.model.ZonaCaliente;

public interface ZonaCalienteRepository extends MongoRepository<ZonaCaliente, String> {

    List<ZonaCaliente> findByTipoReporte(Estado tipoReporte);

    @Query("{ 'tipoReporte': ?0, 'conteo': { $gte: ?1 } }")
    List<ZonaCaliente> findByTipoReporteAndContteoGreaterThanOrEqual(Estado tipoReporte, Long umbral);

    List<ZonaCaliente> findByContteoGreaterThanOrEqual(Long umbral);
}
