package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.AnulacionResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;
import com.ud.cobranzas.model.entity.DevolucionProntoPagoEntity;
import com.ud.cobranzas.model.entity.MovimientoCarteraEntity;
import com.ud.cobranzas.model.entity.OperacionPagoEntity;
import com.ud.cobranzas.model.entity.PagoEntity;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.CreditoRepository;
import com.ud.cobranzas.repository.CuotaRepository;
import com.ud.cobranzas.repository.DevolucionProntoPagoRepository;
import com.ud.cobranzas.repository.MovimientoCarteraRepository;
import com.ud.cobranzas.repository.OperacionPagoRepository;
import com.ud.cobranzas.repository.PagoRepository;

import lombok.RequiredArgsConstructor;

/**
 * Anulación de una operación de pago (functional-requirements.md §10). Solo ADMIN.
 * Reversión en cascada: devolución de pronto pago, pagos sobre cuotas y mora,
 * limpieza de mora congelada, reapertura del crédito y movimientos compensatorios.
 * Nunca borra; valida que no deje la cartera en negativo.
 *
 * Cada movimiento ANULACION referencia el movimiento que compensa
 * (movimiento_revertido_id), como exige el CHECK chk_mov_anulacion_revertido.
 */
@Service
@RequiredArgsConstructor
public class AnulacionService {

    private final OperacionPagoRepository operacionPagoRepository;
    private final CreditoRepository creditoRepository;
    private final CarteraRepository carteraRepository;
    private final CuotaRepository cuotaRepository;
    private final PagoRepository pagoRepository;
    private final DevolucionProntoPagoRepository devolucionRepository;
    private final MovimientoCarteraRepository movimientoRepository;
    private final SaldoCredito saldoCredito;
    private final MoraCalculator moraCalculator;
    private final CarteraService carteraService;

    @Transactional
    public AnulacionResponseDto anular(Integer operacionId, String motivo, CobradorEntity admin) {
        OperacionPagoEntity opRef = operacionPagoRepository.findById(operacionId)
                .orElseThrow(() -> ApiException.notFound("OPERACION_NOT_FOUND", "Operación de pago no encontrada."));

        // Orden de bloqueo: cartera -> credito -> cuotas (+ operacion).
        CarteraEntity cartera = carteraRepository.findByIdForUpdate(opRef.getCredito().getCartera().getId())
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));
        CreditoEntity credito = creditoRepository.findByIdForUpdate(opRef.getCredito().getId())
                .orElseThrow(() -> ApiException.notFound("CREDITO_NOT_FOUND", "Crédito no encontrado."));
        List<CuotaEntity> cuotas = cuotaRepository.findByCreditoIdForUpdate(credito.getId());
        OperacionPagoEntity op = operacionPagoRepository.findByIdForUpdate(operacionId)
                .orElseThrow(() -> ApiException.notFound("OPERACION_NOT_FOUND", "Operación de pago no encontrada."));

        if (Boolean.TRUE.equals(op.getAnulada())) {
            throw ApiException.conflict("INVALID_STATE", "La operación ya está anulada.");
        }
        if ("REFINANCIADO".equals(credito.getEstado())
                || creditoRepository.existsByCreditoOrigenId(credito.getId())) {
            throw ApiException.conflict("INVALID_STATE",
                    "No se puede anular: el crédito fue refinanciado.");
        }

        List<PagoEntity> pagos = pagoRepository.findByOperacionPago_Id(operacionId);

        // Saldo ordinario ANTES de revertir los pagos de esta operación.
        BigDecimal saldoOrdinarioAntes = saldoCredito.saldoOrdinario(credito, cuotas);

        // 1) Revertir en memoria las filas de pago sobre cuotas (ORDINARIO) y mora (MORA).
        for (PagoEntity p : pagos) {
            if ("ORDINARIO".equals(p.getTipo()) && p.getCuota() != null) {
                CuotaEntity cuota = cuotas.stream()
                        .filter(c -> c.getId().equals(p.getCuota().getId()))
                        .findFirst().orElse(p.getCuota());
                cuota.setMontoPagado(cuota.getMontoPagado().subtract(p.getMonto()).max(BigDecimal.ZERO));
                if (cuota.getMontoPagado().compareTo(cuota.getMontoCuota()) < 0) {
                    cuota.setEstado("PENDIENTE");
                }
                cuotaRepository.save(cuota);
            } else if ("MORA".equals(p.getTipo())) {
                credito.setMoraPagada(credito.getMoraPagada().subtract(p.getMonto()).max(BigDecimal.ZERO));
            }
        }

        // Saldo ordinario DESPUÉS de revertir los pagos.
        BigDecimal saldoOrd = saldoCredito.saldoOrdinario(credito, cuotas);

        // 2) Revertir la devolución de pronto pago SOLO si esta operación fue la que
        //    CERRÓ el saldo ordinario. Condiciones:
        //      - el ordinario estaba en 0 antes y vuelve a ser > 0 tras revertir, y
        //      - esta operación es el ÚLTIMO pago ordinario del crédito (la que cerró).
        //    Así, anular un abono parcial anterior (que no fue el cierre) NO revierte la
        //    devolución vigente, que sigue ligada al pago que realmente cerró el ordinario.
        BigDecimal reingresoDevolucion = BigDecimal.ZERO;
        DevolucionProntoPagoEntity devolucion = devolucionRepository
                .findByCredito_IdAndAnuladaFalse(credito.getId()).orElse(null);
        boolean revertirDevolucion = devolucion != null
                && saldoOrdinarioAntes.signum() == 0
                && saldoOrd.signum() > 0
                && esOperacionDeCierreOrdinario(credito.getId(), pagos);
        if (revertirDevolucion) {
            reingresoDevolucion = devolucion.getMontoDevuelto();
        }

        // 3) Validar que la anulación no deje la cartera en negativo.
        //    saldo + reingreso_devolucion - monto_recibido >= 0
        BigDecimal saldoFinal = cartera.getSaldoDisponible()
                .add(reingresoDevolucion).subtract(op.getMontoRecibido());
        if (saldoFinal.signum() < 0) {
            throw ApiException.conflict("INSUFFICIENT_BALANCE",
                    "La anulación dejaría la cartera en saldo negativo.");
        }

        // 4) Aplicar la reversión de la devolución (movimiento compensatorio que
        //    referencia el movimiento DEVOLUCION original).
        if (revertirDevolucion) {
            devolucion.setAnulada(true);
            devolucionRepository.save(devolucion);
            cartera.setSaldoDisponible(cartera.getSaldoDisponible().add(reingresoDevolucion));
            MovimientoCarteraEntity movDevolucion = movimientoRepository
                    .findMovimientoDevolucion(devolucion.getId())
                    .orElseThrow(() -> ApiException.conflict("INVALID_STATE",
                            "No se encontró el movimiento de devolución a revertir."));
            carteraService.registrarMovimiento(cartera, "ANULACION", "ENTRADA", reingresoDevolucion,
                    credito, op, devolucion, movDevolucion, admin,
                    "Reversión devolución pronto pago (anulación op #" + op.getId() + ")");
        }

        // 5) Si el saldo ordinario vuelve a ser > 0, descongelar la mora.
        if (saldoOrd.signum() > 0 && credito.getMontoMoraCongelado() != null) {
            credito.setFechaCongelacionMora(null);
            credito.setPorcentajeMoraCongelado(null);
            credito.setMontoMoraCongelado(null);
            credito.setMoraPagada(BigDecimal.ZERO);
        }

        // 6) Reabrir el crédito si había quedado PAGADO.
        if ("PAGADO".equals(credito.getEstado())) {
            credito.setEstado("ABIERTO");
        }

        // 7) Marcar la operación como anulada (nunca se borra).
        op.setAnulada(true);
        op.setFechaAnulacion(LocalDateTime.now());
        op.setAnuladaPor(admin);
        op.setMotivoAnulacion(motivo);
        operacionPagoRepository.save(op);

        // 8) Movimiento compensatorio por el pago revertido (SALIDA del dinero recibido),
        //    referenciando el movimiento PAGO original.
        cartera.setSaldoDisponible(cartera.getSaldoDisponible().subtract(op.getMontoRecibido()));
        MovimientoCarteraEntity movPago = movimientoRepository
                .findMovimientoPagoDeOperacion(op.getId())
                .orElseThrow(() -> ApiException.conflict("INVALID_STATE",
                        "No se encontró el movimiento de pago a revertir."));
        carteraService.registrarMovimiento(cartera, "ANULACION", "SALIDA", op.getMontoRecibido(),
                credito, op, null, movPago, admin, "Anulación de pago op #" + op.getId() + ": " + motivo);
        carteraRepository.save(cartera);

        creditoRepository.save(credito);

        BigDecimal moraPendiente = moraPendiente(credito, saldoOrd);
        return new AnulacionResponseDto(op.getId(), credito.getId(), credito.getEstado(),
                saldoOrd, moraPendiente, reingresoDevolucion, cartera.getSaldoDisponible());
    }

    /**
     * ¿Es esta operación el ÚLTIMO pago ordinario del crédito (la que cerró el ordinario)?
     * Compara la fecha máxima de los pagos ORDINARIOS de esta operación con la fecha
     * máxima de todos los pagos ordinarios no anulados del crédito. Si coinciden, esta
     * operación es la de cierre; si es anterior, fue un abono parcial previo.
     */
    private boolean esOperacionDeCierreOrdinario(Integer creditoId, List<PagoEntity> pagosOperacion) {
        java.time.LocalDateTime maxDeEstaOp = pagosOperacion.stream()
                .filter(p -> "ORDINARIO".equals(p.getTipo()))
                .map(PagoEntity::getFechaPago)
                .filter(f -> f != null)
                .max(java.time.LocalDateTime::compareTo)
                .orElse(null);
        if (maxDeEstaOp == null) {
            return false; // esta operación no aportó al ordinario: no pudo cerrarlo
        }
        java.time.LocalDateTime maxDelCredito = pagoRepository.ultimaFechaPagoOrdinario(creditoId);
        return maxDelCredito != null && !maxDeEstaOp.isBefore(maxDelCredito);
    }

    /**
     * Mora pendiente tras la anulación:
     * - Si sigue congelada: monto congelado - mora pagada.
     * - Si quedó descongelada (saldo ordinario > 0): mora real vigente a hoy
     *   calculada desde el capital y la fecha de fin.
     */
    private BigDecimal moraPendiente(CreditoEntity credito, BigDecimal saldoOrdinario) {
        if (credito.getMontoMoraCongelado() != null) {
            return credito.getMontoMoraCongelado().subtract(credito.getMoraPagada()).max(BigDecimal.ZERO);
        }
        if (saldoOrdinario.signum() > 0) {
            return moraCalculator.montoMoraA(credito.getCapital(), credito.getFechaFin(), LocalDate.now());
        }
        return BigDecimal.ZERO;
    }
}
