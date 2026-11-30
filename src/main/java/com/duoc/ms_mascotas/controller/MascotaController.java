package com.duoc.ms_mascotas.controller;

import com.duoc.ms_mascotas.service.LimitadorUso;
import com.duoc.ms_mascotas.config.TokenInterno;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.beans.factory.annotation.Qualifier;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.duoc.ms_mascotas.DTO.ActualizarMascotaDTO;
import com.duoc.ms_mascotas.DTO.CambiarEstadoDTO;
import com.duoc.ms_mascotas.DTO.ConfirmarReunificacionDTO;
import com.duoc.ms_mascotas.DTO.CrearMascotaDTO;
import com.duoc.ms_mascotas.DTO.MascotaResponseDTO;
import com.duoc.ms_mascotas.DTO.ZonaCalienteResponseDTO;
import com.duoc.ms_mascotas.model.Estado;
import com.duoc.ms_mascotas.service.MascotaService;
import com.duoc.ms_mascotas.service.MascotaService.ResultadoConfirmacion;
import com.duoc.ms_mascotas.service.S3Service;
import com.duoc.ms_mascotas.service.ZonaCalienteService;

import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;

/*
 * La identidad de quien llama (el "sub") sale SIEMPRE del JWT validado, nunca de un header. Antes se leía
 * X-User-Id: con cualquier access token válido que llamara directo a este servicio (sin pasar por el BFF),
 * mandar X-User-Id con el sub de otra persona permitía editar, borrar o reunificar sus reportes. Ahora el
 * servicio es seguro aunque alguien lo alcance sin pasar por el BFF.
 */
@RestController
@RequestMapping("/mascotas")
@RequiredArgsConstructor
public class MascotaController {

    private final MascotaService mascotaService;
    private final S3Service s3Service;
    private final TokenInterno tokenInterno;
    private final ZonaCalienteService zonaCalienteService;
    @Qualifier("limiteReportes")
    private final LimitadorUso limiteReportes;
    @Qualifier("limiteSubidas")
    private final LimitadorUso limiteSubidas;

    /* null para invitados (rutas públicas): en una petición anónima el principal no es un Jwt */
    private static String sub(Jwt jwt) {
        return jwt != null ? jwt.getSubject() : null;
    }

    // exige sesión por SecurityConfig (regla antes del permitAll de /mascotas/{id})
    @GetMapping("/presigned-url")
    public ResponseEntity<Map<String, String>> generarUrlFirmada(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam String fileName,
            @RequestParam String contentType,
            @RequestParam long fileSize) {
        limiteSubidas.registrar(jwt.getSubject());
        return ResponseEntity.ok(s3Service.generarUrlFirmada(jwt.getSubject(), fileName, contentType, fileSize));
    }

    @PostMapping
    public ResponseEntity<MascotaResponseDTO> crearMascota(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "X-User-Email", required = false) String email,
            @RequestHeader(value = TokenInterno.HEADER, required = false) String token,
            @Valid @RequestBody CrearMascotaDTO dto) {
        limiteReportes.registrar(jwt.getSubject());
        /* el correo sale del id_token que valida el BFF, que lo manda junto con el secreto de servicio; el que venga
         * en el body se ignora y, sin ese secreto, un X-User-Email también (cualquiera podría escribir el de otro) */
        String correoVerificado = tokenInterno.valido(token) ? email : null;
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mascotaService.crearMascota(dto, sub(jwt), correoVerificado));
    }

    @GetMapping
    public Page<MascotaResponseDTO> listarMascotas(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Estado estado,
            @RequestParam(required = false) String tipoMascota,
            @RequestParam(required = false) String comuna,
            Pageable pageable) {
        return mascotaService.listarConFiltros(sub(jwt), estado, tipoMascota, comuna, pageable);
    }

    // Sin sesión también funciona: el detalle es de acceso libre para invitados (misma decisión de UX que
    // el listado), pero si hay sesión y es el dueño del reporte, el servicio también le deja ver su propia
    // publicación aunque todavía esté pendiente o la hayan rechazado.
    @GetMapping("/{id}")
    public ResponseEntity<MascotaResponseDTO> obtenerMascota(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String id) {
        return mascotaService.obtenerPorId(id, sub(jwt))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/mis-mascotas")
    public Page<MascotaResponseDTO> listarMisMascotas(
            @AuthenticationPrincipal Jwt jwt,
            Pageable pageable) {
        return mascotaService.misMascotas(sub(jwt), pageable);
    }

    @PatchMapping("/{id}")
    public MascotaResponseDTO actualizarMascota(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String id,
            @Valid @RequestBody ActualizarMascotaDTO dto) {
        return mascotaService.actualizarMascota(id, dto, sub(jwt));
    }

    @PatchMapping("/{id}/estado")
    public MascotaResponseDTO cambiarEstado(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String id,
            @Valid @RequestBody CambiarEstadoDTO dto) {
        return mascotaService.cambiarEstado(id, dto.getEstado(), sub(jwt));
    }

    // Público, sin JWT: lo abre quien hizo clic en el link del correo de
    // contacto. El token hace de autorización en vez de la sesión del dueño
    // (ver MascotaService.confirmarReunificacion). POST a propósito, no GET
    // — un cliente de correo o un escaner antispam que "abre" el link solo
    // para revisarlo no debería disparar el cambio de estado por sí solo.
    @PostMapping("/{id}/confirmar-reunificacion")
    public ResponseEntity<Map<String, String>> confirmarReunificacion(
            @PathVariable String id,
            @Valid @RequestBody ConfirmarReunificacionDTO dto) {
        ResultadoConfirmacion resultado = mascotaService.confirmarReunificacion(id, dto.getToken());
        return switch (resultado) {
            case CONFIRMADA -> ResponseEntity.ok(Map.of("resultado", "CONFIRMADA"));
            case YA_REUNIFICADA -> ResponseEntity.ok(Map.of("resultado", "YA_REUNIFICADA"));
            case TOKEN_EXPIRADO -> ResponseEntity.status(HttpStatus.GONE).body(Map.of("resultado", "TOKEN_EXPIRADO"));
            case TOKEN_INVALIDO -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("resultado", "TOKEN_INVALIDO"));
        };
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> eliminarMascota(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String id) {
        mascotaService.eliminarMascota(id, sub(jwt));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/zonas-calientes")
    public ResponseEntity<List<ZonaCalienteResponseDTO>> obtenerZonasCalientes(
            @RequestParam(required = false) Estado tipoReporte,
            @RequestParam(required = false) Long umbral) {
        return ResponseEntity.ok(zonaCalienteService.obtenerZonasCalientes(tipoReporte, umbral));
    }
}
