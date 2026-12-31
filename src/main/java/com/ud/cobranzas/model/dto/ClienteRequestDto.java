package com.ud.cobranzas.model.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Alta de cliente dentro de una cartera. Nombre, teléfono y dirección obligatorios. */
public record ClienteRequestDto(
        @NotNull Integer carteraId,
        @NotBlank @Size(max = 150) String nombreCliente,
        @NotBlank @Size(max = 30) String telefonoCliente,
        @NotBlank @Size(max = 255) String direccion) {
}
