package com.duoc.ms_mascotas.DTO;

import java.io.Serializable;

import com.duoc.ms_mascotas.model.Estado;
import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Evento que viaja por el stream de Kinesis hacia la Lambda que cuenta los reportes activos por zona (y hacia S3,
 * por Firehose). Usa los mismos tipos de evento y nombres de campo que los eventos de SNS.
 *
 * - "mascota.reportada" (al aprobar el reporte) lleva tipoReporte, comuna y coordenadas: la Lambda cuenta la mascota
 *   en su celda de ~1 km.
 * - "mascota.reunificada", "mascota.eliminada" y "mascota.retirada" solo llevan mascotaId: la Lambda recuerda en qué
 *   celda contó a esa mascota y la descuenta de ahí.
 *
 * Todos llevan fecha, porque Firehose arma las carpetas de S3 (año y mes) con ese campo. Nunca lleva datos de
 * contacto (correo, teléfono, nombre): el stream y su copia en S3 son solo para análisis de zonas.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ZonaEvento implements Serializable {

    private String eventoId;
    private String tipoEvento;
    private String mascotaId;
    private Estado tipoReporte;
    private String fecha;
    private String comuna;
    private Double latitud;
    private Double longitud;
}
