package com.ud.cobranzas.integration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.AnulacionResponseDto;
import com.ud.cobranzas.model.dto.DevolucionResponseDto;
import com.ud.cobranzas.model.dto.PagoRequestDto;
import com.ud.cobranzas.model.dto.PagoResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.ClienteEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;
import com.ud.cobranzas.service.AnulacionService;
import com.ud.cobranzas.service.PagoService;
import com.ud.cobranzas.service.ProntoPagoService;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Caso C: ciclo pronto pago (COBRADOR) + anulación en cascada (ADMIN) contra BD real. */
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class ProntoPagoAnulacionIntegracionTest extends IntegracionBase {

    @Autowired PagoService pagoService;
    @Autowired ProntoPagoService prontoPagoService;
    @Autowired AnulacionService anulacionService;

    @Test
    void prontoPagoYLuegoAnulacionEnCascadaDejanTodoConsistente() {
        CobradorEntity admin = crearCobrador("ADMIN", "admin123");
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 5_000_000);
        ClienteEntity cli = crearCliente(cartera);
        // Crédito iniciado hoy: pagar hoy => día 0 <= 7 => devolución 15% del capital = 150.000.
        CreditoEntity cr = crearCredito(cartera, cli, 1_000_000, "QUINCENAL", LocalDate.now());

        // 1) Saldar el ordinario completo (1.200.000). Crédito -> PAGADO.
        PagoResponseDto pago = pagoService.registrarPago(
                UUID.randomUUID(), new PagoRequestDto(cr.getId(), COP(1_200_000)), cob);
        assertEquals("PAGADO", pago.estadoCredito());
        BigDecimal saldoTrasPago = saldoCartera(cartera.getId()); // = 5.000.000 - 1.000.000 (desembolso) + 1.200.000

        // 2) Pronto pago (COBRADOR): devolución 15% = 150.000, movimiento DEVOLUCION.
        DevolucionResponseDto dev = prontoPagoService.aplicar(cr.getId(), cob);
        assertEquals(0, new BigDecimal("150000").compareTo(dev.montoDevuelto()));
        assertEquals(0, new BigDecimal("15.00").compareTo(dev.porcentaje()));
        assertEquals(1L, contarMovimientos(cartera.getId(), "DEVOLUCION"));
        assertEquals(0, saldoTrasPago.subtract(new BigDecimal("150000")).compareTo(saldoCartera(cartera.getId())));

        // 3) Anular como ADMIN el pago que cerró el ordinario.
        AnulacionResponseDto an = anulacionService.anular(pago.operacionPagoId(), "Reverso IT", admin);
        assertEquals("ABIERTO", an.estadoCredito());
        assertEquals(0, new BigDecimal("150000").compareTo(an.devolucionRevertida()));

        // --- Verificaciones en BD real ---
        // devolución anulada.
        Boolean devAnulada = jdbc.queryForObject(
                "SELECT anulada FROM devoluciones_pronto_pago WHERE id = ?", Boolean.class, dev.id());
        assertTrue(devAnulada);
        // 2 movimientos ANULACION (ENTRADA reversión devolución + SALIDA reverso pago), ambos con revertido.
        assertEquals(2L, contarMovimientos(cartera.getId(), "ANULACION"));
        assertEquals(2L, contarMovimientosAnulacionConRevertido(cartera.getId()));
        long entrada = jdbc.queryForObject(
                "SELECT count(*) FROM movimientos_cartera WHERE cartera_id = ? AND tipo='ANULACION' AND direccion='ENTRADA'",
                Long.class, cartera.getId());
        long salida = jdbc.queryForObject(
                "SELECT count(*) FROM movimientos_cartera WHERE cartera_id = ? AND tipo='ANULACION' AND direccion='SALIDA'",
                Long.class, cartera.getId());
        assertEquals(1L, entrada);
        assertEquals(1L, salida);
        // Crédito reabierto, cuotas de vuelta a PENDIENTE.
        CreditoEntity reabierto = creditoRepository.findById(cr.getId()).orElseThrow();
        assertEquals("ABIERTO", reabierto.getEstado());
        for (CuotaEntity c : cuotaRepository.findByCredito_IdOrderByNumeroCuotaAsc(cr.getId())) {
            assertEquals("PENDIENTE", c.getEstado());
        }
        // Saldo exacto: saldoTrasPago - 150.000 (devolución) + 150.000 (reingreso) - 1.200.000 (reverso pago).
        BigDecimal esperado = saldoTrasPago.subtract(new BigDecimal("1200000"));
        assertEquals(0, esperado.compareTo(an.saldoDisponibleCartera()));
        assertEquals(0, esperado.compareTo(saldoCartera(cartera.getId())));
    }

    @Test
    void noSePuedeAnularUnCreditoRefinanciado() {
        CobradorEntity admin = crearCobrador("ADMIN", "admin123");
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 5_000_000);
        ClienteEntity cli = crearCliente(cartera);
        CreditoEntity cr = crearCredito(cartera, cli, 1_000_000, "QUINCENAL", LocalDate.now());

        // Abono parcial (crea una operación anulable).
        PagoResponseDto pago = pagoService.registrarPago(
                UUID.randomUUID(), new PagoRequestDto(cr.getId(), COP(300_000)), cob);
        // Marcar el crédito como REFINANCIADO directamente para el escenario.
        jdbc.update("UPDATE creditos SET estado = 'REFINANCIADO' WHERE id = ?", cr.getId());

        ApiException ex = assertThrows(ApiException.class,
                () -> anulacionService.anular(pago.operacionPagoId(), "intento", admin));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("INVALID_STATE", ex.getCode());

        // Dejar el crédito en un estado limpiable por @AfterEach.
        jdbc.update("UPDATE creditos SET estado = 'ABIERTO' WHERE id = ?", cr.getId());
    }

    @Test
    void anularAbonoParcialNoRevierteDevolucionVigente() {
        // Escenario: un crédito con devolución vigente (saldo ordinario ya en 0) y además un
        // abono parcial ANTERIOR sobre otra parte. Anular ese abono no debe revertir la devolución,
        // porque ese pago no fue el que cerró el ordinario.
        CobradorEntity admin = crearCobrador("ADMIN", "admin123");
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 5_000_000);
        ClienteEntity cli = crearCliente(cartera);
        CreditoEntity cr = crearCredito(cartera, cli, 1_000_000, "QUINCENAL", LocalDate.now());

        // Abono parcial primero (no cierra el ordinario).
        PagoResponseDto abono = pagoService.registrarPago(
                UUID.randomUUID(), new PagoRequestDto(cr.getId(), COP(600_000)), cob);
        // Segundo pago cierra el ordinario (600.000 restantes) -> PAGADO.
        pagoService.registrarPago(UUID.randomUUID(), new PagoRequestDto(cr.getId(), COP(600_000)), cob);
        // Pronto pago genera la devolución vigente.
        DevolucionResponseDto dev = prontoPagoService.aplicar(cr.getId(), cob);

        // Anular el ABONO parcial (no el que cerró el ordinario).
        AnulacionResponseDto an = anulacionService.anular(abono.operacionPagoId(), "anula abono", admin);

        // La devolución sigue vigente (no revertida).
        assertEquals(0, BigDecimal.ZERO.compareTo(an.devolucionRevertida()));
        Boolean devAnulada = jdbc.queryForObject(
                "SELECT anulada FROM devoluciones_pronto_pago WHERE id = ?", Boolean.class, dev.id());
        assertFalse(devAnulada);
    }
}
