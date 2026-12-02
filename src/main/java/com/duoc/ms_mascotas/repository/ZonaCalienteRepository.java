package com.duoc.ms_mascotas.repository;

import java.util.List;

import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import com.duoc.ms_mascotas.model.ZonaCaliente;

public interface ZonaCalienteRepository extends MongoRepository<ZonaCaliente, String> {

    @Query("{ $or: [ { perdidas: { $gte: ?0 } }, { encontradas: { $gte: ?0 } } ] }")
    List<ZonaCaliente> findConAlMenos(long umbral);
}
