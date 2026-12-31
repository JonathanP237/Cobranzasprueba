package com.ud.cobranzas.model.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Refinanciación de un crédito vencido: frecuencia del nuevo cronograma. */
public record RefinanciacionRequestDto(
        @NotNull @Pattern(regexp = "DIARIA|SEMANAL|QUINCENAL|MENSUAL") String frecuenciaPago) {
}
