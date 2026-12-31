package com.ud.cobranzas.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.server.ResponseStatusException;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.ApiErrorResponse;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void apiExceptionConserva404YCodigo() {
        ResponseEntity<ApiErrorResponse> r = handler.handleApi(
                ApiException.notFound("CUOTA_NOT_FOUND", "Cuota no encontrada."));

        assertEquals(HttpStatus.NOT_FOUND, r.getStatusCode());
        assertEquals("CUOTA_NOT_FOUND", r.getBody().error().code());
        assertEquals(404, r.getBody().error().status());
        assertEquals("Cuota no encontrada.", r.getBody().error().message());
        assertNotNull(r.getBody().error().timestamp());
    }

    @Test
    void conflictoDevuelve409() {
        ResponseEntity<ApiErrorResponse> r = handler.handleApi(
                ApiException.conflict("INVALID_STATE", "Estado no válido."));
        assertEquals(HttpStatus.CONFLICT, r.getStatusCode());
        assertEquals("INVALID_STATE", r.getBody().error().code());
    }

    @Test
    void illegalArgumentDevuelve400() {
        ResponseEntity<ApiErrorResponse> r = handler.handleIllegalArgument(
                new IllegalArgumentException("dato inválido"));
        assertEquals(HttpStatus.BAD_REQUEST, r.getStatusCode());
        assertEquals("INVALID_ARGUMENT", r.getBody().error().code());
    }

    @Test
    void illegalStateDevuelve409() {
        ResponseEntity<ApiErrorResponse> r = handler.handleIllegalState(
                new IllegalStateException("conflicto"));
        assertEquals(HttpStatus.CONFLICT, r.getStatusCode());
        assertEquals("INVALID_STATE", r.getBody().error().code());
    }

    @Test
    void responseStatusConservaSuStatus() {
        ResponseEntity<ApiErrorResponse> r = handler.handleResponseStatus(
                new ResponseStatusException(HttpStatus.NOT_FOUND, "no está"));
        assertEquals(HttpStatus.NOT_FOUND, r.getStatusCode());
        assertEquals(404, r.getBody().error().status());
        assertEquals("no está", r.getBody().error().message());
    }

    @Test
    void fallbackDevuelve500SinExponerDetalle() {
        ResponseEntity<ApiErrorResponse> r = handler.handleUnexpected(
                new RuntimeException("stacktrace interno que no debe salir"));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, r.getStatusCode());
        assertEquals("INTERNAL_ERROR", r.getBody().error().code());
        // El mensaje al cliente es genérico, no el de la excepción.
        assertEquals("Ocurrió un error interno. Intente nuevamente más tarde.",
                r.getBody().error().message());
    }

    @Test
    void accessDeniedDevuelve403() {
        ResponseEntity<ApiErrorResponse> r = handler.handleAccessDenied(
                new AccessDeniedException("denegado"));
        assertEquals(HttpStatus.FORBIDDEN, r.getStatusCode());
        assertEquals("FORBIDDEN", r.getBody().error().code());
    }

    @Test
    void securityExceptionDevuelve403() {
        ResponseEntity<ApiErrorResponse> r = handler.handleAccessDenied(
                new SecurityException("acceso ajeno"));
        assertEquals(HttpStatus.FORBIDDEN, r.getStatusCode());
        assertEquals("FORBIDDEN", r.getBody().error().code());
    }

    @Test
    void jsonMalFormadoDevuelve400() {
        org.springframework.http.HttpInputMessage msg = new org.springframework.http.HttpInputMessage() {
            public java.io.InputStream getBody() { return new java.io.ByteArrayInputStream(new byte[0]); }
            public org.springframework.http.HttpHeaders getHeaders() { return new org.springframework.http.HttpHeaders(); }
        };
        ResponseEntity<ApiErrorResponse> r = handler.handleBadRequest(
                new HttpMessageNotReadableException("json roto", msg));
        assertEquals(HttpStatus.BAD_REQUEST, r.getStatusCode());
        assertEquals("VALIDATION_ERROR", r.getBody().error().code());
    }

    @Test
    void cabeceraFaltanteDevuelve400ConNombre() throws Exception {
        var param = new org.springframework.core.MethodParameter(
                ApiExceptionHandlerTest.class.getDeclaredMethod("dummyHeader", String.class), 0);
        ResponseEntity<ApiErrorResponse> r = handler.handleBadRequest(
                new MissingRequestHeaderException("Idempotency-Key", param));
        assertEquals(HttpStatus.BAD_REQUEST, r.getStatusCode());
        assertEquals("VALIDATION_ERROR", r.getBody().error().code());
        org.junit.jupiter.api.Assertions.assertTrue(r.getBody().error().message().contains("Idempotency-Key"));
    }

    // Método auxiliar solo para construir un MethodParameter en la prueba anterior.
    @SuppressWarnings("unused")
    private void dummyHeader(String idempotencyKey) {
    }

    @Test
    void cuerpoSerializaAJsonUniforme() {
        ApiErrorResponse body = ApiErrorResponse.of("X_CODE", "mensaje \"con\" comillas", 409, "/api/x");
        String json = body.toJson();
        org.junit.jupiter.api.Assertions.assertTrue(json.startsWith("{\"error\":{"));
        org.junit.jupiter.api.Assertions.assertTrue(json.contains("\"code\":\"X_CODE\""));
        org.junit.jupiter.api.Assertions.assertTrue(json.contains("\"status\":409"));
        // Comillas internas escapadas.
        org.junit.jupiter.api.Assertions.assertTrue(json.contains("\\\"con\\\""));
    }
}
