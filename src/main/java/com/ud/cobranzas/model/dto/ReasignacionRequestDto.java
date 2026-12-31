package com.ud.cobranzas.model.dto;

import jakarta.validation.constraints.NotNull;

/** Reasignación de cartera a otro cobrador (ADMIN). */
public record ReasignacionRequestDto(
        @NotNull Integer nuevoCobradorId) {
}
