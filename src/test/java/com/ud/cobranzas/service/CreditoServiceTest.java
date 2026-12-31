package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import org.springframework.http.HttpStatus;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.CreditoRequestDto;
import com.ud.cobranzas.model.dto.CreditoResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.ClienteEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.ClienteRepository;
import com.ud.cobranzas.repository.CreditoRepository;
import com.ud.cobranzas.repository.CuotaRepository;

class CreditoServiceTest {

    private final CreditoRepository creditoRepository = mock(CreditoRepository.class);
    private final ClienteRepository clienteRepository = mock(ClienteRepository.class);
    private final CarteraRepository carteraRepository = mock(CarteraRepository.class);
    private final CuotaRepository cuotaRepository = mock(CuotaRepository.class);
    private final CarteraService carteraService = mock(CarteraService.class);
    private final CronogramaCuotas cronograma = new CronogramaCuotas();
    private final SaldoCredito saldoCredito = new SaldoCredito(new MoraCalculator());
    private final AutorizacionCartera autorizacion = new AutorizacionCartera();

    private final CreditoService service = new CreditoService(
            creditoRepository, clienteRepository, carteraRepository, cuotaRepository,
            cronograma, saldoCredito, carteraService, autorizacion);

    private CobradorEntity cobrador(int id) {
        return CobradorEntity.builder().id(id).rol("COBRADOR").nombreCobrador("c").build();
    }

    private void escenario(CobradorEntity dueno, String saldo) {
        CarteraEntity cartera = CarteraEntity.builder().id(1).cobrador(dueno)
                .saldoDisponible(new BigDecimal(saldo)).capitalInicial(new BigDecimal(saldo)).build();
        ClienteEntity cliente = ClienteEntity.builder().id(2).cartera(cartera).nombreCliente("x").build();
        when(clienteRepository.findById(2)).thenReturn(Optional.of(cliente));
        when(carteraRepository.findByIdForUpdate(1)).thenReturn(Optional.of(cartera));
        when(creditoRepository.save(any())).thenAnswer(i -> { CreditoEntity c = i.getArgument(0); c.setId(100); return c; });
        when(cuotaRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));
    }

    private CreditoRequestDto req(String capital, String frecuencia, LocalDate inicio) {
        return new CreditoRequestDto(2, new BigDecimal(capital), frecuencia, inicio);
    }

    @Test
    void creaCon20PorcientoYCuotasQuincenales() {
        escenario(cobrador(5), "2000000");
        CreditoResponseDto dto = service.crear(req("1000000", "QUINCENAL", LocalDate.of(2026, 1, 1)), cobrador(5));

        assertEquals(0, new BigDecimal("1200000").compareTo(dto.totalOrdinario()));  // 20%
        assertEquals(2, dto.cuotas().size());
        assertEquals(0, new BigDecimal("600000").compareTo(dto.cuotas().get(0).montoCuota()));
    }

    @Test
    void diariaGenera24CuotasSinDomingos() {
        escenario(cobrador(5), "5000000");
        // total 1.200.000 / 24 = 50.000 exacto
        CreditoResponseDto dto = service.crear(req("1000000", "DIARIA", LocalDate.of(2026, 1, 1)), cobrador(5));

        assertEquals(24, dto.cuotas().size());
        boolean hayDomingo = dto.cuotas().stream()
                .anyMatch(c -> c.fechaVencimiento().getDayOfWeek() == DayOfWeek.SUNDAY);
        assertTrue(!hayDomingo, "ninguna cuota diaria debe caer en domingo");
        assertEquals(0, new BigDecimal("50000").compareTo(dto.cuotas().get(0).montoCuota()));
    }

    @Test
    void frecuenciaSemanalGenera4Cuotas() {
        escenario(cobrador(5), "5000000");
        assertEquals(4, service.crear(req("1000000", "SEMANAL", LocalDate.of(2026, 1, 1)), cobrador(5)).cuotas().size());
    }

    @Test
    void frecuenciaMensualGenera1Cuota() {
        escenario(cobrador(5), "5000000");
        assertEquals(1, service.crear(req("1000000", "MENSUAL", LocalDate.of(2026, 1, 1)), cobrador(5)).cuotas().size());
    }

    @Test
    void descuentaSoloElCapitalDelSaldo() {
        CarteraEntity cartera = CarteraEntity.builder().id(1).cobrador(cobrador(5))
                .saldoDisponible(new BigDecimal("1000000")).capitalInicial(new BigDecimal("1000000")).build();
        ClienteEntity cliente = ClienteEntity.builder().id(2).cartera(cartera).nombreCliente("x").build();
        when(clienteRepository.findById(2)).thenReturn(Optional.of(cliente));
        when(carteraRepository.findByIdForUpdate(1)).thenReturn(Optional.of(cartera));
        when(creditoRepository.save(any())).thenAnswer(i -> { CreditoEntity c = i.getArgument(0); c.setId(100); return c; });
        when(cuotaRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));

        service.crear(req("1000000", "QUINCENAL", LocalDate.of(2026, 1, 1)), cobrador(5));

        // Descontó 1.000.000 (capital), no 1.200.000.
        assertEquals(0, BigDecimal.ZERO.compareTo(cartera.getSaldoDisponible()));
    }

    @Test
    void saldoInsuficienteLanza409() {
        escenario(cobrador(5), "500000");
        ApiException ex = assertThrows(ApiException.class,
                () -> service.crear(req("1000000", "QUINCENAL", LocalDate.of(2026, 1, 1)), cobrador(5)));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("INSUFFICIENT_BALANCE", ex.getCode());
    }

    @Test
    void totalNoDivisibleLanza400() {
        escenario(cobrador(5), "5000000");
        // 1.000.001 * 1.20 = 1.200.001,20 -> no entero ni divisible: el capital no entero
        // Usamos un capital cuyo total no divide entre 24: 1.000.010*1.2=1.200.012 /24=50000.5
        assertThrows(IllegalArgumentException.class,
                () -> service.crear(req("1000010", "DIARIA", LocalDate.of(2026, 1, 1)), cobrador(5)));
    }

    @Test
    void cobradorEnCarteraAjenaLanza403() {
        escenario(cobrador(5), "5000000");
        ApiException ex = assertThrows(ApiException.class,
                () -> service.crear(req("1000000", "QUINCENAL", LocalDate.of(2026, 1, 1)), cobrador(99)));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }
}
