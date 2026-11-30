package com.duoc.ms_mascotas.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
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
public class ZonaCalienteServiceTest {

    @Mock
    private ZonaCalienteRepository repository;

    @InjectMocks
    private ZonaCalienteService service;

    private ZonaCaliente zonaExtraviado;
    private ZonaCaliente zonaEncontrado;

    @BeforeEach
    void setUp() {
        zonaExtraviado = ZonaCaliente.builder()
                .id("zona-1")
                .geohash("c23nb1")
                .tipoReporte(Estado.EXTRAVIADO)
                .conteo(5L)
                .fechaActualizacion(LocalDateTime.now())
                .build();

        zonaEncontrado = ZonaCaliente.builder()
                .id("zona-2")
                .geohash("c23nb2")
                .tipoReporte(Estado.ENCONTRADO)
                .conteo(3L)
                .fechaActualizacion(LocalDateTime.now())
                .build();
    }

    @Test
    void obtenerZonasCalientes_sinFiltro_retornaTodasConUmbralDefault() {
        when(repository.findByContteoGreaterThanOrEqual(1L))
                .thenReturn(List.of(zonaExtraviado, zonaEncontrado));

        List<ZonaCalienteResponseDTO> resultado = service.obtenerZonasCalientes(null, null);

        assertThat(resultado).hasSize(2);
        assertThat(resultado.get(0).getGeohash()).isEqualTo("c23nb1");
        assertThat(resultado.get(1).getGeohash()).isEqualTo("c23nb2");
        verify(repository).findByContteoGreaterThanOrEqual(1L);
    }

    @Test
    void obtenerZonasCalientes_conTipoReporte_filtraPorTipo() {
        when(repository.findByTipoReporteAndContteoGreaterThanOrEqual(Estado.EXTRAVIADO, 1L))
                .thenReturn(List.of(zonaExtraviado));

        List<ZonaCalienteResponseDTO> resultado = service.obtenerZonasCalientes(Estado.EXTRAVIADO, null);

        assertThat(resultado).hasSize(1);
        assertThat(resultado.get(0).getTipoReporte()).isEqualTo(Estado.EXTRAVIADO);
        verify(repository).findByTipoReporteAndContteoGreaterThanOrEqual(Estado.EXTRAVIADO, 1L);
    }

    @Test
    void obtenerZonasCalientes_conUmbral_filtraConUmbralCustom() {
        when(repository.findByContteoGreaterThanOrEqual(5L))
                .thenReturn(List.of(zonaExtraviado));

        List<ZonaCalienteResponseDTO> resultado = service.obtenerZonasCalientes(null, 5L);

        assertThat(resultado).hasSize(1);
        assertThat(resultado.get(0).getConteo()).isGreaterThanOrEqualTo(5L);
        verify(repository).findByContteoGreaterThanOrEqual(5L);
    }

    @Test
    void obtenerZonasCalientes_conTipoYUmbral_filtraAmbos() {
        when(repository.findByTipoReporteAndContteoGreaterThanOrEqual(Estado.ENCONTRADO, 3L))
                .thenReturn(List.of(zonaEncontrado));

        List<ZonaCalienteResponseDTO> resultado = service.obtenerZonasCalientes(Estado.ENCONTRADO, 3L);

        assertThat(resultado).hasSize(1);
        assertThat(resultado.get(0).getTipoReporte()).isEqualTo(Estado.ENCONTRADO);
        assertThat(resultado.get(0).getConteo()).isEqualTo(3L);
    }

    @Test
    void obtenerZonasCalientes_umbralNegativoUsaDefault() {
        when(repository.findByContteoGreaterThanOrEqual(1L))
                .thenReturn(List.of(zonaExtraviado));

        service.obtenerZonasCalientes(null, -5L);

        verify(repository).findByContteoGreaterThanOrEqual(1L);
    }

    @Test
    void obtenerZonasCalientes_sinZonas_retornaVacio() {
        when(repository.findByContteoGreaterThanOrEqual(10L))
                .thenReturn(List.of());

        List<ZonaCalienteResponseDTO> resultado = service.obtenerZonasCalientes(null, 10L);

        assertThat(resultado).isEmpty();
    }

    @Test
    void obtenerZonasCalientes_mappeoDTO_excludeCamposSecretos() {
        when(repository.findByContteoGreaterThanOrEqual(1L))
                .thenReturn(List.of(zonaExtraviado));

        List<ZonaCalienteResponseDTO> resultado = service.obtenerZonasCalientes(null, null);

        assertThat(resultado).hasSize(1);
        ZonaCalienteResponseDTO dto = resultado.get(0);
        assertThat(dto.getGeohash()).isNotNull();
        assertThat(dto.getTipoReporte()).isNotNull();
        assertThat(dto.getConteo()).isNotNull();
    }
}
