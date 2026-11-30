package com.duoc.ms_mascotas.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.duoc.ms_mascotas.DTO.ZonaCalienteResponseDTO;
import com.duoc.ms_mascotas.model.Estado;
import com.duoc.ms_mascotas.model.ZonaCaliente;
import com.duoc.ms_mascotas.repository.ZonaCalienteRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ZonaCalienteService {

    private final ZonaCalienteRepository repository;

    private static final Long UMBRAL_MINIMO_DEFAULT = 1L;

    public List<ZonaCalienteResponseDTO> obtenerZonasCalientes(Estado tipoReporte, Long umbral) {
        if (umbral == null || umbral <= 0) {
            umbral = UMBRAL_MINIMO_DEFAULT;
        }

        List<ZonaCaliente> zonas;

        if (tipoReporte != null) {
            zonas = repository.findByTipoReporteAndContteoGreaterThanOrEqual(tipoReporte, umbral);
        } else {
            zonas = repository.findByContteoGreaterThanOrEqual(umbral);
        }

        return zonas.stream()
                .map(zona -> ZonaCalienteResponseDTO.builder()
                        .geohash(zona.getGeohash())
                        .tipoReporte(zona.getTipoReporte())
                        .conteo(zona.getConteo())
                        .build())
                .toList();
    }
}
