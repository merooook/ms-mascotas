package com.duoc.ms_mascotas.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.Date;
import java.util.List;

import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.duoc.ms_mascotas.DTO.ZonaCalienteResponseDTO;
import com.duoc.ms_mascotas.messaging.OutboxEventos;
import com.duoc.ms_mascotas.model.Estado;

/**
 * Lee la colección con documentos escritos igual que la Lambda (un documento por celda: _id, perdidas, encontradas,
 * centro, actualizadoEn). Los mocks no pueden validar que el modelo y la consulta calcen con ese formato. Usa un Mongo
 * en localhost:27017; si no hay uno las pruebas se omiten.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = "spring.mongodb.uri=mongodb://localhost:27017/sanos_mascotas_test?serverSelectionTimeoutMS=1500")
class ZonaCalienteMongoTest {

    @Autowired
    private ZonaCalienteService servicio;
    @Autowired
    private MongoTemplate mongo;

    @MockitoBean
    private OutboxEventos eventos;

    @BeforeEach
    void requiereMongo() {
        boolean disponible;
        try {
            mongo.getDb().runCommand(new Document("ping", 1));
            disponible = true;
        } catch (RuntimeException e) {
            disponible = false;
        }
        assumeTrue(disponible, "No hay un Mongo en localhost:27017: se omiten las pruebas contra Mongo real");
        mongo.getDb().drop();
    }

    private void celda(String id, int perdidas, int encontradas) {
        mongo.getCollection("zonas_calientes").insertOne(new Document("_id", id)
                .append("perdidas", perdidas)
                .append("encontradas", encontradas)
                .append("centro", new Document("lat", -33.03).append("lng", -71.55))
                .append("actualizadoEn", new Date()));
    }

    @Test
    void leeElFormatoQueEscribeLaLambda() {
        celda("c23nb1", 5, 0);
        celda("c23nb2", 2, 3);

        List<ZonaCalienteResponseDTO> resultado = servicio.obtenerZonasCalientes(null, null);

        assertThat(resultado).extracting(z -> z.getGeohash() + ":" + z.getTipoReporte() + ":" + z.getConteo())
                .containsExactlyInAnyOrder("c23nb1:EXTRAVIADO:5", "c23nb2:EXTRAVIADO:2", "c23nb2:ENCONTRADO:3");
    }

    @Test
    void elUmbralYElTipoFiltranContraMongoReal() {
        celda("c23nb1", 5, 0);
        celda("c23nb2", 2, 3);

        assertThat(servicio.obtenerZonasCalientes(null, 3L))
                .extracting(z -> z.getGeohash() + ":" + z.getTipoReporte())
                .containsExactlyInAnyOrder("c23nb1:EXTRAVIADO", "c23nb2:ENCONTRADO");
        assertThat(servicio.obtenerZonasCalientes(Estado.ENCONTRADO, 1L))
                .extracting(ZonaCalienteResponseDTO::getGeohash).containsExactly("c23nb2");
    }

    @Test
    void sinDocumentosDevuelveVacio() {
        assertThat(servicio.obtenerZonasCalientes(null, null)).isEmpty();
    }
}
