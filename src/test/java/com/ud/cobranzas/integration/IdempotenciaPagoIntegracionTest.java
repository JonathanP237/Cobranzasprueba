package com.ud.cobranzas.integration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.PagoRequestDto;
import com.ud.cobranzas.model.dto.PagoResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.ClienteEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.service.PagoService;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Caso B: idempotencia y CHECKs de PostgreSQL contra la BD real. */
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class IdempotenciaPagoIntegracionTest extends IntegracionBase {

    @Autowired PagoService pagoService;

    @Test
    void pagoMultiCuotaCreaNFilasPagoYUnMovimiento() {
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 5_000_000);
        ClienteEntity cli = crearCliente(cartera);
        // Quincenal: 2 cuotas de 600.000; total 1.200.000. Pago de 1.200.000 cubre ambas.
        CreditoEntity cr = crearCredito(cartera, cli, 1_000_000, "QUINCENAL", LocalDate.now().plusDays(1));

        UUID key = UUID.randomUUID();
        PagoResponseDto r = pagoService.registrarPago(key, new PagoRequestDto(cr.getId(), COP(1_200_000)), cob);

        assertEquals("PAGADO", r.estadoCredito());
        // 1 operación -> 2 filas de pago ORDINARIO (una por cuota) -> 1 movimiento PAGO.
        long filasPago = jdbc.queryForObject(
                "SELECT count(*) FROM pagos WHERE operacion_pago_id = ?", Long.class, r.operacionPagoId());
        assertEquals(2L, filasPago);
        assertEquals(1L, contarMovimientos(cartera.getId(), "PAGO"));
    }

    @Test
    void reintentoMismaClaveYMontoDevuelveMismaOperacion() {
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 5_000_000);
        ClienteEntity cli = crearCliente(cartera);
        CreditoEntity cr = crearCredito(cartera, cli, 1_000_000, "QUINCENAL", LocalDate.now().plusDays(1));

        UUID key = UUID.randomUUID();
        PagoResponseDto r1 = pagoService.registrarPago(key, new PagoRequestDto(cr.getId(), new BigDecimal("600000")), cob);
        // Reintento: misma clave, monto equivalente pero con escala distinta (600000.00).
        PagoResponseDto r2 = pagoService.registrarPago(key, new PagoRequestDto(cr.getId(), new BigDecimal("600000.00")), cob);

        assertEquals(r1.operacionPagoId(), r2.operacionPagoId());
        // Valores reales reconstruidos del replay.
        assertEquals(0, new BigDecimal("600000").compareTo(r2.aplicadoOrdinario()));
        assertEquals(0, BigDecimal.ZERO.compareTo(r2.aplicadoMora()));
        // No se duplicó: 1 operación, 1 fila de pago, 1 movimiento PAGO.
        long ops = jdbc.queryForObject(
                "SELECT count(*) FROM operaciones_pago WHERE credito_id = ?", Long.class, cr.getId());
        assertEquals(1L, ops);
        assertEquals(1L, contarMovimientos(cartera.getId(), "PAGO"));
    }

    @Test
    void mismaClaveMontoDistintoLanza409() {
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 5_000_000);
        ClienteEntity cli = crearCliente(cartera);
        CreditoEntity cr = crearCredito(cartera, cli, 1_000_000, "QUINCENAL", LocalDate.now().plusDays(1));

        UUID key = UUID.randomUUID();
        pagoService.registrarPago(key, new PagoRequestDto(cr.getId(), COP(600_000)), cob);
        ApiException ex = assertThrows(ApiException.class,
                () -> pagoService.registrarPago(key, new PagoRequestDto(cr.getId(), COP(300_000)), cob));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("IDEMPOTENCY_CONFLICT", ex.getCode());
    }
}
