package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Movimiento del libro de caja de una cartera. */
public record MovimientoResponseDto(
        Integer id,
        Integer carteraId,
        String tipo,
        String direccion,
        BigDecimal monto,
        Integer creditoId,
        Integer operacionPagoId,
        String descripcion,
        LocalDateTime fecha) {
}
