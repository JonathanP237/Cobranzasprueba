package com.ud.cobranzas.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.CarteraRequestDto;
import com.ud.cobranzas.model.dto.MovimientoRequestDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.repository.CarteraReasignacionRepository;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.CobradorRepository;
import com.ud.cobranzas.repository.MovimientoCarteraRepository;

class CarteraServiceTest {

    private final CarteraRepository carteraRepository = mock(CarteraRepository.class);
    private final CobradorRepository cobradorRepository = mock(CobradorRepository.class);
    private final CarteraReasignacionRepository reasignacionRepository = mock(CarteraReasignacionRepository.class);
    private final MovimientoCarteraRepository movimientoRepository = mock(MovimientoCarteraRepository.class);
    private final AutorizacionCartera autorizacion = new AutorizacionCartera();
    private final CarteraService service = new CarteraService(
            carteraRepository, cobradorRepository, reasignacionRepository, movimientoRepository, autorizacion);

    private CobradorEntity admin() {
        return CobradorEntity.builder().id(1).rol("ADMIN").nombreCobrador("Admin").build();
    }

    private CobradorEntity cobrador(int id) {
        return CobradorEntity.builder().id(id).rol("COBRADOR").nombreCobrador("Cob" + id).build();
    }

    private CarteraEntity cartera(int id, CobradorEntity dueno, String saldo) {
        return CarteraEntity.builder().id(id).cobrador(dueno).nombre("C" + id)
                .capitalInicial(new BigDecimal("1000000")).saldoDisponible(new BigDecimal(saldo)).build();
    }

    @Test
    void crearRegistraHistorialInicial() {
        CobradorEntity cob = cobrador(5);
        when(cobradorRepository.findById(5)).thenReturn(Optional.of(cob));
        when(carteraRepository.save(any())).thenAnswer(i -> { CarteraEntity c = i.getArgument(0); c.setId(10); return c; });
        when(movimientoRepository.totalDesembolsado(10)).thenReturn(BigDecimal.ZERO);
        when(movimientoRepository.totalRecaudado(10)).thenReturn(BigDecimal.ZERO);

        var dto = service.crear(new CarteraRequestDto("Cartera A", 5, new BigDecimal("1000000")), admin());

        assertEquals(10, dto.id());
        assertEquals(0, new BigDecimal("1000000").compareTo(dto.saldoDisponible()));
        org.mockito.Mockito.verify(reasignacionRepository).save(any());
    }

    @Test
    void reasignarGuardaHistorialConAnteriorYNuevo() {
        CobradorEntity anterior = cobrador(5);
        CobradorEntity nuevo = cobrador(6);
        CarteraEntity c = cartera(10, anterior, "500000");
        when(carteraRepository.findByIdForUpdate(10)).thenReturn(Optional.of(c));
        when(cobradorRepository.findById(6)).thenReturn(Optional.of(nuevo));
        when(reasignacionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        var r = service.reasignar(10, 6, admin());

        assertEquals(5, r.cobradorAnteriorId());
        assertEquals(6, r.cobradorNuevoId());
        assertEquals(6, c.getCobrador().getId());
    }

    @Test
    void aporteAumentaSaldo() {
        CarteraEntity c = cartera(10, cobrador(5), "500000");
        when(carteraRepository.findByIdForUpdate(10)).thenReturn(Optional.of(c));
        when(movimientoRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        service.registrarAporte(10, new MovimientoRequestDto(new BigDecimal("200000"), "capital"), admin());

        assertEquals(0, new BigDecimal("700000").compareTo(c.getSaldoDisponible()));
    }

    @Test
    void retiroSuperiorAlSaldoLanza409() {
        CarteraEntity c = cartera(10, cobrador(5), "100000");
        when(carteraRepository.findByIdForUpdate(10)).thenReturn(Optional.of(c));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.registrarRetiro(10, new MovimientoRequestDto(new BigDecimal("200000"), null), admin()));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("INSUFFICIENT_BALANCE", ex.getCode());
    }

    @Test
    void cobradorNoAccedeACarteraAjena403() {
        CarteraEntity c = cartera(10, cobrador(5), "100000");
        when(carteraRepository.findById(10)).thenReturn(Optional.of(c));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.resumen(10, cobrador(99)));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
        assertEquals("FORBIDDEN", ex.getCode());
    }
}
