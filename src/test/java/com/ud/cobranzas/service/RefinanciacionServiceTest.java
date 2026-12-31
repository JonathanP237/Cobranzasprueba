package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import org.springframework.http.HttpStatus;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.CreditoResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.ClienteEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.CreditoRepository;
import com.ud.cobranzas.repository.CuotaRepository;

class RefinanciacionServiceTest {

    private final CreditoRepository creditoRepository = mock(CreditoRepository.class);
    private final CarteraRepository carteraRepository = mock(CarteraRepository.class);
    private final CuotaRepository cuotaRepository = mock(CuotaRepository.class);
    private final CronogramaCuotas cronograma = new CronogramaCuotas();
    private final MoraCalculator moraCalculator = new MoraCalculator();
    private final SaldoCredito saldoCredito = new SaldoCredito(moraCalculator);
    private final AutorizacionCartera autorizacion = new AutorizacionCartera();

    private final RefinanciacionService service = new RefinanciacionService(
            creditoRepository, carteraRepository, cuotaRepository, cronograma, saldoCredito, autorizacion);

    private final CobradorEntity cob = CobradorEntity.builder().id(5).rol("COBRADOR").build();
    private CarteraEntity cartera;
    private CreditoEntity origen;
    private List<CuotaEntity> cuotas;

    /** Crédito vencido con saldo ordinario pendiente de 1.200.000 (nada pagado). */
    private void escenario(CobradorEntity dueno, LocalDate fechaFin, BigDecimal pagadoCuota1) {
        cartera = CarteraEntity.builder().id(1).cobrador(dueno)
                .saldoDisponible(new BigDecimal("500000")).capitalInicial(new BigDecimal("1000000")).build();
        ClienteEntity cliente = ClienteEntity.builder().id(7).cartera(cartera).nombreCliente("x").build();
        origen = CreditoEntity.builder().id(100).cliente(cliente).cartera(cartera)
                .capital(new BigDecimal("1000000")).tasaInteres(new BigDecimal("20.00"))
                .totalOrdinario(new BigDecimal("1200000")).frecuenciaPago("QUINCENAL")
                .fechaInicio(LocalDate.of(2026, 1, 1)).fechaFin(fechaFin)
                .estado("ABIERTO").moraPagada(BigDecimal.ZERO).build();
        cuotas = new ArrayList<>(List.of(
                CuotaEntity.builder().id(11).credito(origen).numeroCuota(1)
                        .montoCuota(new BigDecimal("600000")).montoPagado(pagadoCuota1)
                        .fechaVencimiento(LocalDate.of(2026, 1, 16)).estado("PENDIENTE").build(),
                CuotaEntity.builder().id(12).credito(origen).numeroCuota(2)
                        .montoCuota(new BigDecimal("600000")).montoPagado(BigDecimal.ZERO)
                        .fechaVencimiento(fechaFin).estado("PENDIENTE").build()));

        when(creditoRepository.findById(100)).thenReturn(Optional.of(origen));
        when(creditoRepository.findByIdForUpdate(100)).thenReturn(Optional.of(origen));
        when(carteraRepository.findByIdForUpdate(1)).thenReturn(Optional.of(cartera));
        when(cuotaRepository.findByCreditoIdForUpdate(100)).thenReturn(cuotas);
        when(cuotaRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));
        when(creditoRepository.save(any())).thenAnswer(i -> {
            CreditoEntity c = i.getArgument(0);
            if (c.getId() == null) c.setId(200);
            return c;
        });
    }

    @Test
    void refinanciaSobreSaldoOrdinarioConCondonacionDeMora() {
        // Vencido hace 10 días: habría mora, pero se condona. Nada pagado -> saldo 1.200.000.
        escenario(cob, LocalDate.now().minusDays(10), BigDecimal.ZERO);
        CreditoResponseDto nuevo = service.refinanciar(100, "QUINCENAL", cob);

        // Nuevo total = 1.200.000 * 1.20 = 1.440.000.
        assertEquals(0, new BigDecimal("1200000").compareTo(nuevo.capital()));
        assertEquals(0, new BigDecimal("1440000").compareTo(nuevo.totalOrdinario()));
        assertEquals(0, BigDecimal.ZERO.compareTo(nuevo.moraPendiente()));   // condonada
        assertEquals("ABIERTO", nuevo.estado());
        assertEquals("REFINANCIADO", origen.getEstado());
        // fecha inicio del nuevo = fecha fin del original.
        assertEquals(origen.getFechaFin(), nuevo.fechaInicio());
        // No se descontó saldo disponible (no hay desembolso).
        assertEquals(0, new BigDecimal("500000").compareTo(cartera.getSaldoDisponible()));
    }

    @Test
    void refinanciaSobreSaldoParcialRestante() {
        // Cuota 1 pagada completa (600.000): saldo ordinario = 600.000.
        escenario(cob, LocalDate.now().minusDays(10), new BigDecimal("600000"));
        CreditoResponseDto nuevo = service.refinanciar(100, "QUINCENAL", cob);
        assertEquals(0, new BigDecimal("600000").compareTo(nuevo.capital()));
        assertEquals(0, new BigDecimal("720000").compareTo(nuevo.totalOrdinario()));  // 600.000 * 1.20
    }

    @Test
    void creditoNoVencidoLanza409() {
        escenario(cob, LocalDate.now().plusDays(5), BigDecimal.ZERO);
        ApiException ex = assertThrows(ApiException.class, () -> service.refinanciar(100, "QUINCENAL", cob));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("INVALID_STATE", ex.getCode());
    }

    @Test
    void sinSaldoOrdinarioLanza409() {
        escenario(cob, LocalDate.now().minusDays(10), new BigDecimal("600000"));
        cuotas.get(1).setMontoPagado(new BigDecimal("600000"));   // todo pagado
        ApiException ex = assertThrows(ApiException.class, () -> service.refinanciar(100, "QUINCENAL", cob));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void carteraAjenaLanza403() {
        CobradorEntity otro = CobradorEntity.builder().id(99).rol("COBRADOR").build();
        escenario(otro, LocalDate.now().minusDays(10), BigDecimal.ZERO);
        ApiException ex = assertThrows(ApiException.class, () -> service.refinanciar(100, "QUINCENAL", cob));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }

    @Test
    void creditoInexistenteLanza404() {
        when(creditoRepository.findById(100)).thenReturn(Optional.empty());
        ApiException ex = assertThrows(ApiException.class, () -> service.refinanciar(100, "QUINCENAL", cob));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatus());
    }
}
