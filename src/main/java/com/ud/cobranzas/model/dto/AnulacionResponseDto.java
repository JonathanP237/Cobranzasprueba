package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;

public record AnulacionResponseDto(
        Integer operacionPagoId,
        Integer creditoId,
        String estadoCredito,
        BigDecimal saldoOrdinarioPendiente,
        BigDecimal moraPendiente,
        BigDecimal devolucionRevertida,
        BigDecimal saldoDisponibleCartera) {
}
