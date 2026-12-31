package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.CreditoRequestDto;
import com.ud.cobranzas.model.dto.CreditoResponseDto;
import com.ud.cobranzas.model.dto.CuotaResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.ClienteEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.ClienteRepository;
import com.ud.cobranzas.repository.CreditoRepository;
import com.ud.cobranzas.repository.CuotaRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CreditoService {

    private static final BigDecimal FACTOR_TOTAL = new BigDecimal("1.20"); // 20% interés ordinario

    private final CreditoRepository creditoRepository;
    private final ClienteRepository clienteRepository;
    private final CarteraRepository carteraRepository;
    private final CuotaRepository cuotaRepository;
    private final CronogramaCuotas cronograma;
    private final SaldoCredito saldoCredito;
    private final CarteraService carteraService;
    private final AutorizacionCartera autorizacion;

    @Transactional
    public CreditoResponseDto crear(CreditoRequestDto req, CobradorEntity usuario) {
        ClienteEntity cliente = clienteRepository.findById(req.clienteId())
                .orElseThrow(() -> ApiException.notFound("CLIENTE_NOT_FOUND", "Cliente no encontrado."));

        // Bloqueo de la cartera (orden: cartera -> credito -> cuotas).
        CarteraEntity cartera = carteraRepository.findByIdForUpdate(cliente.getCartera().getId())
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));

        // COBRADOR solo en sus carteras; ADMIN en todas.
        autorizacion.exigirAccesoCartera(usuario, cartera);

        BigDecimal capital = req.capital();
        // El capital debe ser un entero positivo en pesos COP.
        if (!esEnteroPositivo(capital)) {
            throw new IllegalArgumentException("El capital debe ser un valor entero positivo en pesos.");
        }

        // total_ordinario = capital * 1.20; debe ser entero exacto.
        BigDecimal totalOrdinario = capital.multiply(FACTOR_TOTAL);
        if (totalOrdinario.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException(
                    "El total a pagar (capital × 1.20 = " + totalOrdinario.toPlainString()
                            + ") no es un valor entero en pesos.");
        }
        totalOrdinario = totalOrdinario.setScale(2);

        // Saldo disponible suficiente para el CAPITAL.
        if (cartera.getSaldoDisponible().compareTo(capital) < 0) {
            throw ApiException.conflict("INSUFFICIENT_BALANCE",
                    "El saldo disponible de la cartera es insuficiente para desembolsar el crédito.");
        }

        int n = cronograma.numeroCuotas(req.frecuenciaPago());
        BigDecimal[] divmod = totalOrdinario.divideAndRemainder(BigDecimal.valueOf(n));
        if (divmod[1].signum() != 0) {
            throw new IllegalArgumentException(
                    "El total a pagar (" + totalOrdinario + ") no es divisible exactamente entre " + n + " cuotas.");
        }
        BigDecimal montoCuota = divmod[0].setScale(2);

        List<LocalDate> fechas = cronograma.fechasVencimiento(req.fechaInicio(), req.frecuenciaPago());
        LocalDate fechaFin = fechas.get(fechas.size() - 1);

        // Descontar SOLO el capital del saldo disponible + movimiento DESEMBOLSO.
        cartera.setSaldoDisponible(cartera.getSaldoDisponible().subtract(capital));
        carteraRepository.save(cartera);

        CreditoEntity credito = creditoRepository.save(CreditoEntity.builder()
                .cliente(cliente)
                .cartera(cartera)
                .capital(capital)
                .tasaInteres(new BigDecimal("20.00"))
                .totalOrdinario(totalOrdinario)
                .frecuenciaPago(req.frecuenciaPago())
                .fechaInicio(req.fechaInicio())
                .fechaFin(fechaFin)
                .estado("ABIERTO")
                .moraPagada(BigDecimal.ZERO)
                .build());

        List<CuotaEntity> cuotas = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            cuotas.add(CuotaEntity.builder()
                    .credito(credito)
                    .numeroCuota(i + 1)
                    .montoCuota(montoCuota)
                    .montoPagado(BigDecimal.ZERO)
                    .fechaVencimiento(fechas.get(i))
                    .estado("PENDIENTE")
                    .build());
        }
        cuotaRepository.saveAll(cuotas);

        carteraService.registrarMovimiento(cartera, "DESEMBOLSO", "SALIDA", capital,
                credito, null, usuario, "Desembolso de crédito #" + credito.getId());

        return toDto(credito, cuotas, LocalDate.now());
    }

    @Transactional(readOnly = true)
    public CreditoResponseDto obtener(Integer creditoId, CobradorEntity usuario) {
        CreditoEntity credito = creditoRepository.findById(creditoId)
                .orElseThrow(() -> ApiException.notFound("CREDITO_NOT_FOUND", "Crédito no encontrado."));
        autorizacion.exigirAccesoCartera(usuario, credito.getCartera());
        List<CuotaEntity> cuotas = cuotaRepository.findByCredito_IdOrderByNumeroCuotaAsc(creditoId);
        return toDto(credito, cuotas, LocalDate.now());
    }

    @Transactional(readOnly = true)
    public List<CreditoResponseDto> listarPorCartera(Integer carteraId, CobradorEntity usuario) {
        CarteraEntity cartera = carteraRepository.findById(carteraId)
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));
        autorizacion.exigirAccesoCartera(usuario, cartera);
        LocalDate hoy = LocalDate.now();
        return creditoRepository.findByCartera_IdOrderByIdAsc(carteraId).stream()
                .map(c -> toDto(c, cuotaRepository.findByCredito_IdOrderByNumeroCuotaAsc(c.getId()), hoy))
                .toList();
    }

    private boolean esEnteroPositivo(BigDecimal v) {
        return v != null && v.signum() > 0 && v.stripTrailingZeros().scale() <= 0;
    }

    private CreditoResponseDto toDto(CreditoEntity credito, List<CuotaEntity> cuotas, LocalDate fecha) {
        BigDecimal saldoOrd = saldoCredito.saldoOrdinario(credito, cuotas);
        BigDecimal mora = saldoCredito.moraPendiente(credito, fecha);
        List<CuotaResponseDto> cuotasDto = cuotas.stream()
                .map(cu -> new CuotaResponseDto(
                        cu.getId(), cu.getNumeroCuota(), cu.getMontoCuota(), cu.getMontoPagado(),
                        cu.getMontoCuota().subtract(cu.getMontoPagado()).max(BigDecimal.ZERO),
                        cu.getFechaVencimiento(), cu.getEstado()))
                .toList();
        return new CreditoResponseDto(
                credito.getId(), credito.getCliente().getId(), credito.getCartera().getId(),
                credito.getCapital(), credito.getTasaInteres(), credito.getTotalOrdinario(),
                credito.getFrecuenciaPago(), credito.getFechaInicio(), credito.getFechaFin(),
                credito.getEstado(), saldoOrd, mora, saldoOrd.add(mora), cuotasDto);
    }
}
