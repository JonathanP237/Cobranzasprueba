package com.ud.cobranzas.model.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Anulación de una operación de pago (ADMIN): motivo obligatorio. */
public record AnulacionRequestDto(
        @NotBlank @Size(max = 255) String motivo) {
}
