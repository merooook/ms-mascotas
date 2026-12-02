package com.duoc.ms_mascotas.messaging;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.duoc.ms_mascotas.DTO.ZonaEvento;
import com.duoc.ms_mascotas.model.Estado;
import com.duoc.ms_mascotas.model.EventoPendiente;
import com.duoc.ms_mascotas.model.Mascota;
import com.duoc.ms_mascotas.repository.EventoPendienteRepository;

/**
 * Publica eventos en SNS y en el stream de Kinesis y, si falla, los guarda en Mongo para reintentarlos con espera
 * creciente.
 *
 * Es una "bandeja de reintentos", no un outbox transaccional: el evento se guarda DESPUÉS de que el cambio ya
 * quedó en Mongo, así que cubre la caída o lentitud de SNS o Kinesis (el caso real: credenciales del lab vencidas),
 * pero no un reinicio justo entre el guardado del reporte y el intento de publicar. Una sola instancia reintenta a
 * la vez de forma segura; con varias podría publicarse un evento dos veces, y los consumidores toleran duplicados.
 *
 * Orden en Kinesis: la Lambda de zonas calientes cuenta y descuenta según el orden de los eventos de cada mascota.
 * Por eso, si una mascota ya tiene un evento esperando reintento, los nuevos eventos de esa mascota se guardan detrás
 * en vez de adelantarse, y al reintentar cada evento espera a que se publique el anterior de su misma mascota.
 */
@Component
public class OutboxEventos {

    private static final Logger log = LoggerFactory.getLogger(OutboxEventos.class);

    static final int LOTE = 20;
    static final int MAX_INTENTOS = 50;
    /** Valor de EventoPendiente.destino para los eventos del stream; null (los anteriores) es SNS. */
    public static final String DESTINO_KINESIS = "KINESIS";
    /** 3 decimales son unos 110 m: sobra para una celda de ~1 km y evita guardar la ubicación más exacta de lo necesario. */
    private static final int DECIMALES_COORDENADA = 3;
    private static final Duration ESPERA_BASE = Duration.ofSeconds(30);
    private static final Duration ESPERA_MAXIMA = Duration.ofHours(1);

    private final SnsEventPublisher publisher;
    private final KinesisEventPublisher kinesis;
    private final EventoPendienteRepository repositorio;
    private final Clock reloj;

    public OutboxEventos(SnsEventPublisher publisher, KinesisEventPublisher kinesis,
            EventoPendienteRepository repositorio, Clock reloj) {
        this.publisher = publisher;
        this.kinesis = kinesis;
        this.repositorio = repositorio;
        this.reloj = reloj;
    }

    /** Intenta publicar en SNS; si falla lo deja para reintento. Nunca lanza: el cambio ya está guardado. */
    public void publicar(String tipoEvento, Object evento, String mascotaId) {
        String json;
        try {
            json = publisher.serializar(tipoEvento, evento);
        } catch (RuntimeException e) {
            log.error("No se pudo serializar el evento {} de la mascota {}", tipoEvento, mascotaId, e);
            return;
        }
        try {
            publisher.publicarJson(tipoEvento, json);
            log.info("Evento {} publicado: idMascota={}", tipoEvento, mascotaId);
        } catch (RuntimeException e) {
            log.error("No se pudo publicar el evento {} de la mascota {}; queda para reintento", tipoEvento, mascotaId, e);
            guardarParaReintento(tipoEvento, json, mascotaId, null);
        }
    }

    /** El reporte se aprobó: la Lambda de zonas calientes cuenta esta mascota en su celda. Nunca lanza. */
    public void publicarZonaAlta(String tipoEvento, Mascota mascota) {
        if (!kinesis.habilitado()) {
            return;
        }
        if (mascota.getUbicacion() == null) {
            log.debug("Mascota sin ubicación, no se publica evento de zona: idMascota={}", mascota.getIdMascota());
            return;
        }
        Estado tipoReporte = tipoReporteDe(mascota);
        if (tipoReporte == null) {
            log.warn("No se sabe si el reporte era EXTRAVIADO o ENCONTRADO, no se publica evento de zona: idMascota={}",
                    mascota.getIdMascota());
            return;
        }
        publicarZona(ZonaEvento.builder()
                .eventoId(UUID.randomUUID().toString())
                .tipoEvento(tipoEvento)
                .mascotaId(mascota.getIdMascota())
                .tipoReporte(tipoReporte)
                .fecha(reloj.instant().toString())
                .comuna(mascota.getComuna())
                .latitud(redondear(mascota.getUbicacion().getY()))
                .longitud(redondear(mascota.getUbicacion().getX()))
                .build());
    }

    /**
     * El reporte dejó de estar activo (reunificado, eliminado o retirado): la Lambda descuenta esta mascota de la
     * celda donde la contó. Solo lleva el id: si la mascota nunca se contó, la Lambda lo ignora. Nunca lanza.
     */
    public void publicarZonaBaja(String tipoEvento, Mascota mascota) {
        if (!kinesis.habilitado()) {
            return;
        }
        publicarZona(ZonaEvento.builder()
                .eventoId(UUID.randomUUID().toString())
                .tipoEvento(tipoEvento)
                .mascotaId(mascota.getIdMascota())
                .fecha(reloj.instant().toString())
                .build());
    }

    private void publicarZona(ZonaEvento evento) {
        String mascotaId = evento.getMascotaId();
        String json;
        try {
            json = kinesis.serializar(evento);
        } catch (RuntimeException e) {
            log.error("No se pudo serializar el evento de zona {} de la mascota {}", evento.getTipoEvento(), mascotaId, e);
            return;
        }
        try {
            if (repositorio.existsByDestinoAndMascotaIdAndDescartadoFalse(DESTINO_KINESIS, mascotaId)) {
                log.info("La mascota {} ya tiene eventos de zona esperando; {} queda detrás para conservar el orden",
                        mascotaId, evento.getTipoEvento());
                guardarParaReintento(evento.getTipoEvento(), json, mascotaId, DESTINO_KINESIS);
                return;
            }
            kinesis.publicarJson(mascotaId, json);
            log.info("Evento de zona {} publicado: idMascota={}", evento.getTipoEvento(), mascotaId);
        } catch (RuntimeException e) {
            log.error("No se pudo publicar el evento de zona {} de la mascota {}; queda para reintento",
                    evento.getTipoEvento(), mascotaId, e);
            guardarParaReintento(evento.getTipoEvento(), json, mascotaId, DESTINO_KINESIS);
        }
    }

    /* Los reportes anteriores al campo tipoReporte lo infieren del estado actual, mientras no estén reunificados. */
    private Estado tipoReporteDe(Mascota mascota) {
        Estado tipo = mascota.getTipoReporte();
        if (tipo == null && mascota.getEstado() != Estado.REUNIFICADO) {
            tipo = mascota.getEstado();
        }
        return (tipo == Estado.EXTRAVIADO || tipo == Estado.ENCONTRADO) ? tipo : null;
    }

    private double redondear(double valor) {
        return BigDecimal.valueOf(valor).setScale(DECIMALES_COORDENADA, RoundingMode.HALF_UP).doubleValue();
    }

    private void guardarParaReintento(String tipoEvento, String json, String mascotaId, String destino) {
        try {
            Instant ahora = reloj.instant();
            repositorio.save(EventoPendiente.builder()
                    .tipoEvento(tipoEvento).mascotaId(mascotaId).payloadJson(json).destino(destino).intentos(1)
                    .creadoEn(ahora).proximoIntento(ahora.plus(ESPERA_BASE)).build());
        } catch (RuntimeException e) {
            /* ni siquiera Mongo respondió: queda solo el log de arriba */
            log.error("No se pudo guardar el evento {} de la mascota {} para reintento", tipoEvento, mascotaId, e);
        }
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
    public void reintentar() {
        Instant ahora = reloj.instant();
        List<EventoPendiente> pendientes = repositorio
                .findByDescartadoFalseAndProximoIntentoLessThanEqualOrderByCreadoEnAsc(ahora, PageRequest.of(0, LOTE));
        /* mascotas cuyo evento de zona falló en esta pasada: sus eventos siguientes esperan, para no cambiar el orden */
        Set<String> mascotasEsperando = new HashSet<>();
        for (EventoPendiente evento : pendientes) {
            boolean deZona = DESTINO_KINESIS.equals(evento.getDestino());
            if (deZona && (mascotasEsperando.contains(evento.getMascotaId()) || debeEsperarAlAnterior(evento))) {
                continue;
            }
            try {
                if (deZona) {
                    kinesis.publicarJson(evento.getMascotaId(), evento.getPayloadJson());
                } else {
                    publisher.publicarJson(evento.getTipoEvento(), evento.getPayloadJson());
                }
                repositorio.deleteById(evento.getId());
                log.info("Evento {} reenviado tras {} intento(s): idMascota={}",
                        evento.getTipoEvento(), evento.getIntentos(), evento.getMascotaId());
            } catch (RuntimeException e) {
                if (deZona) {
                    mascotasEsperando.add(evento.getMascotaId());
                }
                registrarFallo(evento, ahora, e);
            }
        }
    }

    /* Un evento de zona no sale mientras haya otro más viejo de la misma mascota sin publicar. Si no se puede
     * consultar, también espera: es mejor retrasarlo que adelantarlo. */
    private boolean debeEsperarAlAnterior(EventoPendiente evento) {
        try {
            return repositorio.existsByDestinoAndMascotaIdAndDescartadoFalseAndCreadoEnBefore(
                    DESTINO_KINESIS, evento.getMascotaId(), evento.getCreadoEn());
        } catch (RuntimeException e) {
            log.warn("No se pudo comprobar el orden del evento {}; se reintenta después", evento.getId());
            return true;
        }
    }

    private void registrarFallo(EventoPendiente evento, Instant ahora, RuntimeException e) {
        int intentos = evento.getIntentos() + 1;
        evento.setIntentos(intentos);
        if (intentos >= MAX_INTENTOS) {
            evento.setDescartado(true);
            log.error("Evento {} de la mascota {} descartado tras {} intentos; requiere revision manual",
                    evento.getTipoEvento(), evento.getMascotaId(), intentos);
        } else {
            long segundos = Math.min(ESPERA_BASE.toSeconds() * (1L << Math.min(intentos - 1, 10)), ESPERA_MAXIMA.toSeconds());
            evento.setProximoIntento(ahora.plusSeconds(segundos));
            log.warn("Reintento {} del evento {} fallo ({}); proximo en {} s",
                    intentos, evento.getTipoEvento(), e.getClass().getSimpleName(), segundos);
        }
        try {
            repositorio.save(evento);
        } catch (RuntimeException ex) {
            log.error("No se pudo actualizar el evento pendiente {}", evento.getId(), ex);
        }
    }
}
