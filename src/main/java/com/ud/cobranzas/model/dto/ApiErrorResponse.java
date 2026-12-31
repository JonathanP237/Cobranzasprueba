package com.ud.cobranzas.model.dto;

import java.time.OffsetDateTime;

/**
 * Cuerpo uniforme de error para toda la API (contrato para Flutter).
 * Formato: { "error": { "code", "message", "status", "timestamp", "path" } }
 */
public record ApiErrorResponse(ErrorBody error) {

    public record ErrorBody(
            String code,
            String message,
            int status,
            String timestamp,
            String path) {
    }

    public static ApiErrorResponse of(String code, String message, int status, String path) {
        return new ApiErrorResponse(new ErrorBody(
                code, message, status, OffsetDateTime.now().toString(), path));
    }

    /**
     * Serializa a JSON sin dependencia externa, para usarse en los handlers de
     * Spring Security (que escriben directamente en la respuesta).
     */
    public String toJson() {
        ErrorBody e = this.error;
        return "{\"error\":{"
                + "\"code\":" + quote(e.code()) + ","
                + "\"message\":" + quote(e.message()) + ","
                + "\"status\":" + e.status() + ","
                + "\"timestamp\":" + quote(e.timestamp()) + ","
                + "\"path\":" + quote(e.path())
                + "}}";
    }

    private static String quote(String s) {
        if (s == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
