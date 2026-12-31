package com.ud.cobranzas.integration;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Caso E: contrato de errores HTTP y seguridad end-to-end contra la aplicación real
 * levantada en un puerto aleatorio. Usa el cliente HTTP del JDK (sin dependencias extra).
 *
 * Usa los usuarios del seed base (admin / cobrador1). Solo provoca errores (400/401/403/404)
 * y lee; no inserta datos persistentes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class ContratoHttpIntegracionTest {

    @LocalServerPort int port;
    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper om = new ObjectMapper();

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

    private HttpResponse<String> post(String path, String json, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url(path)))
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString(json));
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        return http.send(b.build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url(path))).GET();
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        return http.send(b.build(), BodyHandlers.ofString());
    }

    private String login(String user, String pass) throws Exception {
        HttpResponse<String> r = post("/api/auth/login",
                "{\"username\":\"" + user + "\",\"password\":\"" + pass + "\"}", null);
        assertEquals(200, r.statusCode(), "login " + user + " debe ser 200");
        return om.readTree(r.body()).get("token").asText();
    }

    private void verificarCuerpoError(String body, String codeEsperado, int statusEsperado, String pathEsperado)
            throws Exception {
        JsonNode err = om.readTree(body).get("error");
        assertNotNull(err, "debe existir el objeto 'error'");
        assertEquals(codeEsperado, err.get("code").asText());
        assertEquals(statusEsperado, err.get("status").asInt());
        assertTrue(err.get("message").asText().length() > 0, "message no vacío");
        assertTrue(err.get("timestamp").asText().length() > 0, "timestamp no vacío");
        assertEquals(pathEsperado, err.get("path").asText());
    }

    @Test
    void sinTokenEn_me_devuelve401ConCuerpoUniforme() throws Exception {
        HttpResponse<String> r = get("/api/auth/me", null);
        assertEquals(401, r.statusCode());
        verificarCuerpoError(r.body(), "UNAUTHORIZED", 401, "/api/auth/me");
    }

    @Test
    void loginInvalidoUnificado_usuarioInexistente_claveMala_mismoCodigo() throws Exception {
        HttpResponse<String> r1 = post("/api/auth/login",
                "{\"username\":\"no_existe_xyz\",\"password\":\"x\"}", null);
        assertEquals(401, r1.statusCode());
        verificarCuerpoError(r1.body(), "INVALID_CREDENTIALS", 401, "/api/auth/login");

        HttpResponse<String> r2 = post("/api/auth/login",
                "{\"username\":\"admin\",\"password\":\"clave_incorrecta\"}", null);
        assertEquals(401, r2.statusCode());
        verificarCuerpoError(r2.body(), "INVALID_CREDENTIALS", 401, "/api/auth/login");
    }

    @Test
    void loginSinCamposRequeridos_devuelve400() throws Exception {
        HttpResponse<String> r = post("/api/auth/login", "{}", null);
        assertEquals(400, r.statusCode());
        verificarCuerpoError(r.body(), "VALIDATION_ERROR", 400, "/api/auth/login");
    }

    @Test
    void pagoSinIdempotencyKey_devuelve400() throws Exception {
        String tok = login("cobrador1", "cobrador123");
        HttpResponse<String> r = post("/api/pagos", "{\"creditoId\":1,\"monto\":1000}", tok);
        assertEquals(400, r.statusCode());
        verificarCuerpoError(r.body(), "VALIDATION_ERROR", 400, "/api/pagos");
    }

    @Test
    void cobradorIntentaAnular_devuelve403ConCuerpoUniforme() throws Exception {
        String tok = login("cobrador1", "cobrador123");
        HttpResponse<String> r = post("/api/pagos/1/anular", "{\"motivo\":\"x\"}", tok);
        assertEquals(403, r.statusCode());
        verificarCuerpoError(r.body(), "FORBIDDEN", 403, "/api/pagos/1/anular");
    }

    @Test
    void creditoInexistente_devuelve404() throws Exception {
        String tok = login("cobrador1", "cobrador123");
        HttpResponse<String> r = get("/api/creditos/99999999", tok);
        assertEquals(404, r.statusCode());
        JsonNode err = om.readTree(r.body()).get("error");
        assertEquals("CREDITO_NOT_FOUND", err.get("code").asText());
        assertEquals(404, err.get("status").asInt());
        assertEquals("/api/creditos/99999999", err.get("path").asText());
    }
}
