package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.PagoRequestDto;
import com.ud.cobranzas.model.dto.PagoResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;
import com.ud.cobranzas.model.entity.OperacionPagoEntity;
import com.ud.cobranzas.model.entity.PagoEntity;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.CreditoRepository;
import com.ud.cobranzas.repository.CuotaRepository;
import com.ud.cobranzas.repository.OperacionPagoRepository;
import com.ud.cobranzas.repository.PagoRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PagoService {

    private final CreditoRepository creditoRepository;
    private final CarteraRepository carteraRepository;
    private final CuotaRepository cuotaRepository;
    private final OperacionPagoRepository operacionPagoRepository;
    private final PagoRepository pagoRepository;
    private final MoraCalculator moraCalculator;
    private final SaldoCredito saldoCredito;
    private final CarteraService carteraService;

    @Transactional
    public PagoResponseDto registrarPago(UUID idempotencyKey, PagoRequestDto req, CobradorEntity cobrador) {
        // Monto normalizado para idempotencia: 600000 y 600000.00 producen el mismo hash.
        String montoCanonico = req.monto().stripTrailingZeros().toPlainString();
        String payloadHash = hash(req.creditoId() + "|" + montoCanonico);

        // Idempotencia: misma clave + mismo payload -> respuesta original; distinto -> 409.
        Optional<OperacionPagoEntity> existente = operacionPagoRepository.findByIdempotencyKey(idempotencyKey);
        if (existente.isPresent()) {
            OperacionPagoEntity op = existente.get();
            if (!payloadHash.equals(op.getPayloadHash())) {
                throw ApiException.conflict("IDEMPOTENCY_CONFLICT",
                        "La clave de idempotencia ya fue usada con otros datos.");
            }
            return construirRespuestaDesdeOperacion(op);
        }

        // --- Orden fijo de bloqueos: cartera -> credito -> cuotas ---
        CreditoEntity creditoRef = creditoRepository.findById(req.creditoId())
                .orElseThrow(() -> ApiException.notFound("CREDITO_NOT_FOUND", "Crédito no encontrado."));

        CarteraEntity cartera = carteraRepository.findByIdForUpdate(creditoRef.getCartera().getId())
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));

        // Autorización por pertenencia: solo el COBRADOR dueño de la cartera.
        if (cartera.getCobrador() == null || !cartera.getCobrador().getId().equals(cobrador.getId())) {
            throw ApiException.forbidden("No tienes acceso a la cartera de este crédito.");
        }

        CreditoEntity credito = creditoRepository.findByIdForUpdate(req.creditoId())
                .orElseThrow(() -> ApiException.notFound("CREDITO_NOT_FOUND", "Crédito no encontrado."));
        List<CuotaEntity> cuotas = cuotaRepository.findByCreditoIdForUpdate(req.creditoId());

        if (!"ABIERTO".equals(credito.getEstado())) {
            throw ApiException.conflict("INVALID_STATE", "El crédito no está abierto para recibir pagos.");
        }

        BigDecimal monto = req.monto();
        if (monto.signum() <= 0 || monto.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException("El monto del pago debe ser un entero positivo en pesos.");
        }

        LocalDate hoy = LocalDate.now();
        BigDecimal saldoOrd = saldoCredito.saldoOrdinario(credito, cuotas);
        BigDecimal moraPendiente = moraPendienteActual(credito, hoy);

        BigDecimal obligacionTotal = saldoOrd.add(moraPendiente);
        if (monto.compareTo(obligacionTotal) > 0) {
            throw ApiException.conflict("AMOUNT_EXCEEDS_OBLIGATION",
                    "El pago supera la obligación total pendiente del crédito.");
        }

        // Cabecera de la operación (idempotente).
        OperacionPagoEntity operacion = operacionPagoRepository.save(OperacionPagoEntity.builder()
                .idempotencyKey(idempotencyKey)
                .credito(credito)
                .cobrador(cobrador)
                .montoRecibido(monto)
                .payloadHash(payloadHash)
                .anulada(false)
                .build());

        BigDecimal restante = monto;
        BigDecimal aplicadoOrdinario = BigDecimal.ZERO;

        // 1) Ordinario: cuotas PENDIENTE en orden cronológico (numero_cuota ASC).
        List<CuotaEntity> ordenadas = cuotas.stream()
                .sorted((a, b) -> a.getNumeroCuota().compareTo(b.getNumeroCuota()))
                .toList();
        for (CuotaEntity cuota : ordenadas) {
            if (restante.signum() <= 0) {
                break;
            }
            if ("PAGADA".equals(cuota.getEstado())) {
                continue;
            }
            BigDecimal saldoCuota = cuota.getMontoCuota().subtract(cuota.getMontoPagado());
            if (saldoCuota.signum() <= 0) {
                continue;
            }
            BigDecimal aplicar = restante.min(saldoCuota);
            cuota.setMontoPagado(cuota.getMontoPagado().add(aplicar));
            if (cuota.getMontoPagado().compareTo(cuota.getMontoCuota()) == 0) {
                cuota.setEstado("PAGADA");
            }
            cuotaRepository.save(cuota);
            pagoRepository.save(PagoEntity.builder()
                    .operacionPago(operacion).cuota(cuota).tipo("ORDINARIO").monto(aplicar).build());
            restante = restante.subtract(aplicar);
            aplicadoOrdinario = aplicadoOrdinario.add(aplicar);
        }

        BigDecimal nuevoSaldoOrd = saldoOrd.subtract(aplicadoOrdinario);

        // 2) Congelar mora si el saldo ordinario pasó de > 0 a 0 con este pago.
        if (saldoOrd.signum() > 0 && nuevoSaldoOrd.signum() == 0 && credito.getMontoMoraCongelado() == null) {
            BigDecimal pct = moraCalculator.porcentajeA(credito.getFechaFin(), hoy);
            BigDecimal montoMora = moraCalculator.montoMora(credito.getCapital(), pct);
            credito.setFechaCongelacionMora(hoy);
            credito.setPorcentajeMoraCongelado(pct);
            credito.setMontoMoraCongelado(montoMora);
        }

        // 3) Remanente -> mora.
        BigDecimal aplicadoMora = BigDecimal.ZERO;
        if (restante.signum() > 0 && credito.getMontoMoraCongelado() != null) {
            BigDecimal moraRestante = credito.getMontoMoraCongelado().subtract(credito.getMoraPagada());
            BigDecimal aplicar = restante.min(moraRestante);
            if (aplicar.signum() > 0) {
                credito.setMoraPagada(credito.getMoraPagada().add(aplicar));
                pagoRepository.save(PagoEntity.builder()
                        .operacionPago(operacion).cuota(null).tipo("MORA").monto(aplicar).build());
                restante = restante.subtract(aplicar);
                aplicadoMora = aplicadoMora.add(aplicar);
            }
        }

        // El importe íntegro recibido vuelve al saldo disponible de la cartera + movimiento PAGO.
        cartera.setSaldoDisponible(cartera.getSaldoDisponible().add(monto));
        carteraRepository.save(cartera);
        carteraService.registrarMovimiento(cartera, "PAGO", "ENTRADA", monto,
                credito, operacion, cobrador, "Pago de crédito #" + credito.getId());

        // Cierre: saldo ordinario 0 y mora pendiente 0.
        BigDecimal moraPendienteFinal = moraPendienteActual(credito, hoy);
        if (nuevoSaldoOrd.signum() == 0 && moraPendienteFinal.signum() == 0) {
            credito.setEstado("PAGADO");
        }
        creditoRepository.save(credito);

        return new PagoResponseDto(operacion.getId(), credito.getId(), monto,
                aplicadoOrdinario, aplicadoMora, nuevoSaldoOrd, moraPendienteFinal, credito.getEstado());
    }

    /** Mora pendiente considerando congelación (si existe) o cálculo por fecha. */
    private BigDecimal moraPendienteActual(CreditoEntity credito, LocalDate fecha) {
        if (credito.getMontoMoraCongelado() != null) {
            return credito.getMontoMoraCongelado().subtract(credito.getMoraPagada()).max(BigDecimal.ZERO);
        }
        return moraCalculator.montoMoraA(credito.getCapital(), credito.getFechaFin(), fecha);
    }

    private PagoResponseDto construirRespuestaDesdeOperacion(OperacionPagoEntity op) {
        CreditoEntity credito = op.getCredito();
        List<CuotaEntity> cuotas = cuotaRepository.findByCredito_IdOrderByNumeroCuotaAsc(credito.getId());
        BigDecimal saldoOrd = saldoCredito.saldoOrdinario(credito, cuotas);
        BigDecimal mora = moraPendienteActual(credito, LocalDate.now());
        // Replay idempotente: devolver los valores reales aplicados por esta operación.
        BigDecimal aplicadoOrdinario = pagoRepository.totalPorOperacionYTipo(op.getId(), "ORDINARIO");
        BigDecimal aplicadoMora = pagoRepository.totalPorOperacionYTipo(op.getId(), "MORA");
        return new PagoResponseDto(op.getId(), credito.getId(), op.getMontoRecibido(),
                aplicadoOrdinario, aplicadoMora, saldoOrd, mora, credito.getEstado());
    }

    private String hash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo calcular el hash de idempotencia", e);
        }
    }
}
