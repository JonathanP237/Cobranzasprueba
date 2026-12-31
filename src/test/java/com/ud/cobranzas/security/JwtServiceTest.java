package com.ud.cobranzas.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class JwtServiceTest {

    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService();
        // Clave HMAC >= 32 bytes para HS256; valor de prueba, no secreto real.
        ReflectionTestUtils.setField(jwtService, "secretKey",
                "clave-de-prueba-para-tests-cobranzas-0123456789");
        ReflectionTestUtils.setField(jwtService, "jwtExpiration", 3600000L);
    }

    @Test
    void generaYExtraeClaimsIncluidoRol() {
        String token = jwtService.generateToken(7, "admin", "Administrador", "ADMIN");

        assertEquals("admin", jwtService.extractUsername(token));
        assertEquals(7, jwtService.extractCobradorId(token));
        assertEquals("ADMIN", jwtService.extractRol(token));
        assertTrue(jwtService.isTokenValid(token));
    }

    @Test
    void tokenConRolCobrador() {
        String token = jwtService.generateToken(3, "cobrador1", "Cobrador Uno", "COBRADOR");
        assertEquals("COBRADOR", jwtService.extractRol(token));
    }

    @Test
    void tokenManipuladoNoEsValido() {
        String token = jwtService.generateToken(1, "x", "X", "ADMIN");
        String manipulado = token.substring(0, token.length() - 2) + "xy";
        assertEquals(false, jwtService.isTokenValid(manipulado));
    }
}
