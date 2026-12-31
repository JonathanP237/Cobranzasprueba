package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Component;

import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;

import lombok.RequiredArgsConstructor;

/** Cálculos de saldo ordinario y mora de un crédito. Sin efectos secundarios. */
@Component
@RequiredArgsConstructor
public class SaldoCredito {

    private final MoraCalculator moraCalculator;

    /** Saldo ordinario pendiente = total_ordinario - suma de monto_pagado de las cuotas. */
    public BigDecimal saldoOrdinario(CreditoEntity credito, List<CuotaEntity> cuotas) {
        BigDecimal pagado = cuotas.stream()
                .map(CuotaEntity::getMontoPagado)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return credito.getTotalOrdinario().subtract(pagado).max(BigDecimal.ZERO);
    }

    /**
     * Mora pendiente a una fecha:
     * - Si está congelada: monto_mora_congelado - mora_pagada.
     * - Si no, y el saldo ordinario > 0: mora calculada por fecha (capital, fecha_fin).
     *   (Mientras haya saldo ordinario la mora aún no se "cobra"; se expone como calculada.)
     * - Si no está congelada pero el saldo ordinario ya es 0 sin congelar todavía: 0
     *   (la congelación ocurre en el mismo pago que salda el ordinario).
     */
    public BigDecimal moraPendiente(CreditoEntity credito, LocalDate fecha) {
        if (credito.getMontoMoraCongelado() != null) {
            return credito.getMontoMoraCongelado().subtract(credito.getMoraPagada()).max(BigDecimal.ZERO);
        }
        return moraCalculator.montoMoraA(credito.getCapital(), credito.getFechaFin(), fecha);
    }
}
