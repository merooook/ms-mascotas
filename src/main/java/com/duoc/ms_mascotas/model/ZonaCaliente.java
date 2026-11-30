package com.duoc.ms_mascotas.model;

import java.time.LocalDateTime;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Document(collection = "zonas_calientes")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ZonaCaliente {

    @Id
    private String id;

    private String geohash;

    private Estado tipoReporte;

    private Long conteo;

    private LocalDateTime fechaActualizacion;
}
