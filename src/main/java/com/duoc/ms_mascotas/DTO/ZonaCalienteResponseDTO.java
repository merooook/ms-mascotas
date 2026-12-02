package com.duoc.ms_mascotas.DTO;

import com.duoc.ms_mascotas.model.Estado;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ZonaCalienteResponseDTO {

    private String geohash;

    private Estado tipoReporte;

    private Long conteo;
}
