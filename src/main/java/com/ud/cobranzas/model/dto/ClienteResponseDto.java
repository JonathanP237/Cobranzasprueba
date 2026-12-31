package com.ud.cobranzas.model.dto;

public record ClienteResponseDto(
        Integer id,
        Integer carteraId,
        String nombreCliente,
        String telefonoCliente,
        String direccion) {
}
