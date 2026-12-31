package com.ud.cobranzas.model.dto;

import java.math.BigDecimal;

public record ClienteMorosoDto(
        Integer clienteId,
        String nombreCliente,
        String telefonoCliente,
        String direccion,
        Integer carteraId,
        Integer creditoId,
        BigDecimal moraPendiente) {
}
