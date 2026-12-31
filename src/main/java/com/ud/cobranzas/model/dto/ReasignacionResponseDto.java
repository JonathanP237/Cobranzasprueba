package com.ud.cobranzas.model.dto;

import java.time.LocalDateTime;

/** Entrada del historial de reasignaciones de una cartera. */
public record ReasignacionResponseDto(
        Integer id,
        Integer carteraId,
        Integer cobradorAnteriorId,
        Integer cobradorNuevoId,
        Integer adminId,
        LocalDateTime fechaReasignacion) {
}
