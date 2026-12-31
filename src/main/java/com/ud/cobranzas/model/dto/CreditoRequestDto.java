package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/** Alta de crédito. El interés (20%) y las cuotas los calcula el servicio. */
public record CreditoRequestDto(
        @NotNull Integer clienteId,
        @NotNull @Positive @Digits(integer = 14, fraction = 0) BigDecimal capital,
        @NotNull @Pattern(regexp = "DIARIA|SEMANAL|QUINCENAL|MENSUAL") String frecuenciaPago,
        @NotNull LocalDate fechaInicio) {
}
