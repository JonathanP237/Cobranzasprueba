package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;

/** Resultado del registro de una operación de pago. */
public record PagoResponseDto(
        Integer operacionPagoId,
        Integer creditoId,
        BigDecimal montoRecibido,
        BigDecimal aplicadoOrdinario,
        BigDecimal aplicadoMora,
        BigDecimal saldoOrdinarioPendiente,
        BigDecimal moraPendiente,
        String estadoCredito) {
}
