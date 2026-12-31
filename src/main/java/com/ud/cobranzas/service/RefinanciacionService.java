package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.CreditoResponseDto;
import com.ud.cobranzas.model.dto.CuotaResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.CreditoRepository;
import com.ud.cobranzas.repository.CuotaRepository;

import lombok.RequiredArgsConstructor;

/**
 * Refinanciación (functional-requirements.md §8).
 * El crédito debe estar ABIERTO, vencido (hoy >= fecha_fin) y con saldo ordinario > 0.
 * La mora acumulada se CONDONA; el nuevo crédito = saldo_ordinario × 1.20, con
 * fecha_inicio = fecha_fin del original. No desembolsa efectivo de la cartera.
 */
@Service
@RequiredArgsConstructor
public class RefinanciacionService {

    private static final BigDecimal FACTOR_TOTAL = new BigDecimal("1.20");

    private final CreditoRepository creditoRepository;
    private final CarteraRepository carteraRepository;
    private final CuotaRepository cuotaRepository;
    private final CronogramaCuotas cronograma;
    private final SaldoCredito saldoCredito;
    private final AutorizacionCartera autorizacion;

    @Transactional
    public CreditoResponseDto refinanciar(Integer creditoId, String frecuencia, CobradorEntity usuario) {
        CreditoEntity origenRef = creditoRepository.findById(creditoId)
                .orElseThrow(() -> ApiException.notFound("CREDITO_NOT_FOUND", "Crédito no encontrado."));

        // Orden de bloqueo: cartera -> credito -> cuotas.
        CarteraEntity cartera = carteraRepository.findByIdForUpdate(origenRef.getCartera().getId())
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));
        autorizacion.exigirAccesoCartera(usuario, cartera);

        CreditoEntity origen = creditoRepository.findByIdForUpdate(creditoId)
                .orElseThrow(() -> ApiException.notFound("CREDITO_NOT_FOUND", "Crédito no encontrado."));
        List<CuotaEntity> cuotas = cuotaRepository.findByCreditoIdForUpdate(creditoId);

        if (!"ABIERTO".equals(origen.getEstado())) {
            throw ApiException.conflict("INVALID_STATE", "Solo se puede refinanciar un crédito abierto.");
        }
        if (LocalDate.now().isBefore(origen.getFechaFin())) {
            throw ApiException.conflict("INVALID_STATE",
                    "El crédito aún no ha llegado a su fecha de finalización.");
        }
        BigDecimal saldoOrdinario = saldoCredito.saldoOrdinario(origen, cuotas);
        if (saldoOrdinario.signum() <= 0) {
            throw ApiException.conflict("INVALID_STATE",
                    "El crédito no tiene saldo ordinario pendiente para refinanciar.");
        }

        // Nuevo crédito sobre el saldo ordinario; mora anterior condonada (no se traslada).
        BigDecimal capitalNuevo = saldoOrdinario.setScale(2);
        if (capitalNuevo.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("El saldo ordinario a refinanciar no es un entero en pesos.");
        }
        BigDecimal totalNuevo = capitalNuevo.multiply(FACTOR_TOTAL);
        if (totalNuevo.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("El total del crédito refinanciado no es un entero en pesos.");
        }
        totalNuevo = totalNuevo.setScale(2);

        int n = cronograma.numeroCuotas(frecuencia);
        BigDecimal[] divmod = totalNuevo.divideAndRemainder(BigDecimal.valueOf(n));
        if (divmod[1].signum() != 0) {
            throw new IllegalArgumentException(
                    "El total refinanciado (" + totalNuevo + ") no es divisible exactamente entre " + n + " cuotas.");
        }
        BigDecimal montoCuota = divmod[0].setScale(2);

        LocalDate fechaInicioNuevo = origen.getFechaFin();   // independiente del día de solicitud
        List<LocalDate> fechas = cronograma.fechasVencimiento(fechaInicioNuevo, frecuencia);
        LocalDate fechaFinNuevo = fechas.get(fechas.size() - 1);

        // Marcar el origen como REFINANCIADO (mora condonada implícitamente al no trasladarse).
        origen.setEstado("REFINANCIADO");
        creditoRepository.save(origen);

        CreditoEntity nuevo = creditoRepository.save(CreditoEntity.builder()
                .creditoOrigenId(origen.getId())
                .cliente(origen.getCliente())
                .cartera(cartera)
                .capital(capitalNuevo)
                .tasaInteres(new BigDecimal("20.00"))
                .totalOrdinario(totalNuevo)
                .frecuenciaPago(frecuencia)
                .fechaInicio(fechaInicioNuevo)
                .fechaFin(fechaFinNuevo)
                .estado("ABIERTO")
                .moraPagada(BigDecimal.ZERO)
                .build());

        List<CuotaEntity> nuevasCuotas = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            nuevasCuotas.add(CuotaEntity.builder()
                    .credito(nuevo).numeroCuota(i + 1).montoCuota(montoCuota)
                    .montoPagado(BigDecimal.ZERO).fechaVencimiento(fechas.get(i)).estado("PENDIENTE").build());
        }
        cuotaRepository.saveAll(nuevasCuotas);

        // No se registra DESEMBOLSO ni se descuenta saldo_disponible: no sale dinero nuevo.

        return toDto(nuevo, nuevasCuotas);
    }

    private CreditoResponseDto toDto(CreditoEntity c, List<CuotaEntity> cuotas) {
        BigDecimal saldoOrd = c.getTotalOrdinario();
        List<CuotaResponseDto> cuotasDto = cuotas.stream()
                .map(cu -> new CuotaResponseDto(cu.getId(), cu.getNumeroCuota(), cu.getMontoCuota(),
                        cu.getMontoPagado(), cu.getMontoCuota().subtract(cu.getMontoPagado()),
                        cu.getFechaVencimiento(), cu.getEstado()))
                .toList();
        return new CreditoResponseDto(c.getId(), c.getCliente().getId(), c.getCartera().getId(),
                c.getCapital(), c.getTasaInteres(), c.getTotalOrdinario(), c.getFrecuenciaPago(),
                c.getFechaInicio(), c.getFechaFin(), c.getEstado(), saldoOrd, BigDecimal.ZERO, saldoOrd, cuotasDto);
    }
}
