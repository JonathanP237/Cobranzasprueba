package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Cuota que vence hoy y está pendiente (reporte de cobros del día). */
public record PagoDiaDto(
        Integer cuotaId,
        Integer creditoId,
        Integer carteraId,
        String nombreCliente,
        String telefonoCliente,
        String direccion,
        Integer numeroCuota,
        BigDecimal saldoCuota,
        LocalDate fechaVencimiento) {
}
