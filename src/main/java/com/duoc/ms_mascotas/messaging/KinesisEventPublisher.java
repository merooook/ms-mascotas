package com.duoc.ms_mascotas.messaging;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.kinesis.KinesisClient;
import software.amazon.awssdk.services.kinesis.model.PutRecordRequest;

/**
 * Publica un evento en el stream de Kinesis de avistamientos. Sin nombre de stream configurado
 * (aws.kinesis.stream-name) no publica nada: el servicio funciona igual, solo sin el conteo de zonas calientes.
 *
 * La clave de partición es el id de la mascota: todos los eventos de una misma mascota van al mismo shard y se leen
 * en el orden en que se publicaron, que es lo que necesita la Lambda para contar y descontar bien.
 */
@Component
public class KinesisEventPublisher {

    private final KinesisClient kinesisClient;
    private final ObjectMapper objectMapper;
    private final String streamName;

    public KinesisEventPublisher(KinesisClient kinesisClient, ObjectMapper objectMapper,
            @Value("${aws.kinesis.stream-name:}") String streamName) {
        this.kinesisClient = kinesisClient;
        this.objectMapper = objectMapper;
        this.streamName = streamName;
    }

    public boolean habilitado() {
        return streamName != null && !streamName.isBlank();
    }

    /** JSON del evento; separado de la publicación para poder guardarlo y reintentarlo si Kinesis falla. */
    public String serializar(Object evento) {
        try {
            return objectMapper.writeValueAsString(evento);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar el evento de zona", e);
        }
    }

    public void publicarJson(String claveDeParticion, String json) {
        kinesisClient.putRecord(PutRecordRequest.builder()
                .streamName(streamName)
                .partitionKey(claveDeParticion)
                .data(SdkBytes.fromUtf8String(json))
                .build());
    }
}
