package com.ud.cobranzas.model.dto;

/** Identidad del usuario autenticado (endpoint /api/auth/me). */
public record UsuarioActualDto(Integer id, String username, String nombre, String rol) {
}
