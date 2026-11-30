package com.duoc.ms_mascotas.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;

import com.duoc.ms_mascotas.DTO.ZonaEvento;
import com.duoc.ms_mascotas.model.Estado;
import com.duoc.ms_mascotas.model.EventoPendiente;
import com.duoc.ms_mascotas.model.Mascota;
import com.duoc.ms_mascotas.repository.EventoPendienteRepository;

class OutboxEventosTest {

    private static final Instant AHORA = Instant.parse("2026-11-03T12:00:00Z");

    private SnsEventPublisher publisher;
    private KinesisEventPublisher kinesis;
    private EventoPendienteRepository repositorio;
    private OutboxEventos outbox;

    @BeforeEach
    void preparar() {
        publisher = mock(SnsEventPublisher.class);
        kinesis = mock(KinesisEventPublisher.class);
        repositorio = mock(EventoPendienteRepository.class);
        outbox = new OutboxEventos(publisher, kinesis, repositorio, Clock.fixed(AHORA, ZoneOffset.UTC));
        when(publisher.serializar(any(), any())).thenReturn("{\"mascotaId\":\"m1\"}");
    }

    @Test
    void siSnsFuncionaPublicaYNoGuardaNada() {
        outbox.publicar("mascota.reportada", new Object(), "m1");

        verify(publisher).publicarJson("mascota.reportada", "{\"mascotaId\":\"m1\"}");
        verify(repositorio, never()).save(any());
    }

    @Test
    void siSnsFallaElEventoQuedaGuardadoParaReintentarYNoSePropagaElError() {
        doThrow(new RuntimeException("SNS caído")).when(publisher).publicarJson(any(), any());

        outbox.publicar("mascota.reunificada", new Object(), "m1");

        ArgumentCaptor<EventoPendiente> captor = ArgumentCaptor.forClass(EventoPendiente.class);
        verify(repositorio).save(captor.capture());
        EventoPendiente guardado = captor.getValue();
        assertThat(guardado.getTipoEvento()).isEqualTo("mascota.reunificada");
        assertThat(guardado.getMascotaId()).isEqualTo("m1");
        assertThat(guardado.getPayloadJson()).isEqualTo("{\"mascotaId\":\"m1\"}");
        assertThat(guardado.getProximoIntento()).isAfter(AHORA);
        assertThat(guardado.isDescartado()).isFalse();
    }

    @Test
    void siTampocoMongoRespondeNoSePropagaElError() {
        doThrow(new RuntimeException("SNS caído")).when(publisher).publicarJson(any(), any());
        doThrow(new RuntimeException("Mongo caído")).when(repositorio).save(any());

        outbox.publicar("mascota.reportada", new Object(), "m1");
    }

    @Test
    void siNoSePuedeSerializarNoSeIntentaNada() {
        when(publisher.serializar(any(), any())).thenThrow(new IllegalStateException("no serializable"));

        outbox.publicar("mascota.reportada", new Object(), "m1");

        verify(publisher, never()).publicarJson(any(), any());
        verify(repositorio, never()).save(any());
    }

    private EventoPendiente pendiente(String id, int intentos) {
        return EventoPendiente.builder().id(id).tipoEvento("mascota.reportada").mascotaId("m1")
                .payloadJson("{\"mascotaId\":\"m1\"}").intentos(intentos).creadoEn(AHORA.minusSeconds(600))
                .proximoIntento(AHORA.minusSeconds(1)).build();
    }

    @Test
    void elReintentoExitosoPublicaYBorraElEvento() {
        when(repositorio.findByDescartadoFalseAndProximoIntentoLessThanEqualOrderByCreadoEnAsc(eq(AHORA), any(Pageable.class)))
                .thenReturn(List.of(pendiente("e1", 1)));

        outbox.reintentar();

        verify(publisher).publicarJson("mascota.reportada", "{\"mascotaId\":\"m1\"}");
        verify(repositorio).deleteById("e1");
    }

    @Test
    void siElReintentoFallaSeEsperaMasEnElSiguiente() {
        EventoPendiente evento = pendiente("e1", 1);
        when(repositorio.findByDescartadoFalseAndProximoIntentoLessThanEqualOrderByCreadoEnAsc(eq(AHORA), any(Pageable.class)))
                .thenReturn(List.of(evento));
        doThrow(new RuntimeException("SNS caído")).when(publisher).publicarJson(any(), any());

        outbox.reintentar();

        verify(repositorio, never()).deleteById(any());
        assertThat(evento.getIntentos()).isEqualTo(2);
        Duration espera = Duration.between(AHORA, evento.getProximoIntento());
        assertThat(espera).isGreaterThanOrEqualTo(Duration.ofSeconds(60)).isLessThanOrEqualTo(Duration.ofHours(1));
        verify(repositorio).save(evento);
    }

    @Test
    void laEsperaCreceYNuncaPasaDeUnaHora() {
        EventoPendiente evento = pendiente("e1", 20);
        when(repositorio.findByDescartadoFalseAndProximoIntentoLessThanEqualOrderByCreadoEnAsc(eq(AHORA), any(Pageable.class)))
                .thenReturn(List.of(evento));
        doThrow(new RuntimeException("SNS caído")).when(publisher).publicarJson(any(), any());

        outbox.reintentar();

        assertThat(Duration.between(AHORA, evento.getProximoIntento())).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void tras50IntentosSeDescartaParaRevisionManual() {
        EventoPendiente evento = pendiente("e1", OutboxEventos.MAX_INTENTOS - 1);
        when(repositorio.findByDescartadoFalseAndProximoIntentoLessThanEqualOrderByCreadoEnAsc(eq(AHORA), any(Pageable.class)))
                .thenReturn(List.of(evento));
        doThrow(new RuntimeException("SNS caído")).when(publisher).publicarJson(any(), any());

        outbox.reintentar();

        assertThat(evento.isDescartado()).isTrue();
        verify(repositorio).save(evento);
        verify(repositorio, never()).deleteById(any());
    }

    @Test
    void unEventoQueFallaNoImpideReintentarLosSiguientes() {
        EventoPendiente malo = pendiente("e1", 1);
        malo.setPayloadJson("malo");
        EventoPendiente bueno = pendiente("e2", 1);
        when(repositorio.findByDescartadoFalseAndProximoIntentoLessThanEqualOrderByCreadoEnAsc(eq(AHORA), any(Pageable.class)))
                .thenReturn(List.of(malo, bueno));
        doThrow(new RuntimeException("falla")).when(publisher).publicarJson(any(), eq("malo"));

        outbox.reintentar();

        verify(repositorio).deleteById("e2");
        verify(repositorio, never()).deleteById("e1");
    }

    // ---------- eventos de zona (stream de Kinesis) ----------

    private Mascota mascotaConZona() {
        return Mascota.builder().idMascota("m1").estado(Estado.EXTRAVIADO).tipoReporte(Estado.EXTRAVIADO)
                .comuna("Viña del Mar").ubicacion(new GeoJsonPoint(-71.55512, -33.02345)).build();
    }

    private void kinesisActivo() {
        when(kinesis.habilitado()).thenReturn(true);
        when(kinesis.serializar(any())).thenReturn("{\"z\":1}");
    }

    private ZonaEvento eventoSerializado() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(kinesis).serializar(captor.capture());
        return (ZonaEvento) captor.getValue();
    }

    private EventoPendiente pendienteDeZona(String id, String mascotaId, Instant creadoEn) {
        return EventoPendiente.builder().id(id).tipoEvento("mascota.reportada").mascotaId(mascotaId)
                .destino(OutboxEventos.DESTINO_KINESIS).payloadJson("{\"z\":1}").intentos(1).creadoEn(creadoEn)
                .proximoIntento(AHORA.minusSeconds(1)).build();
    }

    @Test
    void sinStreamConfiguradoNoSePublicaNiSeGuardaNada() {
        when(kinesis.habilitado()).thenReturn(false);

        outbox.publicarZonaAlta("mascota.reportada", mascotaConZona());
        outbox.publicarZonaBaja("mascota.retirada", mascotaConZona());

        verify(kinesis, never()).publicarJson(any(), any());
        verify(repositorio, never()).save(any());
    }

    @Test
    void elAltaLlevaTipoZonaCoordenadasRedondeadasYFecha() {
        kinesisActivo();

        outbox.publicarZonaAlta("mascota.reportada", mascotaConZona());

        ZonaEvento evento = eventoSerializado();
        assertThat(evento.getTipoEvento()).isEqualTo("mascota.reportada");
        assertThat(evento.getMascotaId()).isEqualTo("m1");
        assertThat(evento.getTipoReporte()).isEqualTo(Estado.EXTRAVIADO);
        assertThat(evento.getComuna()).isEqualTo("Viña del Mar");
        assertThat(evento.getLatitud()).isEqualTo(-33.023);
        assertThat(evento.getLongitud()).isEqualTo(-71.555);
        assertThat(evento.getFecha()).isEqualTo("2026-11-03T12:00:00Z");
        assertThat(evento.getEventoId()).isNotBlank();
        verify(kinesis).publicarJson("m1", "{\"z\":1}");
        verify(repositorio, never()).save(any());
    }

    @Test
    void unReporteAnteriorAlCampoTipoReporteLoInfiereDelEstado() {
        kinesisActivo();
        Mascota mascota = mascotaConZona();
        mascota.setTipoReporte(null);
        mascota.setEstado(Estado.ENCONTRADO);

        outbox.publicarZonaAlta("mascota.reportada", mascota);

        assertThat(eventoSerializado().getTipoReporte()).isEqualTo(Estado.ENCONTRADO);
    }

    @Test
    void sinUbicacionOSinTipoDeReporteElAltaNoSePublica() {
        kinesisActivo();
        Mascota sinUbicacion = mascotaConZona();
        sinUbicacion.setUbicacion(null);
        Mascota reunificadaSinTipo = mascotaConZona();
        reunificadaSinTipo.setTipoReporte(null);
        reunificadaSinTipo.setEstado(Estado.REUNIFICADO);

        outbox.publicarZonaAlta("mascota.reportada", sinUbicacion);
        outbox.publicarZonaAlta("mascota.reportada", reunificadaSinTipo);

        verify(kinesis, never()).publicarJson(any(), any());
    }

    @Test
    void laBajaSoloLlevaIdTipoYFechaSinCoordenadasNiCorreo() {
        kinesisActivo();

        outbox.publicarZonaBaja("mascota.retirada", mascotaConZona());

        ZonaEvento evento = eventoSerializado();
        assertThat(evento.getTipoEvento()).isEqualTo("mascota.retirada");
        assertThat(evento.getMascotaId()).isEqualTo("m1");
        assertThat(evento.getFecha()).isEqualTo("2026-11-03T12:00:00Z");
        assertThat(evento.getTipoReporte()).isNull();
        assertThat(evento.getComuna()).isNull();
        assertThat(evento.getLatitud()).isNull();
        assertThat(evento.getLongitud()).isNull();
        verify(kinesis).publicarJson("m1", "{\"z\":1}");
    }

    @Test
    void siKinesisFallaElEventoQuedaGuardadoParaReintentarConDestinoKinesis() {
        kinesisActivo();
        doThrow(new RuntimeException("Kinesis caído")).when(kinesis).publicarJson(any(), any());

        outbox.publicarZonaAlta("mascota.reportada", mascotaConZona());

        ArgumentCaptor<EventoPendiente> captor = ArgumentCaptor.forClass(EventoPendiente.class);
        verify(repositorio).save(captor.capture());
        EventoPendiente guardado = captor.getValue();
        assertThat(guardado.getTipoEvento()).isEqualTo("mascota.reportada");
        assertThat(guardado.getMascotaId()).isEqualTo("m1");
        assertThat(guardado.getDestino()).isEqualTo(OutboxEventos.DESTINO_KINESIS);
        assertThat(guardado.getPayloadJson()).isEqualTo("{\"z\":1}");
        assertThat(guardado.getProximoIntento()).isAfter(AHORA);
    }

    @Test
    void siLaMascotaYaTieneEventosEsperandoElNuevoSeGuardaDetrasSinPublicarse() {
        kinesisActivo();
        when(repositorio.existsByDestinoAndMascotaIdAndDescartadoFalse(OutboxEventos.DESTINO_KINESIS, "m1"))
                .thenReturn(true);

        outbox.publicarZonaBaja("mascota.retirada", mascotaConZona());

        verify(kinesis, never()).publicarJson(any(), any());
        verify(repositorio).save(any(EventoPendiente.class));
    }

    @Test
    void siTampocoMongoRespondeAlPublicarZonaNoSePropagaElError() {
        kinesisActivo();
        doThrow(new RuntimeException("Kinesis caído")).when(kinesis).publicarJson(any(), any());
        doThrow(new RuntimeException("Mongo caído")).when(repositorio).save(any());

        outbox.publicarZonaAlta("mascota.reportada", mascotaConZona());
    }

    @Test
    void elReintentoDeUnEventoDeZonaVaAKinesisYNoASns() {
        when(repositorio.findByDescartadoFalseAndProximoIntentoLessThanEqualOrderByCreadoEnAsc(eq(AHORA), any(Pageable.class)))
                .thenReturn(List.of(pendienteDeZona("z1", "m1", AHORA.minusSeconds(60))));

        outbox.reintentar();

        verify(kinesis).publicarJson("m1", "{\"z\":1}");
        verify(publisher, never()).publicarJson(any(), any());
        verify(repositorio).deleteById("z1");
    }

    @Test
    void unEventoSinDestinoSigueYendoASns() {
        when(repositorio.findByDescartadoFalseAndProximoIntentoLessThanEqualOrderByCreadoEnAsc(eq(AHORA), any(Pageable.class)))
                .thenReturn(List.of(pendiente("e1", 1)));

        outbox.reintentar();

        verify(publisher).publicarJson("mascota.reportada", "{\"mascotaId\":\"m1\"}");
        verify(kinesis, never()).publicarJson(any(), any());
    }

    @Test
    void unEventoDeZonaEsperaAlAnteriorDeLaMismaMascota() {
        when(repositorio.findByDescartadoFalseAndProximoIntentoLessThanEqualOrderByCreadoEnAsc(eq(AHORA), any(Pageable.class)))
                .thenReturn(List.of(pendienteDeZona("z2", "m1", AHORA.minusSeconds(10))));
        when(repositorio.existsByDestinoAndMascotaIdAndDescartadoFalseAndCreadoEnBefore(
                eq(OutboxEventos.DESTINO_KINESIS), eq("m1"), any(Instant.class))).thenReturn(true);

        outbox.reintentar();

        verify(kinesis, never()).publicarJson(any(), any());
        verify(repositorio, never()).deleteById(any());
    }

    @Test
    void siFallaUnEventoDeZonaLosSiguientesDeLaMismaMascotaEsperanPeroLosDeOtraSiSalen() {
        when(repositorio.findByDescartadoFalseAndProximoIntentoLessThanEqualOrderByCreadoEnAsc(eq(AHORA), any(Pageable.class)))
                .thenReturn(List.of(
                        pendienteDeZona("z1", "m1", AHORA.minusSeconds(30)),
                        pendienteDeZona("z2", "m1", AHORA.minusSeconds(20)),
                        pendienteDeZona("z3", "m2", AHORA.minusSeconds(10))));
        doThrow(new RuntimeException("falla")).when(kinesis).publicarJson(eq("m1"), any());

        outbox.reintentar();

        verify(kinesis, times(1)).publicarJson(eq("m1"), any()); // solo se intentó z1; z2 espera
        verify(kinesis).publicarJson(eq("m2"), any());
        verify(repositorio).deleteById("z3");
        verify(repositorio, never()).deleteById("z1");
        verify(repositorio, never()).deleteById("z2");
    }
}
