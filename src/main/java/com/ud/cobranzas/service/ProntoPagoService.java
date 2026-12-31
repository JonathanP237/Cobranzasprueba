package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.DevolucionResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;
import com.ud.cobranzas.model.entity.DevolucionProntoPagoEntity;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.CreditoRepository;
import com.ud.cobranzas.repository.CuotaRepository;
import com.ud.cobranzas.repository.DevolucionProntoPagoRepository;
import com.ud.cobranzas.repository.PagoRepository;

import lombok.RequiredArgsConstructor;

/**
 * Beneficio por pronto pago (functional-requirements.md §9).
 * Solo COBRADOR propietario; crédito con saldo ordinario 0 y sin devolución vigente.
 * Tramo por la fecha del último pago ordinario desde fecha_inicio:
 *   <= día 7 -> 15% del capital; días 8-14 -> 10%; > día 14 -> rechazo.
 * La devolución sale del saldo disponible de la cartera original.
 */
@Service
@RequiredArgsConstructor
public class ProntoPagoService {

    private final CreditoRepository creditoRepository;
    private final CarteraRepository carteraRepository;
    private final CuotaRepository cuotaRepository;
    private final DevolucionProntoPagoRepository devolucionRepository;
    private final PagoRepository pagoRepository;
    private final SaldoCredito saldoCredito;
    private final CarteraService carteraService;

    @Transactional
    public DevolucionResponseDto aplicar(Integer creditoId, CobradorEntity cobrador) {
        CreditoEntity creditoRef = creditoRepository.findById(creditoId)
                .orElseThrow(() -> ApiException.notFound("CREDITO_NOT_FOUND", "Crédito no encontrado."));

        // Orden de bloqueo: cartera -> credito -> cuotas.
        CarteraEntity cartera = carteraRepository.findByIdForUpdate(creditoRef.getCartera().getId())
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));

        if (cartera.getCobrador() == null || !cartera.getCobrador().getId().equals(cobrador.getId())) {
            throw ApiException.forbidden("No tienes acceso a la cartera de este crédito.");
        }

        CreditoEntity credito = creditoRepository.findByIdForUpdate(creditoId)
                .orElseThrow(() -> ApiException.notFound("CREDITO_NOT_FOUND", "Crédito no encontrado."));
        List<CuotaEntity> cuotas = cuotaRepository.findByCreditoIdForUpdate(creditoId);

        // Un crédito refinanciado no genera beneficio de pronto pago.
        if ("REFINANCIADO".equals(credito.getEstado())) {
            throw ApiException.conflict("INVALID_STATE",
                    "El crédito fue refinanciado: no aplica el beneficio de pronto pago.");
        }

        // Saldo ordinario debe estar en cero (crédito totalmente pagado en lo ordinario).
        if (saldoCredito.saldoOrdinario(credito, cuotas).signum() != 0) {
            throw ApiException.conflict("INVALID_STATE",
                    "El beneficio solo aplica cuando el crédito está totalmente pagado.");
        }
        // No puede existir otra devolución vigente.
        if (devolucionRepository.findByCredito_IdAndAnuladaFalse(creditoId).isPresent()) {
            throw ApiException.conflict("INVALID_STATE", "El crédito ya tiene una devolución de pronto pago vigente.");
        }

        LocalDateTime ultimoPago = pagoRepository.ultimaFechaPagoOrdinario(creditoId);
        if (ultimoPago == null) {
            throw ApiException.conflict("INVALID_STATE", "No hay pagos ordinarios registrados para el crédito.");
        }
        long dias = ChronoUnit.DAYS.between(credito.getFechaInicio(), ultimoPago.toLocalDate());

        BigDecimal porcentaje;
        if (dias <= 7) {
            porcentaje = new BigDecimal("15.00");
        } else if (dias <= 14) {
            porcentaje = new BigDecimal("10.00");
        } else {
            throw ApiException.conflict("INVALID_STATE",
                    "El crédito se pagó después del día 14: no hay beneficio por pronto pago.");
        }

        BigDecimal monto = credito.getCapital().multiply(porcentaje)
                .divide(BigDecimal.valueOf(100)).setScale(0, java.math.RoundingMode.DOWN).setScale(2);

        if (cartera.getSaldoDisponible().compareTo(monto) < 0) {
            throw ApiException.conflict("INSUFFICIENT_BALANCE",
                    "La cartera no tiene saldo suficiente para la devolución. Comunicar a un ADMIN.");
        }

        cartera.setSaldoDisponible(cartera.getSaldoDisponible().subtract(monto));
        carteraRepository.save(cartera);

        DevolucionProntoPagoEntity devol = devolucionRepository.save(DevolucionProntoPagoEntity.builder()
                .credito(credito).cartera(cartera).montoDevuelto(monto).porcentaje(porcentaje)
                .cobrador(cobrador).anulada(false).build());

        carteraService.registrarMovimiento(cartera, "DEVOLUCION", "SALIDA", monto,
                credito, null, devol, null, cobrador, "Devolución pronto pago crédito #" + credito.getId());

        return new DevolucionResponseDto(devol.getId(), credito.getId(), cartera.getId(),
                monto, porcentaje, devol.getFecha());
    }
}
