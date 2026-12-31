package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Vista de un crédito con sus saldos (ordinario y mora) y cuotas. */
public record CreditoResponseDto(
        Integer id,
        Integer clienteId,
        Integer carteraId,
        BigDecimal capital,
        BigDecimal tasaInteres,
        BigDecimal totalOrdinario,
        String frecuenciaPago,
        LocalDate fechaInicio,
        LocalDate fechaFin,
        String estado,
        BigDecimal saldoOrdinarioPendiente,
        BigDecimal moraPendiente,
        BigDecimal obligacionTotal,
        List<CuotaResponseDto> cuotas) {
}
