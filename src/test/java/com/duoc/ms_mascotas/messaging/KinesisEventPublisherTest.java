package com.duoc.ms_mascotas.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.duoc.ms_mascotas.DTO.ZonaEvento;
import com.duoc.ms_mascotas.model.Estado;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import software.amazon.awssdk.services.kinesis.KinesisClient;
import software.amazon.awssdk.services.kinesis.model.PutRecordRequest;

class KinesisEventPublisherTest {

    private final KinesisClient cliente = mock(KinesisClient.class);
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void sinNombreDeStreamNoEstaHabilitado() {
        assertThat(new KinesisEventPublisher(cliente, mapper, "").habilitado()).isFalse();
        assertThat(new KinesisEventPublisher(cliente, mapper, "   ").habilitado()).isFalse();
        assertThat(new KinesisEventPublisher(cliente, mapper, "sys-tf-avistamientos").habilitado()).isTrue();
    }

    @Test
    void publicaEnElStreamConLaClaveDeParticionYElJson() {
        KinesisEventPublisher publicador = new KinesisEventPublisher(cliente, mapper, "sys-tf-avistamientos");

        publicador.publicarJson("m1", "{\"a\":1}");

        ArgumentCaptor<PutRecordRequest> captor = ArgumentCaptor.forClass(PutRecordRequest.class);
        verify(cliente).putRecord(captor.capture());
        assertThat(captor.getValue().streamName()).isEqualTo("sys-tf-avistamientos");
        assertThat(captor.getValue().partitionKey()).isEqualTo("m1");
        assertThat(captor.getValue().data().asUtf8String()).isEqualTo("{\"a\":1}");
    }

    private Set<String> campos(JsonNode nodo) {
        Set<String> nombres = new HashSet<>();
        Iterator<String> it = nodo.fieldNames();
        it.forEachRemaining(nombres::add);
        return nombres;
    }

    @Test
    void elAltaSeSerializaConLosCamposEsperadosPorLaLambda() throws Exception {
        KinesisEventPublisher publicador = new KinesisEventPublisher(cliente, mapper, "s");
        ZonaEvento alta = ZonaEvento.builder().eventoId("e1").tipoEvento("mascota.reportada").mascotaId("m1")
                .tipoReporte(Estado.EXTRAVIADO).fecha("2026-11-03T12:00:00Z").comuna("Viña del Mar")
                .latitud(-33.023).longitud(-71.555).build();

        JsonNode json = mapper.readTree(publicador.serializar(alta));

        assertThat(campos(json)).containsExactlyInAnyOrder("eventoId", "tipoEvento", "mascotaId", "tipoReporte",
                "fecha", "comuna", "latitud", "longitud");
        assertThat(json.get("tipoReporte").asText()).isEqualTo("EXTRAVIADO");
        assertThat(json.get("latitud").asDouble()).isEqualTo(-33.023);
        assertThat(json.get("longitud").asDouble()).isEqualTo(-71.555);
    }

    @Test
    void laBajaSeSerializaSoloConIdTipoYFechaSinCamposVacios() throws Exception {
        KinesisEventPublisher publicador = new KinesisEventPublisher(cliente, mapper, "s");
        ZonaEvento baja = ZonaEvento.builder().eventoId("e2").tipoEvento("mascota.retirada").mascotaId("m1")
                .fecha("2026-11-04T09:00:00Z").build();

        JsonNode json = mapper.readTree(publicador.serializar(baja));

        assertThat(campos(json)).containsExactlyInAnyOrder("eventoId", "tipoEvento", "mascotaId", "fecha");
    }
}
