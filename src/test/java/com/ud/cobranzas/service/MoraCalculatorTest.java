package com.ud.cobranzas.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

class MoraCalculatorTest {

    private final MoraCalculator calc = new MoraCalculator();

    private void pct(long dias, String esperado) {
        assertEquals(0, new BigDecimal(esperado).compareTo(calc.porcentaje(dias)),
                "dias=" + dias + " esperado=" + esperado + " obtenido=" + calc.porcentaje(dias));
    }

    @Test
    void tramosDePorcentaje() {
        pct(0, "0");
        pct(4, "0");
        pct(5, "5");
        pct(11, "5");
        pct(12, "10");
        pct(18, "10");
        pct(19, "15");
        pct(25, "15");
        pct(26, "20");
        pct(32, "20");
        pct(33, "25");   // +7 días -> siguiente tramo
        pct(40, "30");   // sin tope
        pct(47, "35");
    }

    @Test
    void montoMoraSobreCapital() {
        // 5% de 1.000.000 = 50.000
        assertEquals(0, new BigDecimal("50000.00")
                .compareTo(calc.montoMora(new BigDecimal("1000000"), new BigDecimal("5.00"))));
        // 20% de 1.000.000 = 200.000
        assertEquals(0, new BigDecimal("200000.00")
                .compareTo(calc.montoMora(new BigDecimal("1000000"), new BigDecimal("20.00"))));
    }

    @Test
    void porcentajeAntesDeFechaFinEsCero() {
        LocalDate fin = LocalDate.of(2026, 2, 1);
        assertEquals(0, BigDecimal.ZERO.compareTo(calc.porcentajeA(fin, LocalDate.of(2026, 1, 20))));
        assertEquals(0, BigDecimal.ZERO.compareTo(calc.porcentajeA(fin, fin)));           // dia 0
        assertEquals(0, BigDecimal.ZERO.compareTo(calc.porcentajeA(fin, fin.plusDays(4)))); // dia 4
    }

    @Test
    void porcentajeAUnaSemanaDespues() {
        LocalDate fin = LocalDate.of(2026, 2, 1);
        // 7 días después del vencimiento cae en el tramo 5-11 -> 5%
        assertEquals(0, new BigDecimal("5.00").compareTo(calc.porcentajeA(fin, fin.plusDays(7))));
        assertEquals(0, new BigDecimal("200000.00")
                .compareTo(calc.montoMoraA(new BigDecimal("1000000"), fin, fin.plusDays(26))));
    }
}
