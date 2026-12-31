package com.ud.cobranzas.integration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;

import com.ud.cobranzas.model.dto.CreditoResponseDto;
import com.ud.cobranzas.model.dto.PagoRequestDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.ClienteEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.service.PagoService;
import com.ud.cobranzas.service.RefinanciacionService;

/** Caso D: congelación de mora y refinanciación contra la BD real. */
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class MoraRefinanciacionIntegracionTest extends IntegracionBase {

    @Autowired PagoService pagoService;
    @Autowired RefinanciacionService refinanciacionService;

    @Test
    void saldarOrdinarioCongelaLaMoraYLuegoPagarLaMoraCierraElCredito() {
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 5_000_000);
        ClienteEntity cli = crearCliente(cartera);
        // Mensual, vencido hace 7 días (tramo 5–11 => 5% del capital = 50.000).
        CreditoEntity cr = crearCredito(cartera, cli, 1_000_000, "MENSUAL",
                LocalDate.now().minusDays(37)); // fin = inicio + 1 mes ~ hoy-7

        // Ajustar fecha_fin exacta a hoy-7 para el tramo determinista.
        jdbc.update("UPDATE creditos SET fecha_fin = ? WHERE id = ?",
                java.sql.Date.valueOf(LocalDate.now().minusDays(7)), cr.getId());

        // Pagar solo el ordinario (1.200.000): congela mora 50.000, crédito sigue ABIERTO.
        pagoService.registrarPago(UUID.randomUUID(), new PagoRequestDto(cr.getId(), COP(1_200_000)), cob);

        CreditoEntity tras = creditoRepository.findById(cr.getId()).orElseThrow();
        assertEquals("ABIERTO", tras.getEstado());
        assertNotNull(tras.getFechaCongelacionMora());
        assertEquals(0, new BigDecimal("5.00").compareTo(tras.getPorcentajeMoraCongelado()));
        assertEquals(0, new BigDecimal("50000").compareTo(tras.getMontoMoraCongelado()));

        // Pagar la mora (50.000) -> crédito PAGADO.
        pagoService.registrarPago(UUID.randomUUID(), new PagoRequestDto(cr.getId(), COP(50_000)), cob);
        CreditoEntity cerrado = creditoRepository.findById(cr.getId()).orElseThrow();
        assertEquals("PAGADO", cerrado.getEstado());
    }

    @Test
    void refinanciarCondonaMoraYNoMueveSaldoDisponible() {
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 5_000_000);
        ClienteEntity cli = crearCliente(cartera);
        CreditoEntity cr = crearCredito(cartera, cli, 1_000_000, "QUINCENAL", LocalDate.now().minusDays(20));
        // Forzar vencimiento en el pasado (fecha_fin = hoy-5) y saldo ordinario pendiente (nada pagado).
        jdbc.update("UPDATE creditos SET fecha_fin = ? WHERE id = ?",
                java.sql.Date.valueOf(LocalDate.now().minusDays(5)), cr.getId());

        BigDecimal saldoAntes = saldoCartera(cartera.getId());

        CreditoResponseDto nuevo = refinanciacionService.refinanciar(cr.getId(), "QUINCENAL", cob);

        // Original queda REFINANCIADO.
        CreditoEntity orig = creditoRepository.findById(cr.getId()).orElseThrow();
        assertEquals("REFINANCIADO", orig.getEstado());
        // Nuevo: capital = saldo ordinario (1.200.000), total = capital x 1.20 = 1.440.000.
        assertEquals(0, new BigDecimal("1200000").compareTo(nuevo.capital()));
        assertEquals(0, new BigDecimal("1440000").compareTo(nuevo.totalOrdinario()));
        // fecha_inicio del nuevo = fecha_fin del original.
        assertEquals(orig.getFechaFin(), nuevo.fechaInicio());
        // Mora condonada.
        assertEquals(0, BigDecimal.ZERO.compareTo(nuevo.moraPendiente()));
        // El nuevo conserva la cartera de origen y credito_origen_id.
        CreditoEntity suc = creditoRepository.findById(nuevo.id()).orElseThrow();
        assertEquals(cr.getId(), suc.getCreditoOrigenId());
        // Refinanciar NO desembolsa: el saldo disponible no cambia.
        assertEquals(0, saldoAntes.compareTo(saldoCartera(cartera.getId())));
        // No se creó movimiento DESEMBOLSO por la refinanciación (sigue en 1, el del crédito original).
        assertEquals(1L, contarMovimientos(cartera.getId(), "DESEMBOLSO"));
    }

    @Test
    void creditoNoCongelaMoraMientrasHaySaldoOrdinario() {
        CobradorEntity cob = crearCobrador("COBRADOR", "clave123");
        CarteraEntity cartera = crearCartera(cob, 5_000_000);
        ClienteEntity cli = crearCliente(cartera);
        CreditoEntity cr = crearCredito(cartera, cli, 1_000_000, "QUINCENAL", LocalDate.now().minusDays(20));
        jdbc.update("UPDATE creditos SET fecha_fin = ? WHERE id = ?",
                java.sql.Date.valueOf(LocalDate.now().minusDays(7)), cr.getId());

        // Abono parcial: no salda el ordinario -> no congela mora.
        pagoService.registrarPago(UUID.randomUUID(), new PagoRequestDto(cr.getId(), COP(300_000)), cob);
        CreditoEntity tras = creditoRepository.findById(cr.getId()).orElseThrow();
        assertEquals("ABIERTO", tras.getEstado());
        assertNull(tras.getMontoMoraCongelado());
    }
}
