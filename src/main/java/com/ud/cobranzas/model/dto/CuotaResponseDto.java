package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CuotaResponseDto(
        Integer id,
        Integer numeroCuota,
        BigDecimal montoCuota,
        BigDecimal montoPagado,
        BigDecimal saldoCuota,
        LocalDate fechaVencimiento,
        String estado) {
}
