package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** Alta de cartera (ADMIN): nombre, cobrador propietario y capital de apertura. */
public record CarteraRequestDto(
        @NotBlank @Size(max = 150) String nombre,
        @NotNull Integer cobradorId,
        @NotNull @PositiveOrZero @Digits(integer = 14, fraction = 0) BigDecimal capitalInicial) {
}
