package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import org.springframework.http.HttpStatus;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.PagoRequestDto;
import com.ud.cobranzas.model.dto.PagoResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;
import com.ud.cobranzas.model.entity.OperacionPagoEntity;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.CreditoRepository;
import com.ud.cobranzas.repository.CuotaRepository;
import com.ud.cobranzas.repository.OperacionPagoRepository;
import com.ud.cobranzas.repository.PagoRepository;

class PagoServiceTest {

    private final CreditoRepository creditoRepository = mock(CreditoRepository.class);
    private final CarteraRepository carteraRepository = mock(CarteraRepository.class);
    private final CuotaRepository cuotaRepository = mock(CuotaRepository.class);
    private final OperacionPagoRepository operacionPagoRepository = mock(OperacionPagoRepository.class);
    private final PagoRepository pagoRepository = mock(PagoRepository.class);
    private final MoraCalculator moraCalculator = new MoraCalculator();
    private final SaldoCredito saldoCredito = new SaldoCredito(moraCalculator);
    private final CarteraService carteraService = mock(CarteraService.class);

    private final PagoService service = new PagoService(
            creditoRepository, carteraRepository, cuotaRepository, operacionPagoRepository,
            pagoRepository, moraCalculator, saldoCredito, carteraService);

    private final CobradorEntity cob = CobradorEntity.builder().id(5).rol("COBRADOR").nombreCobrador("c").build();

    private CarteraEntity cartera;
    private CreditoEntity credito;
    private List<CuotaEntity> cuotas;

    /** Crédito quincenal: capital 1.000.000, total 1.200.000, 2 cuotas de 600.000. */
    private void escenarioBase(CobradorEntity dueno, LocalDate fechaFin) {
        cartera = CarteraEntity.builder().id(1).cobrador(dueno)
                .saldoDisponible(BigDecimal.ZERO).capitalInicial(new BigDecimal("1000000")).build();
        credito = CreditoEntity.builder().id(100).cartera(cartera)
                .capital(new BigDecimal("1000000")).tasaInteres(new BigDecimal("20.00"))
                .totalOrdinario(new BigDecimal("1200000")).frecuenciaPago("QUINCENAL")
                .fechaInicio(LocalDate.of(2026, 1, 1)).fechaFin(fechaFin)
                .estado("ABIERTO").moraPagada(BigDecimal.ZERO).build();
        cuotas = new ArrayList<>(List.of(
                CuotaEntity.builder().id(11).credito(credito).numeroCuota(1)
                        .montoCuota(new BigDecimal("600000")).montoPagado(BigDecimal.ZERO)
                        .fechaVencimiento(LocalDate.of(2026, 1, 16)).estado("PENDIENTE").build(),
                CuotaEntity.builder().id(12).credito(credito).numeroCuota(2)
                        .montoCuota(new BigDecimal("600000")).montoPagado(BigDecimal.ZERO)
                        .fechaVencimiento(fechaFin).estado("PENDIENTE").build()));

        when(operacionPagoRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(creditoRepository.findById(100)).thenReturn(Optional.of(credito));
        when(creditoRepository.findByIdForUpdate(100)).thenReturn(Optional.of(credito));
        when(carteraRepository.findByIdForUpdate(1)).thenReturn(Optional.of(cartera));
        when(cuotaRepository.findByCreditoIdForUpdate(100)).thenReturn(cuotas);
        when(cuotaRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(creditoRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(carteraRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(pagoRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(operacionPagoRepository.save(any())).thenAnswer(i -> {
            OperacionPagoEntity o = i.getArgument(0); o.setId(900); return o; });
    }

    private PagoResponseDto pagar(String monto) {
        return service.registrarPago(UUID.randomUUID(), new PagoRequestDto(100, new BigDecimal(monto)), cob);
    }

    @Test
    void pagoParcialDejaCuotaPendiente() {
        escenarioBase(cob, LocalDate.now().plusMonths(1));
        PagoResponseDto r = pagar("300000");
        assertEquals("ABIERTO", r.estadoCredito());
        assertEquals(0, new BigDecimal("300000").compareTo(r.aplicadoOrdinario()));
        assertEquals("PENDIENTE", cuotas.get(0).getEstado());
        assertEquals(0, new BigDecimal("300000").compareTo(cartera.getSaldoDisponible())); // pago vuelve integro
    }

    @Test
    void pagoMultiCuotaMarcaAmbasPagadas() {
        escenarioBase(cob, LocalDate.now().plusMonths(1));   // vence en el futuro: sin mora
        PagoResponseDto r = pagar("1200000");
        assertEquals("PAGADO", r.estadoCredito());
        assertEquals("PAGADA", cuotas.get(0).getEstado());
        assertEquals("PAGADA", cuotas.get(1).getEstado());
        assertEquals(0, BigDecimal.ZERO.compareTo(r.saldoOrdinarioPendiente()));
    }

    @Test
    void pagoExcesivoLanza409() {
        escenarioBase(cob, LocalDate.now().plusMonths(1));   // sin mora: obligación = 1.200.000
        ApiException ex = assertThrows(ApiException.class, () -> pagar("1300000"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("AMOUNT_EXCEEDS_OBLIGATION", ex.getCode());
    }

    @Test
    void ordinarioYMoraEnUnMismoPagoCongelaYCobra() {
        // fecha_fin hace 7 días -> mora 5% de 1.000.000 = 50.000. Obligación = 1.200.000 + 50.000.
        LocalDate fin = LocalDate.now().minusDays(7);
        escenarioBase(cob, fin);
        PagoResponseDto r = pagar("1250000");   // salda ordinario (1.200.000) + 50.000 de mora
        assertEquals(0, new BigDecimal("1200000").compareTo(r.aplicadoOrdinario()));
        assertEquals(0, new BigDecimal("50000").compareTo(r.aplicadoMora()));
        assertEquals("PAGADO", r.estadoCredito());
        assertEquals(0, new BigDecimal("50000").compareTo(credito.getMontoMoraCongelado()));
        assertEquals(fin.plusDays(7), credito.getFechaCongelacionMora());
    }

    @Test
    void cierraSoloCuandoMoraTambienEsCero() {
        LocalDate fin = LocalDate.now().minusDays(7);
        escenarioBase(cob, fin);
        // Paga solo el ordinario: congela mora 50.000 pero NO cierra (mora pendiente).
        PagoResponseDto r = pagar("1200000");
        assertEquals("ABIERTO", r.estadoCredito());
        assertEquals(0, new BigDecimal("50000").compareTo(r.moraPendiente()));
        assertEquals(0, new BigDecimal("50000").compareTo(credito.getMontoMoraCongelado()));
    }

    @Test
    void replayIdempotenteDevuelveOperacionOriginal() {
        escenarioBase(cob, LocalDate.of(2026, 2, 1));
        UUID key = UUID.randomUUID();
        String hashEsperado = sha256("100|600000");
        OperacionPagoEntity previa = OperacionPagoEntity.builder()
                .id(900).credito(credito).cobrador(cob).montoRecibido(new BigDecimal("600000"))
                .payloadHash(hashEsperado).anulada(false).build();
        when(operacionPagoRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(previa));
        when(cuotaRepository.findByCredito_IdOrderByNumeroCuotaAsc(100)).thenReturn(cuotas);

        PagoResponseDto r = service.registrarPago(key, new PagoRequestDto(100, new BigDecimal("600000")), cob);
        assertEquals(900, r.operacionPagoId());   // devuelve la original, no crea nueva
    }

    @Test
    void mismaClaveDistintoPayloadLanza409() {
        escenarioBase(cob, LocalDate.of(2026, 2, 1));
        UUID key = UUID.randomUUID();
        OperacionPagoEntity previa = OperacionPagoEntity.builder()
                .id(900).credito(credito).montoRecibido(new BigDecimal("600000"))
                .payloadHash("otro-hash-distinto").anulada(false).build();
        when(operacionPagoRepository.findByIdempotencyKey(key)).thenReturn(Optional.of(previa));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.registrarPago(key, new PagoRequestDto(100, new BigDecimal("600000")), cob));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("IDEMPOTENCY_CONFLICT", ex.getCode());
    }

    @Test
    void carteraAjenaLanza403() {
        CobradorEntity otro = CobradorEntity.builder().id(99).rol("COBRADOR").build();
        escenarioBase(otro, LocalDate.of(2026, 2, 1));   // cartera pertenece a 99
        ApiException ex = assertThrows(ApiException.class, () -> pagar("100000"));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }

    @Test
    void creditoInexistenteLanza404() {
        when(operacionPagoRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(creditoRepository.findById(100)).thenReturn(Optional.empty());
        ApiException ex = assertThrows(ApiException.class, () -> pagar("100000"));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
        assertEquals("CREDITO_NOT_FOUND", ex.getCode());
    }

    private String sha256(String in) {
        try {
            var md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(in.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { throw new RuntimeException(e); }
    }
}
