package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ud.cobranzas.model.dto.CarteraResponseDto;
import com.ud.cobranzas.model.dto.ClienteMorosoDto;
import com.ud.cobranzas.model.dto.CreditoResponseDto;
import com.ud.cobranzas.model.dto.MovimientoResponseDto;
import com.ud.cobranzas.model.dto.PagoDiaDto;
import com.ud.cobranzas.model.dto.ReasignacionResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.CreditoRepository;
import com.ud.cobranzas.repository.CuotaRepository;

import lombok.RequiredArgsConstructor;

/**
 * Reportes por cartera (functional-requirements.md §13). El rol determina el alcance:
 * COBRADOR ve sus carteras; ADMIN todas (con filtros opcionales por cobrador/cartera).
 */
@Service
@RequiredArgsConstructor
public class ReportesService {

    private final CarteraRepository carteraRepository;
    private final CreditoRepository creditoRepository;
    private final CuotaRepository cuotaRepository;
    private final CarteraService carteraService;
    private final SaldoCredito saldoCredito;
    private final MoraCalculator moraCalculator;
    private final AutorizacionCartera autorizacion;

    /** Carteras visibles según rol y filtros opcionales. */
    private List<CarteraEntity> carterasVisibles(CobradorEntity usuario, Integer cobradorIdFiltro, Integer carteraIdFiltro) {
        List<CarteraEntity> todas;
        if (autorizacion.esAdmin(usuario)) {
            todas = carteraRepository.findAll();
            if (cobradorIdFiltro != null) {
                todas = todas.stream().filter(c -> c.getCobrador().getId().equals(cobradorIdFiltro)).toList();
            }
        } else {
            todas = carteraRepository.findByCobrador_IdOrderByIdAsc(usuario.getId());
        }
        if (carteraIdFiltro != null) {
            todas = todas.stream().filter(c -> c.getId().equals(carteraIdFiltro)).toList();
        }
        return todas;
    }

    @Transactional(readOnly = true)
    public List<CarteraResponseDto> estadoCarteras(CobradorEntity usuario, Integer cobradorId, Integer carteraId) {
        return carterasVisibles(usuario, cobradorId, carteraId).stream()
                .map(c -> carteraService.resumen(c.getId(), usuario))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CreditoResponseDto> creditos(CobradorEntity usuario, Integer cobradorId, Integer carteraId) {
        LocalDate hoy = LocalDate.now();
        List<CreditoResponseDto> out = new ArrayList<>();
        for (CarteraEntity c : carterasVisibles(usuario, cobradorId, carteraId)) {
            for (CreditoEntity cr : creditoRepository.findByCartera_IdOrderByIdAsc(c.getId())) {
                out.add(toCreditoDto(cr, cuotaRepository.findByCredito_IdOrderByNumeroCuotaAsc(cr.getId()), hoy));
            }
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<ClienteMorosoDto> clientesMorosos(CobradorEntity usuario, Integer cobradorId, Integer carteraId) {
        LocalDate hoy = LocalDate.now();
        List<ClienteMorosoDto> out = new ArrayList<>();
        for (CarteraEntity c : carterasVisibles(usuario, cobradorId, carteraId)) {
            for (CreditoEntity cr : creditoRepository.findByCartera_IdOrderByIdAsc(c.getId())) {
                if (!"ABIERTO".equals(cr.getEstado())) {
                    continue;
                }
                BigDecimal mora = moraPendiente(cr, hoy);
                if (mora.signum() > 0) {
                    out.add(new ClienteMorosoDto(cr.getCliente().getId(), cr.getCliente().getNombreCliente(),
                            cr.getCliente().getTelefonoCliente(), cr.getCliente().getDireccion(),
                            c.getId(), cr.getId(), mora));
                }
            }
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<PagoDiaDto> pagosDia(CobradorEntity usuario, Integer cobradorId, Integer carteraId) {
        LocalDate hoy = LocalDate.now();
        List<PagoDiaDto> out = new ArrayList<>();
        for (CarteraEntity c : carterasVisibles(usuario, cobradorId, carteraId)) {
            for (CreditoEntity cr : creditoRepository.findByCartera_IdOrderByIdAsc(c.getId())) {
                if (!"ABIERTO".equals(cr.getEstado())) {
                    continue;
                }
                for (CuotaEntity cu : cuotaRepository.findByCredito_IdOrderByNumeroCuotaAsc(cr.getId())) {
                    if ("PENDIENTE".equals(cu.getEstado()) && cu.getFechaVencimiento().isEqual(hoy)) {
                        out.add(new PagoDiaDto(cu.getId(), cr.getId(), c.getId(),
                                cr.getCliente().getNombreCliente(), cr.getCliente().getTelefonoCliente(),
                                cr.getCliente().getDireccion(), cu.getNumeroCuota(),
                                cu.getMontoCuota().subtract(cu.getMontoPagado()), cu.getFechaVencimiento()));
                    }
                }
            }
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<MovimientoResponseDto> movimientos(CobradorEntity usuario, Integer cobradorId, Integer carteraId) {
        List<MovimientoResponseDto> out = new ArrayList<>();
        for (CarteraEntity c : carterasVisibles(usuario, cobradorId, carteraId)) {
            out.addAll(carteraService.movimientos(c.getId(), usuario));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<ReasignacionResponseDto> reasignaciones(CobradorEntity usuario, Integer cobradorId, Integer carteraId) {
        List<ReasignacionResponseDto> out = new ArrayList<>();
        for (CarteraEntity c : carterasVisibles(usuario, cobradorId, carteraId)) {
            out.addAll(carteraService.historialReasignaciones(c.getId(), usuario));
        }
        return out;
    }

    private BigDecimal moraPendiente(CreditoEntity cr, LocalDate hoy) {
        if (cr.getMontoMoraCongelado() != null) {
            return cr.getMontoMoraCongelado().subtract(cr.getMoraPagada()).max(BigDecimal.ZERO);
        }
        return moraCalculator.montoMoraA(cr.getCapital(), cr.getFechaFin(), hoy);
    }

    private CreditoResponseDto toCreditoDto(CreditoEntity cr, List<CuotaEntity> cuotas, LocalDate hoy) {
        BigDecimal saldoOrd = saldoCredito.saldoOrdinario(cr, cuotas);
        BigDecimal mora = moraPendiente(cr, hoy);
        var cuotasDto = cuotas.stream()
                .map(cu -> new com.ud.cobranzas.model.dto.CuotaResponseDto(
                        cu.getId(), cu.getNumeroCuota(), cu.getMontoCuota(), cu.getMontoPagado(),
                        cu.getMontoCuota().subtract(cu.getMontoPagado()).max(BigDecimal.ZERO),
                        cu.getFechaVencimiento(), cu.getEstado()))
                .toList();
        return new CreditoResponseDto(cr.getId(), cr.getCliente().getId(), cr.getCartera().getId(),
                cr.getCapital(), cr.getTasaInteres(), cr.getTotalOrdinario(), cr.getFrecuenciaPago(),
                cr.getFechaInicio(), cr.getFechaFin(), cr.getEstado(), saldoOrd, mora, saldoOrd.add(mora), cuotasDto);
    }
}
