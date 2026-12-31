package com.ud.cobranzas;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Prueba de arranque del contexto completo (integración). Requiere PostgreSQL y
 * las variables DB_URL, DB_USERNAME, DB_PASSWORD y JWT_SECRET.
 *
 * Reproducibilidad: SOLO se ejecuta cuando la variable de entorno dedicada
 * RUN_INTEGRATION_TESTS vale "true". En un shell limpio (sin esa variable) JUnit
 * la OMITE, de modo que `.\mvnw.cmd test` pasa sin depender de secretos ni de la BD.
 *
 * Para ejecutarla en local con la BD disponible:
 *   $env:RUN_INTEGRATION_TESTS = "true"   # + DB_URL/DB_USERNAME/DB_PASSWORD/JWT_SECRET cargadas
 *   .\mvnw.cmd test
 * (iniciar.ps1 carga esas variables desde .env; exporta además RUN_INTEGRATION_TESTS.)
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class CobranzasApplicationTests {

    @Test
    void contextLoads() {
    }
}
