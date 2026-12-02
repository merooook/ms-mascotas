package com.duoc.ms_mascotas.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.duoc.ms_mascotas.DTO.ZonaCalienteResponseDTO;
import com.duoc.ms_mascotas.model.Estado;
import com.duoc.ms_mascotas.model.ZonaCaliente;
import com.duoc.ms_mascotas.repository.ZonaCalienteRepository;

@ExtendWith(MockitoExtension.class)
class ZonaCalienteServiceTest {

    @Mock
    private ZonaCalienteRepository repository;

    @InjectMocks
    private ZonaCalienteService service;

    private ZonaCaliente celda(String id, Long perdidas, Long encontradas) {
        return ZonaCaliente.builder().id(id).perdidas(perdidas).encontradas(encontradas).build();
    }

    @Test
    void sinFiltrosDevuelveUnaFilaPorTipoConUmbralPorDefecto() {
        when(repository.findConAlMenos(1L)).thenReturn(List.of(celda("c23nb1", 5L, 3L)));

        List<ZonaCalienteResponseDTO> resultado = service.obtenerZonasCalientes(null, null);

        assertThat(resultado).extracting(ZonaCalienteResponseDTO::getGeohash).containsOnly("c23nb1");
        assertThat(resultado).extracting(ZonaCalienteResponseDTO::getTipoReporte)
                .containsExactly(Estado.EXTRAVIADO, Estado.ENCONTRADO);
        assertThat(resultado).extracting(ZonaCalienteResponseDTO::getConteo).containsExactly(5L, 3L);
        verify(repository).findConAlMenos(1L);
    }

    @Test
    void conTipoSoloDevuelveEseContador() {
        when(repository.findConAlMenos(1L)).thenReturn(List.of(celda("c23nb1", 5L, 3L)));

        List<ZonaCalienteResponseDTO> resultado = service.obtenerZonasCalientes(Estado.ENCONTRADO, null);

        assertThat(resultado).hasSize(1);
        assertThat(resultado.get(0).getTipoReporte()).isEqualTo(Estado.ENCONTRADO);
        assertThat(resultado.get(0).getConteo()).isEqualTo(3L);
    }

    @Test
    void elUmbralDescartaElContadorQueNoLoAlcanzaAunqueLaCeldaSiVenga() {
        when(repository.findConAlMenos(4L)).thenReturn(List.of(celda("c23nb1", 5L, 3L)));

        List<ZonaCalienteResponseDTO> resultado = service.obtenerZonasCalientes(null, 4L);

        assertThat(resultado).hasSize(1);
        assertThat(resultado.get(0).getTipoReporte()).isEqualTo(Estado.EXTRAVIADO);
        verify(repository).findConAlMenos(4L);
    }

    @Test
    void unUmbralNegativoOCeroUsaElPorDefecto() {
        when(repository.findConAlMenos(1L)).thenReturn(List.of());

        service.obtenerZonasCalientes(null, -5L);
        service.obtenerZonasCalientes(null, 0L);

        verify(repository, org.mockito.Mockito.times(2)).findConAlMenos(1L);
    }

    @Test
    void loscontadoresEnCeroONuloNoSeListan() {
        when(repository.findConAlMenos(1L)).thenReturn(List.of(celda("c23nb1", 0L, 2L), celda("c23nb2", null, 1L)));

        List<ZonaCalienteResponseDTO> resultado = service.obtenerZonasCalientes(null, null);

        assertThat(resultado).extracting(ZonaCalienteResponseDTO::getTipoReporte).containsOnly(Estado.ENCONTRADO);
        assertThat(resultado).extracting(ZonaCalienteResponseDTO::getGeohash).containsExactly("c23nb1", "c23nb2");
    }

    @Test
    void sinZonasDevuelveVacio() {
        when(repository.findConAlMenos(10L)).thenReturn(List.of());

        assertThat(service.obtenerZonasCalientes(null, 10L)).isEmpty();
    }
}
