package com.ud.cobranzas.integration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.MovimientoRequestDto;
import com.ud.cobranzas.model.dto.PagoRequestDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.ClienteEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.service.CarteraService;
import com.ud.cobranzas.service.PagoService;

/**
 * Caso A: concurrencia y bloqueo pesimista (orden cartera -> credito -> cuotas).
 * Requiere commits reales, por eso cada hilo invoca un servicio @Transactional directamente.
 */
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class ConcurrenciaIntegracionTest extends IntegracionBase {

    @Autowired CarteraService carteraService;
    @Autowired PagoService pagoService;

    /** Lanza dos tareas simultáneas y devuelve sus resultados (éxito o excepción). */
    private <T> List<ResultTarea> correrEnParalelo(Callable<T> a, Callable<T> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch arranque = new CountDownLatch(1);
        Callable<ResultTarea> wrapA = () -> { arranque.await(); return ejecutar(a); };
        Callable<ResultTarea> wrapB = () -> { arranque.await(); return ejecutar(b); };
        Future<ResultTarea> fa = ex.submit(wrapA);
        Future<ResultTarea> fb = ex.submit(wrapB);
        arranque.countDown();               // ambos hilos arrancan a la vez
        ResultTarea ra = fa.get(30, TimeUnit.SECONDS);
        ResultTarea rb = fb.get(30, TimeUnit.SECONDS);
        ex.shutdownNow();
        return List.of(ra, rb);
    }

    private <T> ResultTarea ejecutar(Callable<T> c) {
        try {
            c.call();
            return new ResultTarea(true, null);
        } catch (ApiException e) {
            return new ResultTarea(false, e.getCode());
        } catch (Exception e) {
            return new ResultTarea(false, e.getClass().getSimpleName());
        }
    }

    private record ResultTarea(boolean ok, String codigoError) {}

    @Test
    void dosRetirosConcurrentesSoloUnoTieneExito() throws Exception {
        CobradorEntity admin = crearCobrador("ADMIN", "admin123");
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 1_000_000);

        // Dos retiros de 700.000: juntos (1.400.000) superan el saldo (1.000.000).
        MovimientoRequestDto req = new MovimientoRequestDto(COP(700_000), "retiro concurrente");
        List<ResultTarea> res = correrEnParalelo(
                () -> carteraService.registrarRetiro(cartera.getId(), req, admin),
                () -> carteraService.registrarRetiro(cartera.getId(), req, admin));

        long ok = res.stream().filter(ResultTarea::ok).count();
        long conflicto = res.stream().filter(r -> "INSUFFICIENT_BALANCE".equals(r.codigoError())).count();
        assertEquals(1L, ok, "exactamente un retiro debe tener éxito");
        assertEquals(1L, conflicto, "el otro debe fallar con INSUFFICIENT_BALANCE");

        // Saldo final = 1.000.000 - 700.000 = 300.000, nunca negativo.
        BigDecimal saldo = saldoCartera(cartera.getId());
        assertEquals(0, new BigDecimal("300000").compareTo(saldo));
        assertTrue(saldo.signum() >= 0);
    }

    @Test
    void dosPagosConcurrentesElSegundoExcedeObligacion() throws Exception {
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 5_000_000);
        ClienteEntity cli = crearCliente(cartera);
        // Obligación total 1.200.000 (sin mora, vence en el futuro).
        CreditoEntity cr = crearCredito(cartera, cli, 1_000_000, "QUINCENAL", LocalDate.now().plusDays(1));

        // Dos pagos de 700.000 con claves distintas: juntos (1.400.000) exceden 1.200.000.
        PagoRequestDto req = new PagoRequestDto(cr.getId(), COP(700_000));
        List<ResultTarea> res = correrEnParalelo(
                () -> pagoService.registrarPago(UUID.randomUUID(), req, cob),
                () -> pagoService.registrarPago(UUID.randomUUID(), req, cob));

        long ok = res.stream().filter(ResultTarea::ok).count();
        long exceso = res.stream().filter(r -> "AMOUNT_EXCEEDS_OBLIGATION".equals(r.codigoError())).count();
        assertEquals(1L, ok, "solo un pago debe entrar");
        assertEquals(1L, exceso, "el segundo debe fallar con AMOUNT_EXCEEDS_OBLIGATION");

        // Un único pago aplicado: saldo recuperado = 5.000.000 - 1.000.000 + 700.000 = 4.700.000.
        assertEquals(0, new BigDecimal("4700000").compareTo(saldoCartera(cartera.getId())));
        assertEquals(1L, contarMovimientos(cartera.getId(), "PAGO"));
    }

    @Test
    void mismaIdempotencyKeyConcurrenteNoDuplica() throws Exception {
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 5_000_000);
        ClienteEntity cli = crearCliente(cartera);
        CreditoEntity cr = crearCredito(cartera, cli, 1_000_000, "QUINCENAL", LocalDate.now().plusDays(1));

        UUID key = UUID.randomUUID();
        PagoRequestDto req = new PagoRequestDto(cr.getId(), COP(600_000));
        List<ResultTarea> res = correrEnParalelo(
                () -> pagoService.registrarPago(key, req, cob),
                () -> pagoService.registrarPago(key, req, cob));

        // Al menos uno tiene éxito; si hay carrera en el UNIQUE, el otro puede fallar, pero
        // nunca debe duplicarse el pago ni el movimiento.
        long ok = res.stream().filter(ResultTarea::ok).count();
        assertTrue(ok >= 1, "al menos un registro debe completarse");

        long operaciones = jdbc.queryForObject(
                "SELECT count(*) FROM operaciones_pago WHERE idempotency_key = ?", Long.class, key);
        assertEquals(1L, operaciones, "la UNIQUE sobre idempotency_key impide duplicar la operación");
        long movimientos = contarMovimientos(cartera.getId(), "PAGO");
        assertEquals(1L, movimientos, "no debe duplicarse el movimiento PAGO");
        // Saldo: un solo pago aplicado.
        assertEquals(0, new BigDecimal("4600000").compareTo(saldoCartera(cartera.getId())));
    }
}
