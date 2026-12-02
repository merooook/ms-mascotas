package com.duoc.ms_mascotas.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import com.duoc.ms_mascotas.model.EventoPendiente;

public interface EventoPendienteRepository extends MongoRepository<EventoPendiente, String> {

    /* los más viejos primero: se conserva el orden en que ocurrieron los cambios */
    List<EventoPendiente> findByDescartadoFalseAndProximoIntentoLessThanEqualOrderByCreadoEnAsc(Instant ahora, Pageable pagina);

    /* orden de los eventos de zona de una misma mascota: no se publica uno nuevo ni uno posterior mientras haya otro esperando */
    boolean existsByDestinoAndMascotaIdAndDescartadoFalse(String destino, String mascotaId);

    boolean existsByDestinoAndMascotaIdAndDescartadoFalseAndCreadoEnBefore(String destino, String mascotaId, Instant antes);

    long countByDescartadoFalse();

    long countByDescartadoTrue();
}
