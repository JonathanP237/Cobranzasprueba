package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ud.cobranzas.model.dto.ClienteMorosoDto;
import com.ud.cobranzas.model.dto.PagoDiaDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.ClienteEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.CreditoRepository;
import com.ud.cobranzas.repository.CuotaRepository;

class ReportesServiceTest {

    private final CarteraRepository carteraRepository = mock(CarteraRepository.class);
    private final CreditoRepository creditoRepository = mock(CreditoRepository.class);
    private final CuotaRepository cuotaRepository = mock(CuotaRepository.class);
    private final CarteraService carteraService = mock(CarteraService.class);
    private final MoraCalculator moraCalculator = new MoraCalculator();
    private final SaldoCredito saldoCredito = new SaldoCredito(moraCalculator);
    private final AutorizacionCartera autorizacion = new AutorizacionCartera();

    private final ReportesService service = new ReportesService(
            carteraRepository, creditoRepository, cuotaRepository, carteraService,
            saldoCredito, moraCalculator, autorizacion);

    private final CobradorEntity cob = CobradorEntity.builder().id(5).rol("COBRADOR").build();
    private final CobradorEntity admin = CobradorEntity.builder().id(1).rol("ADMIN").build();

    private CarteraEntity carteraDe(CobradorEntity dueno, int id) {
        return CarteraEntity.builder().id(id).cobrador(dueno)
                .saldoDisponible(BigDecimal.ZERO).capitalInicial(new BigDecimal("1000000")).build();
    }

    private CreditoEntity creditoVencido(CarteraEntity cartera, LocalDate fin) {
        ClienteEntity cliente = ClienteEntity.builder().id(7).cartera(cartera)
                .nombreCliente("Ana").telefonoCliente("300").direccion("Calle 1").build();
        return CreditoEntity.builder().id(100).cliente(cliente).cartera(cartera)
                .capital(new BigDecimal("1000000")).tasaInteres(new BigDecimal("20.00"))
                .totalOrdinario(new BigDecimal("1200000")).frecuenciaPago("QUINCENAL")
                .fechaInicio(LocalDate.of(2026, 1, 1)).fechaFin(fin)
                .estado("ABIERTO").moraPagada(BigDecimal.ZERO).build();
    }

    @Test
    void cobradorSoloVeSusCarteras() {
        CarteraEntity c = carteraDe(cob, 1);
        when(carteraRepository.findByCobrador_IdOrderByIdAsc(5)).thenReturn(List.of(c));
        when(creditoRepository.findByCartera_IdOrderByIdAsc(1)).thenReturn(List.of());
        service.clientesMorosos(cob, null, null);
        // Para COBRADOR nunca se consulta findAll.
        org.mockito.Mockito.verify(carteraRepository, org.mockito.Mockito.never()).findAll();
    }

    @Test
    void adminVeTodasLasCarterasYFiltraPorCobrador() {
        CarteraEntity c1 = carteraDe(cob, 1);
        CarteraEntity c2 = carteraDe(CobradorEntity.builder().id(9).rol("COBRADOR").build(), 2);
        when(carteraRepository.findAll()).thenReturn(List.of(c1, c2));
        when(creditoRepository.findByCartera_IdOrderByIdAsc(1)).thenReturn(List.of());
        service.clientesMorosos(admin, 5, null);   // filtra por cobrador 5
        org.mockito.Mockito.verify(creditoRepository).findByCartera_IdOrderByIdAsc(1);
        org.mockito.Mockito.verify(creditoRepository, org.mockito.Mockito.never())
                .findByCartera_IdOrderByIdAsc(2);
    }

    @Test
    void clientesMorososIncluyeCreditoConMora() {
        CarteraEntity c = carteraDe(cob, 1);
        CreditoEntity cr = creditoVencido(c, LocalDate.now().minusDays(10));   // mora 5%
        when(carteraRepository.findByCobrador_IdOrderByIdAsc(5)).thenReturn(List.of(c));
        when(creditoRepository.findByCartera_IdOrderByIdAsc(1)).thenReturn(List.of(cr));

        List<ClienteMorosoDto> morosos = service.clientesMorosos(cob, null, null);
        assertEquals(1, morosos.size());
        assertEquals("Ana", morosos.get(0).nombreCliente());
        assertEquals(0, new BigDecimal("50000").compareTo(morosos.get(0).moraPendiente()));
    }

    @Test
    void clientesMorososExcluyeCreditoSinMora() {
        CarteraEntity c = carteraDe(cob, 1);
        CreditoEntity cr = creditoVencido(c, LocalDate.now().plusDays(10));   // aún no vence
        when(carteraRepository.findByCobrador_IdOrderByIdAsc(5)).thenReturn(List.of(c));
        when(creditoRepository.findByCartera_IdOrderByIdAsc(1)).thenReturn(List.of(cr));
        assertEquals(0, service.clientesMorosos(cob, null, null).size());
    }

    @Test
    void pagosDiaListaCuotasQueVencenHoy() {
        CarteraEntity c = carteraDe(cob, 1);
        CreditoEntity cr = creditoVencido(c, LocalDate.now());
        CuotaEntity hoy = CuotaEntity.builder().id(11).credito(cr).numeroCuota(1)
                .montoCuota(new BigDecimal("600000")).montoPagado(BigDecimal.ZERO)
                .fechaVencimiento(LocalDate.now()).estado("PENDIENTE").build();
        CuotaEntity otra = CuotaEntity.builder().id(12).credito(cr).numeroCuota(2)
                .montoCuota(new BigDecimal("600000")).montoPagado(BigDecimal.ZERO)
                .fechaVencimiento(LocalDate.now().plusDays(5)).estado("PENDIENTE").build();
        when(carteraRepository.findByCobrador_IdOrderByIdAsc(5)).thenReturn(List.of(c));
        when(creditoRepository.findByCartera_IdOrderByIdAsc(1)).thenReturn(List.of(cr));
        when(cuotaRepository.findByCredito_IdOrderByNumeroCuotaAsc(100)).thenReturn(List.of(hoy, otra));

        List<PagoDiaDto> dia = service.pagosDia(cob, null, null);
        assertEquals(1, dia.size());
        assertEquals(11, dia.get(0).cuotaId());
        assertEquals(0, new BigDecimal("600000").compareTo(dia.get(0).saldoCuota()));
    }

    @Test
    void creditosUsaMoraCongeladaCuandoExiste() {
        CarteraEntity c = carteraDe(cob, 1);
        CreditoEntity cr = creditoVencido(c, LocalDate.now().minusDays(100));
        cr.setMontoMoraCongelado(new BigDecimal("50000"));
        cr.setMoraPagada(BigDecimal.ZERO);
        when(carteraRepository.findByCobrador_IdOrderByIdAsc(5)).thenReturn(List.of(c));
        when(creditoRepository.findByCartera_IdOrderByIdAsc(1)).thenReturn(List.of(cr));
        when(cuotaRepository.findByCredito_IdOrderByNumeroCuotaAsc(100)).thenReturn(List.of());

        var creditos = service.creditos(cob, null, null);
        assertEquals(1, creditos.size());
        // Usa la mora congelada (50.000), no la calculada por fecha (que sería mucho mayor).
        assertEquals(0, new BigDecimal("50000").compareTo(creditos.get(0).moraPendiente()));
    }
}
