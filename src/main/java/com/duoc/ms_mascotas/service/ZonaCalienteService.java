package com.duoc.ms_mascotas.service;

import java.util.ArrayList;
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

    private static final long UMBRAL_MINIMO_DEFAULT = 1L;

    private final ZonaCalienteRepository repository;

    public List<ZonaCalienteResponseDTO> obtenerZonasCalientes(Estado tipoReporte, Long umbral) {
        long minimo = (umbral == null || umbral <= 0) ? UMBRAL_MINIMO_DEFAULT : umbral;

        List<ZonaCalienteResponseDTO> resultado = new ArrayList<>();
        for (ZonaCaliente zona : repository.findConAlMenos(minimo)) {
            agregar(resultado, zona.getId(), Estado.EXTRAVIADO, zona.getPerdidas(), tipoReporte, minimo);
            agregar(resultado, zona.getId(), Estado.ENCONTRADO, zona.getEncontradas(), tipoReporte, minimo);
        }
        return resultado;
    }

    private void agregar(List<ZonaCalienteResponseDTO> resultado, String geohash, Estado tipo, Long conteo,
            Estado filtro, long minimo) {
        if ((filtro == null || filtro == tipo) && conteo != null && conteo >= minimo) {
            resultado.add(ZonaCalienteResponseDTO.builder().geohash(geohash).tipoReporte(tipo).conteo(conteo).build());
        }
    }
}
