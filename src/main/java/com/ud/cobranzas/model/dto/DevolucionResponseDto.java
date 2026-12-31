package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record DevolucionResponseDto(
        Integer id,
        Integer creditoId,
        Integer carteraId,
        BigDecimal montoDevuelto,
        BigDecimal porcentaje,
        LocalDateTime fecha) {
}
