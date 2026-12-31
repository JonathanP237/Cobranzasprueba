package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Component;

/**
 * Cálculo puro de la mora (functional-requirements.md §7).
 *
 * - Base: el CAPITAL inicial del crédito.
 * - Comienza a los 5 días CALENDARIO (incluyendo domingos/festivos) desde fecha_fin.
 * - Tramos: 0–4 días → 0%; 5–11 → 5%; 12–18 → 10%; 19–25 → 15%; 26–32 → 20%;
 *   +5% por cada 7 días adicionales, sin tope.
 * - Fórmula del porcentaje para días >= 5: 5% * (floor((dias - 5) / 7) + 1).
 *
 * Sin estado ni dependencias: fácilmente testeable.
 */
@Component
public class MoraCalculator {

    /** Porcentaje de mora (p. ej. 5.00) según los días transcurridos desde fecha_fin. */
    public BigDecimal porcentaje(long diasDesdeFechaFin) {
        if (diasDesdeFechaFin < 5) {
            return BigDecimal.ZERO;
        }
        long tramos = ((diasDesdeFechaFin - 5) / 7) + 1;
        return BigDecimal.valueOf(5L * tramos).setScale(2);
    }

    /** Porcentaje de mora vigente a una fecha dada frente a la fecha de fin del crédito. */
    public BigDecimal porcentajeA(LocalDate fechaFin, LocalDate fecha) {
        long dias = ChronoUnit.DAYS.between(fechaFin, fecha);
        if (dias < 0) {
            return BigDecimal.ZERO;
        }
        return porcentaje(dias);
    }

    /** Monto de mora = capital * porcentaje / 100 (pesos enteros COP). */
    public BigDecimal montoMora(BigDecimal capital, BigDecimal porcentaje) {
        return capital.multiply(porcentaje)
                .divide(BigDecimal.valueOf(100))
                .setScale(0, java.math.RoundingMode.DOWN)
                .setScale(2);
    }

    /** Monto de mora vigente a una fecha, calculado desde el capital y fecha_fin. */
    public BigDecimal montoMoraA(BigDecimal capital, LocalDate fechaFin, LocalDate fecha) {
        return montoMora(capital, porcentajeA(fechaFin, fecha));
    }
}
