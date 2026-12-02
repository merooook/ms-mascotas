package com.duoc.ms_mascotas.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

// La Lambda mantiene un documento por celda: el _id es la celda geohash y lleva un contador por tipo de reporte.
@Document(collection = "zonas_calientes")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ZonaCaliente {

    @Id
    private String id;

    private Long perdidas;

    private Long encontradas;
}
