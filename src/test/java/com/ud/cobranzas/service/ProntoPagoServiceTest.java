package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import org.springframework.http.HttpStatus;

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

class ProntoPagoServiceTest {

    private final CreditoRepository creditoRepository = mock(CreditoRepository.class);
    private final CarteraRepository carteraRepository = mock(CarteraRepository.class);
    private final CuotaRepository cuotaRepository = mock(CuotaRepository.class);
    private final DevolucionProntoPagoRepository devolucionRepository = mock(DevolucionProntoPagoRepository.class);
    private final PagoRepository pagoRepository = mock(PagoRepository.class);
    private final MoraCalculator moraCalculator = new MoraCalculator();
    private final SaldoCredito saldoCredito = new SaldoCredito(moraCalculator);
    private final CarteraService carteraService = mock(CarteraService.class);

    private final ProntoPagoService service = new ProntoPagoService(
            creditoRepository, carteraRepository, cuotaRepository, devolucionRepository,
            pagoRepository, saldoCredito, carteraService);

    private final CobradorEntity cob = CobradorEntity.builder().id(5).rol("COBRADOR").build();
    private CarteraEntity cartera;
    private CreditoEntity credito;

    /** Crédito totalmente pagado en lo ordinario, inicio 2026-01-01. */
    private void escenario(CobradorEntity dueno, BigDecimal saldoCartera) {
        cartera = CarteraEntity.builder().id(1).cobrador(dueno)
                .saldoDisponible(saldoCartera).capitalInicial(new BigDecimal("1000000")).build();
        credito = CreditoEntity.builder().id(100).cartera(cartera)
                .capital(new BigDecimal("1000000")).tasaInteres(new BigDecimal("20.00"))
                .totalOrdinario(new BigDecimal("1200000")).frecuenciaPago("QUINCENAL")
                .fechaInicio(LocalDate.of(2026, 1, 1)).fechaFin(LocalDate.of(2026, 2, 1))
                .estado("ABIERTO").moraPagada(BigDecimal.ZERO).build();
        List<CuotaEntity> cuotas = new ArrayList<>(List.of(
                CuotaEntity.builder().id(11).credito(credito).numeroCuota(1)
                        .montoCuota(new BigDecimal("600000")).montoPagado(new BigDecimal("600000"))
                        .fechaVencimiento(LocalDate.of(2026, 1, 16)).estado("PAGADA").build(),
                CuotaEntity.builder().id(12).credito(credito).numeroCuota(2)
                        .montoCuota(new BigDecimal("600000")).montoPagado(new BigDecimal("600000"))
                        .fechaVencimiento(LocalDate.of(2026, 2, 1)).estado("PAGADA").build()));

        when(creditoRepository.findById(100)).thenReturn(Optional.of(credito));
        when(creditoRepository.findByIdForUpdate(100)).thenReturn(Optional.of(credito));
        when(carteraRepository.findByIdForUpdate(1)).thenReturn(Optional.of(cartera));
        when(cuotaRepository.findByCreditoIdForUpdate(100)).thenReturn(cuotas);
        when(devolucionRepository.findByCredito_IdAndAnuladaFalse(100)).thenReturn(Optional.empty());
        when(carteraRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(devolucionRepository.save(any())).thenAnswer(i -> {
            DevolucionProntoPagoEntity d = i.getArgument(0); d.setId(300); return d; });
        when(carteraService.registrarMovimiento(any(), anyString(), anyString(), any(),
                any(), any(), any(), any(), any(), anyString())).thenReturn(null);
    }

    @Test
    void devuelve15PorCientoAntesDelDia7() {
        escenario(cob, new BigDecimal("2000000"));
        when(pagoRepository.ultimaFechaPagoOrdinario(100))
                .thenReturn(LocalDateTime.of(2026, 1, 6, 10, 0));   // día 5 desde inicio
        DevolucionResponseDto r = service.aplicar(100, cob);
        assertEquals(0, new BigDecimal("150000").compareTo(r.montoDevuelto()));   // 15% de 1.000.000
        assertEquals(0, new BigDecimal("15.00").compareTo(r.porcentaje()));
        assertEquals(0, new BigDecimal("1850000").compareTo(cartera.getSaldoDisponible()));
    }

    @Test
    void devuelve10PorCientoEntreDia8y14() {
        escenario(cob, new BigDecimal("2000000"));
        when(pagoRepository.ultimaFechaPagoOrdinario(100))
                .thenReturn(LocalDateTime.of(2026, 1, 13, 10, 0));   // día 12 desde inicio
        DevolucionResponseDto r = service.aplicar(100, cob);
        assertEquals(0, new BigDecimal("100000").compareTo(r.montoDevuelto()));   // 10%
        assertEquals(0, new BigDecimal("10.00").compareTo(r.porcentaje()));
    }

    @Test
    void despuesDia14Lanza409() {
        escenario(cob, new BigDecimal("2000000"));
        when(pagoRepository.ultimaFechaPagoOrdinario(100))
                .thenReturn(LocalDateTime.of(2026, 1, 20, 10, 0));   // día 19
        ApiException ex = assertThrows(ApiException.class, () -> service.aplicar(100, cob));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("INVALID_STATE", ex.getCode());
    }

    @Test
    void saldoCarteraInsuficienteLanza409() {
        escenario(cob, new BigDecimal("100000"));   // menos que los 150.000 a devolver
        when(pagoRepository.ultimaFechaPagoOrdinario(100))
                .thenReturn(LocalDateTime.of(2026, 1, 6, 10, 0));
        ApiException ex = assertThrows(ApiException.class, () -> service.aplicar(100, cob));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("INSUFFICIENT_BALANCE", ex.getCode());
    }

    @Test
    void saldoOrdinarioNoCeroLanza409() {
        escenario(cob, new BigDecimal("2000000"));
        // Dejar una cuota con saldo ordinario pendiente.
        when(cuotaRepository.findByCreditoIdForUpdate(100)).thenReturn(List.of(
                CuotaEntity.builder().id(11).credito(credito).numeroCuota(1)
                        .montoCuota(new BigDecimal("600000")).montoPagado(BigDecimal.ZERO)
                        .fechaVencimiento(LocalDate.of(2026, 1, 16)).estado("PENDIENTE").build()));
        ApiException ex = assertThrows(ApiException.class, () -> service.aplicar(100, cob));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void devolucionVigenteLanza409() {
        escenario(cob, new BigDecimal("2000000"));
        when(devolucionRepository.findByCredito_IdAndAnuladaFalse(100))
                .thenReturn(Optional.of(DevolucionProntoPagoEntity.builder().id(1).anulada(false).build()));
        ApiException ex = assertThrows(ApiException.class, () -> service.aplicar(100, cob));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void carteraAjenaLanza403() {
        CobradorEntity otro = CobradorEntity.builder().id(99).rol("COBRADOR").build();
        escenario(otro, new BigDecimal("2000000"));
        ApiException ex = assertThrows(ApiException.class, () -> service.aplicar(100, cob));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }
}
