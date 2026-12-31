package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import org.springframework.http.HttpStatus;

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

class AnulacionServiceTest {

    private final OperacionPagoRepository operacionPagoRepository = mock(OperacionPagoRepository.class);
    private final CreditoRepository creditoRepository = mock(CreditoRepository.class);
    private final CarteraRepository carteraRepository = mock(CarteraRepository.class);
    private final CuotaRepository cuotaRepository = mock(CuotaRepository.class);
    private final PagoRepository pagoRepository = mock(PagoRepository.class);
    private final DevolucionProntoPagoRepository devolucionRepository = mock(DevolucionProntoPagoRepository.class);
    private final MovimientoCarteraRepository movimientoRepository = mock(MovimientoCarteraRepository.class);
    private final MoraCalculator moraCalculator = new MoraCalculator();
    private final SaldoCredito saldoCredito = new SaldoCredito(moraCalculator);
    private final CarteraService carteraService = mock(CarteraService.class);

    private final AnulacionService service = new AnulacionService(
            operacionPagoRepository, creditoRepository, carteraRepository, cuotaRepository,
            pagoRepository, devolucionRepository, movimientoRepository, saldoCredito,
            moraCalculator, carteraService);

    private final CobradorEntity admin = CobradorEntity.builder().id(1).rol("ADMIN").build();

    private CarteraEntity cartera;
    private CreditoEntity credito;
    private OperacionPagoEntity op;
    private List<CuotaEntity> cuotas;

    /**
     * Crédito PAGADO por la operación que anularemos.
     * Operación recibió 1.200.000 que subieron el saldo de cartera.
     */
    private void escenario(String estadoCredito, BigDecimal montoRecibido, BigDecimal saldoCartera) {
        cartera = CarteraEntity.builder().id(1).cobrador(admin)
                .saldoDisponible(saldoCartera).capitalInicial(new BigDecimal("1000000")).build();
        credito = CreditoEntity.builder().id(100).cartera(cartera)
                .capital(new BigDecimal("1000000")).tasaInteres(new BigDecimal("20.00"))
                .totalOrdinario(new BigDecimal("1200000")).frecuenciaPago("QUINCENAL")
                .fechaInicio(LocalDate.of(2026, 1, 1)).fechaFin(LocalDate.of(2026, 2, 1))
                .estado(estadoCredito).moraPagada(BigDecimal.ZERO).build();
        cuotas = new ArrayList<>(List.of(
                CuotaEntity.builder().id(11).credito(credito).numeroCuota(1)
                        .montoCuota(new BigDecimal("600000")).montoPagado(new BigDecimal("600000"))
                        .fechaVencimiento(LocalDate.of(2026, 1, 16)).estado("PAGADA").build(),
                CuotaEntity.builder().id(12).credito(credito).numeroCuota(2)
                        .montoCuota(new BigDecimal("600000")).montoPagado(new BigDecimal("600000"))
                        .fechaVencimiento(LocalDate.of(2026, 2, 1)).estado("PAGADA").build()));
        op = OperacionPagoEntity.builder().id(900).credito(credito).cobrador(admin)
                .montoRecibido(montoRecibido).fecha(LocalDateTime.of(2026, 1, 20, 9, 0))
                .anulada(false).build();

        LocalDateTime fechaPagoCierre = LocalDateTime.of(2026, 1, 20, 9, 0);
        List<PagoEntity> pagos = new ArrayList<>(List.of(
                PagoEntity.builder().id(1).operacionPago(op).cuota(cuotas.get(0))
                        .tipo("ORDINARIO").monto(new BigDecimal("600000")).fechaPago(fechaPagoCierre).build(),
                PagoEntity.builder().id(2).operacionPago(op).cuota(cuotas.get(1))
                        .tipo("ORDINARIO").monto(new BigDecimal("600000")).fechaPago(fechaPagoCierre).build()));

        // Esta operación es la de cierre del ordinario (su última fecha ORDINARIA == la del crédito).
        when(pagoRepository.ultimaFechaPagoOrdinario(100)).thenReturn(fechaPagoCierre);

        when(operacionPagoRepository.findById(900)).thenReturn(Optional.of(op));
        when(operacionPagoRepository.findByIdForUpdate(900)).thenReturn(Optional.of(op));
        when(carteraRepository.findByIdForUpdate(1)).thenReturn(Optional.of(cartera));
        when(creditoRepository.findByIdForUpdate(100)).thenReturn(Optional.of(credito));
        when(creditoRepository.existsByCreditoOrigenId(100)).thenReturn(false);
        when(cuotaRepository.findByCreditoIdForUpdate(100)).thenReturn(cuotas);
        when(pagoRepository.findByOperacionPago_Id(900)).thenReturn(pagos);
        when(devolucionRepository.findByCredito_IdAndAnuladaFalse(100)).thenReturn(Optional.empty());
        when(cuotaRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(creditoRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(carteraRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(operacionPagoRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(devolucionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        // Movimiento PAGO original que la ANULACION debe compensar (movimiento_revertido_id).
        when(movimientoRepository.findMovimientoPagoDeOperacion(900)).thenReturn(Optional.of(
                MovimientoCarteraEntity.builder().id(500).tipo("PAGO").cartera(cartera)
                        .operacionPago(op).monto(montoRecibido).build()));
        when(carteraService.registrarMovimiento(any(), anyString(), anyString(), any(),
                any(), any(), any(), any(), any(), anyString())).thenReturn(null);
    }

    @Test
    void anulaPagoQueCerroElCreditoLoReabreYRevierteCuotas() {
        // Cartera tenía 1.200.000 recuperados por el pago.
        escenario("PAGADO", new BigDecimal("1200000"), new BigDecimal("1200000"));
        AnulacionResponseDto r = service.anular(900, "corrección", admin);

        assertEquals("ABIERTO", r.estadoCredito());
        assertTrue(op.getAnulada());
        assertEquals("corrección", op.getMotivoAnulacion());
        // Cuotas revertidas a PENDIENTE.
        assertEquals("PENDIENTE", cuotas.get(0).getEstado());
        assertEquals("PENDIENTE", cuotas.get(1).getEstado());
        assertEquals(0, BigDecimal.ZERO.compareTo(cuotas.get(0).getMontoPagado()));
        // Cartera: 1.200.000 - 1.200.000 = 0.
        assertEquals(0, BigDecimal.ZERO.compareTo(r.saldoDisponibleCartera()));
        assertEquals(0, new BigDecimal("1200000").compareTo(r.saldoOrdinarioPendiente()));
    }

    @Test
    void elMovimientoAnulacionReferenciaElPagoOriginal() {
        // El CHECK de PostgreSQL exige movimiento_revertido_id NOT NULL en ANULACION.
        escenario("PAGADO", new BigDecimal("1200000"), new BigDecimal("1200000"));
        service.anular(900, "corrección", admin);

        var captor = org.mockito.ArgumentCaptor.forClass(MovimientoCarteraEntity.class);
        org.mockito.Mockito.verify(carteraService).registrarMovimiento(
                any(), eq("ANULACION"), eq("SALIDA"), any(), any(), any(), any(),
                captor.capture(), any(), anyString());
        assertNotNull(captor.getValue());         // movimientoRevertido no nulo
        assertEquals(500, captor.getValue().getId());
    }

    @Test
    void anulaRevierteTambienLaDevolucionDeProntoPago() {
        escenario("PAGADO", new BigDecimal("1200000"), new BigDecimal("1050000"));
        // Devolución de pronto pago vigente; el pago cerró el ordinario (saldo 0 antes -> > 0 después).
        DevolucionProntoPagoEntity devol = DevolucionProntoPagoEntity.builder()
                .id(300).credito(credito).cartera(cartera)
                .montoDevuelto(new BigDecimal("150000")).porcentaje(new BigDecimal("15.00"))
                .fecha(LocalDateTime.of(2026, 1, 20, 10, 0)).anulada(false).build();
        when(devolucionRepository.findByCredito_IdAndAnuladaFalse(100)).thenReturn(Optional.of(devol));
        when(movimientoRepository.findMovimientoDevolucion(300)).thenReturn(Optional.of(
                MovimientoCarteraEntity.builder().id(600).tipo("DEVOLUCION").cartera(cartera)
                        .devolucion(devol).monto(new BigDecimal("150000")).build()));

        AnulacionResponseDto r = service.anular(900, "corrección", admin);
        assertTrue(devol.getAnulada());
        assertEquals(0, new BigDecimal("150000").compareTo(r.devolucionRevertida()));
        // 1.050.000 + 150.000 (reingreso devolución) - 1.200.000 (pago) = 0.
        assertEquals(0, BigDecimal.ZERO.compareTo(r.saldoDisponibleCartera()));
        // El movimiento ANULACION de la devolución referencia el DEVOLUCION original.
        var captor = org.mockito.ArgumentCaptor.forClass(MovimientoCarteraEntity.class);
        org.mockito.Mockito.verify(carteraService).registrarMovimiento(
                any(), eq("ANULACION"), eq("ENTRADA"), any(), any(), any(), any(),
                captor.capture(), any(), anyString());
        assertEquals(600, captor.getValue().getId());
    }

    @Test
    void noRevierteLaDevolucionSiLaOperacionNoCerroElOrdinario() {
        // Anular un abono parcial (300.000) de un crédito cuyo ordinario NO estaba en 0:
        // saldoAntes > 0, por lo que la devolución vigente NO debe revertirse.
        escenario("ABIERTO", new BigDecimal("300000"), new BigDecimal("2000000"));
        // Una sola cuota con 300.000 abonados (saldo ordinario antes = 900.000 > 0).
        CuotaEntity parcial = CuotaEntity.builder().id(11).credito(credito).numeroCuota(1)
                .montoCuota(new BigDecimal("600000")).montoPagado(new BigDecimal("300000"))
                .fechaVencimiento(LocalDate.of(2026, 1, 16)).estado("PENDIENTE").build();
        CuotaEntity otra = CuotaEntity.builder().id(12).credito(credito).numeroCuota(2)
                .montoCuota(new BigDecimal("600000")).montoPagado(BigDecimal.ZERO)
                .fechaVencimiento(LocalDate.of(2026, 2, 1)).estado("PENDIENTE").build();
        cuotas.clear();
        cuotas.add(parcial);
        cuotas.add(otra);
        when(pagoRepository.findByOperacionPago_Id(900)).thenReturn(List.of(
                PagoEntity.builder().id(1).operacionPago(op).cuota(parcial)
                        .tipo("ORDINARIO").monto(new BigDecimal("300000")).build()));
        DevolucionProntoPagoEntity devol = DevolucionProntoPagoEntity.builder()
                .id(300).credito(credito).cartera(cartera)
                .montoDevuelto(new BigDecimal("150000")).porcentaje(new BigDecimal("15.00"))
                .anulada(false).build();
        when(devolucionRepository.findByCredito_IdAndAnuladaFalse(100)).thenReturn(Optional.of(devol));

        AnulacionResponseDto r = service.anular(900, "corrección abono", admin);
        // La devolución NO se revierte.
        org.junit.jupiter.api.Assertions.assertFalse(devol.getAnulada());
        assertEquals(0, BigDecimal.ZERO.compareTo(r.devolucionRevertida()));
        // Cartera: 2.000.000 - 300.000 = 1.700.000.
        assertEquals(0, new BigDecimal("1700000").compareTo(r.saldoDisponibleCartera()));
    }

    @Test
    void rechazaSiDejariaLaCarteraEnNegativo() {
        escenario("PAGADO", new BigDecimal("1200000"), new BigDecimal("500000"));
        ApiException ex = assertThrows(ApiException.class, () -> service.anular(900, "x", admin));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("INSUFFICIENT_BALANCE", ex.getCode());
    }

    @Test
    void rechazaSiElCreditoFueRefinanciado() {
        escenario("REFINANCIADO", new BigDecimal("1200000"), new BigDecimal("1200000"));
        ApiException ex = assertThrows(ApiException.class, () -> service.anular(900, "x", admin));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("INVALID_STATE", ex.getCode());
    }

    @Test
    void rechazaOperacionYaAnulada() {
        escenario("PAGADO", new BigDecimal("1200000"), new BigDecimal("1200000"));
        op.setAnulada(true);
        ApiException ex = assertThrows(ApiException.class, () -> service.anular(900, "x", admin));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void operacionInexistenteLanza404() {
        when(operacionPagoRepository.findById(900)).thenReturn(Optional.empty());
        ApiException ex = assertThrows(ApiException.class, () -> service.anular(900, "x", admin));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
    }
}
