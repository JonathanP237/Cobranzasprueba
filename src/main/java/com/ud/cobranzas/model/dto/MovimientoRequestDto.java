package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Aporte o retiro administrativo sobre una cartera (ADMIN). */
public record MovimientoRequestDto(
        @NotNull @Positive @Digits(integer = 14, fraction = 0) BigDecimal monto,
        @Size(max = 255) String descripcion) {
}
