package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;

/** Resumen financiero de una cartera. */
public record CarteraResponseDto(
        Integer id,
        String nombre,
        Integer cobradorId,
        String nombreCobrador,
        BigDecimal capitalInicial,
        BigDecimal saldoDisponible,
        BigDecimal capitalColocado,
        BigDecimal dineroRecuperado) {
}
