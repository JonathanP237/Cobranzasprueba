package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Registro de un pago sobre un crédito. El reparto (cuotas/mora) lo decide el servicio. */
public record PagoRequestDto(
        @NotNull Integer creditoId,
        @NotNull @Positive @Digits(integer = 14, fraction = 0) BigDecimal monto) {
}
