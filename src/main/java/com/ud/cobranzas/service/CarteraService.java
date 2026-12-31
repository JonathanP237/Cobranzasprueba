package com.ud.cobranzas.service;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.CarteraRequestDto;
import com.ud.cobranzas.model.dto.CarteraResponseDto;
import com.ud.cobranzas.model.dto.MovimientoRequestDto;
import com.ud.cobranzas.model.dto.MovimientoResponseDto;
import com.ud.cobranzas.model.dto.ReasignacionResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.CarteraReasignacionEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.MovimientoCarteraEntity;
import com.ud.cobranzas.repository.CarteraReasignacionRepository;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.CobradorRepository;
import com.ud.cobranzas.repository.MovimientoCarteraRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CarteraService {

    private final CarteraRepository carteraRepository;
    private final CobradorRepository cobradorRepository;
    private final CarteraReasignacionRepository reasignacionRepository;
    private final MovimientoCarteraRepository movimientoRepository;
    private final AutorizacionCartera autorizacion;

    // ---------- ADMIN ----------

    @Transactional
    public CarteraResponseDto crear(CarteraRequestDto req, CobradorEntity admin) {
        if (!esEnteroNoNegativo(req.capitalInicial())) {
            throw new IllegalArgumentException("El capital inicial debe ser un entero en pesos (sin decimales).");
        }
        CobradorEntity cobrador = cobradorRepository.findById(req.cobradorId())
                .orElseThrow(() -> ApiException.notFound("COBRADOR_NOT_FOUND", "Cobrador no encontrado."));

        CarteraEntity cartera = carteraRepository.save(CarteraEntity.builder()
                .cobrador(cobrador)
                .nombre(req.nombre())
                .capitalInicial(req.capitalInicial())
                .saldoDisponible(req.capitalInicial())
                .build());

        // Registro inicial en el historial de reasignaciones.
        reasignacionRepository.save(CarteraReasignacionEntity.builder()
                .cartera(cartera)
                .cobradorAnterior(null)
                .cobradorNuevo(cobrador)
                .admin(admin)
                .build());

        return toResumen(cartera);
    }

    @Transactional
    public ReasignacionResponseDto reasignar(Integer carteraId, Integer nuevoCobradorId, CobradorEntity admin) {
        CarteraEntity cartera = carteraRepository.findByIdForUpdate(carteraId)
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));
        CobradorEntity nuevo = cobradorRepository.findById(nuevoCobradorId)
                .orElseThrow(() -> ApiException.notFound("COBRADOR_NOT_FOUND", "Cobrador no encontrado."));

        CobradorEntity anterior = cartera.getCobrador();
        cartera.setCobrador(nuevo);
        carteraRepository.save(cartera);

        CarteraReasignacionEntity r = reasignacionRepository.save(CarteraReasignacionEntity.builder()
                .cartera(cartera)
                .cobradorAnterior(anterior)
                .cobradorNuevo(nuevo)
                .admin(admin)
                .build());

        return new ReasignacionResponseDto(r.getId(), cartera.getId(),
                anterior != null ? anterior.getId() : null, nuevo.getId(), admin.getId(), r.getFechaReasignacion());
    }

    @Transactional
    public MovimientoResponseDto registrarAporte(Integer carteraId, MovimientoRequestDto req, CobradorEntity admin) {
        if (!esEnteroPositivo(req.monto())) {
            throw new IllegalArgumentException("El monto debe ser un entero positivo en pesos.");
        }
        CarteraEntity cartera = carteraRepository.findByIdForUpdate(carteraId)
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));
        cartera.setSaldoDisponible(cartera.getSaldoDisponible().add(req.monto()));
        carteraRepository.save(cartera);
        MovimientoCarteraEntity m = registrarMovimiento(cartera, "APORTE", "ENTRADA", req.monto(),
                null, null, admin, req.descripcion() != null ? req.descripcion() : "Aporte de capital");
        return toMovimientoDto(m);
    }

    @Transactional
    public MovimientoResponseDto registrarRetiro(Integer carteraId, MovimientoRequestDto req, CobradorEntity admin) {
        if (!esEnteroPositivo(req.monto())) {
            throw new IllegalArgumentException("El monto debe ser un entero positivo en pesos.");
        }
        CarteraEntity cartera = carteraRepository.findByIdForUpdate(carteraId)
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));
        if (cartera.getSaldoDisponible().compareTo(req.monto()) < 0) {
            throw ApiException.conflict("INSUFFICIENT_BALANCE",
                    "El retiro supera el saldo disponible de la cartera.");
        }
        cartera.setSaldoDisponible(cartera.getSaldoDisponible().subtract(req.monto()));
        carteraRepository.save(cartera);
        MovimientoCarteraEntity m = registrarMovimiento(cartera, "RETIRO", "SALIDA", req.monto(),
                null, null, admin, req.descripcion() != null ? req.descripcion() : "Retiro administrativo");
        return toMovimientoDto(m);
    }

    @Transactional(readOnly = true)
    public List<CarteraResponseDto> listarTodas() {
        return carteraRepository.findAll().stream().map(this::toResumen).toList();
    }

    @Transactional(readOnly = true)
    public List<ReasignacionResponseDto> historialReasignaciones(Integer carteraId, CobradorEntity usuario) {
        CarteraEntity cartera = carteraRepository.findById(carteraId)
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));
        autorizacion.exigirAccesoCartera(usuario, cartera);
        return reasignacionRepository.findByCartera_IdOrderByFechaReasignacionAscIdAsc(carteraId).stream()
                .map(r -> new ReasignacionResponseDto(r.getId(), carteraId,
                        r.getCobradorAnterior() != null ? r.getCobradorAnterior().getId() : null,
                        r.getCobradorNuevo().getId(), r.getAdmin().getId(), r.getFechaReasignacion()))
                .toList();
    }

    // ---------- COBRADOR / común ----------

    @Transactional(readOnly = true)
    public List<CarteraResponseDto> listarPropias(CobradorEntity cobrador) {
        return carteraRepository.findByCobrador_IdOrderByIdAsc(cobrador.getId())
                .stream().map(this::toResumen).toList();
    }

    @Transactional(readOnly = true)
    public CarteraResponseDto resumen(Integer carteraId, CobradorEntity usuario) {
        CarteraEntity cartera = carteraRepository.findById(carteraId)
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));
        autorizacion.exigirAccesoCartera(usuario, cartera);
        return toResumen(cartera);
    }

    @Transactional(readOnly = true)
    public List<MovimientoResponseDto> movimientos(Integer carteraId, CobradorEntity usuario) {
        CarteraEntity cartera = carteraRepository.findById(carteraId)
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));
        autorizacion.exigirAccesoCartera(usuario, cartera);
        return movimientoRepository.findByCartera_IdOrderByFechaAscIdAsc(carteraId)
                .stream().map(this::toMovimientoDto).toList();
    }

    // ---------- helpers reutilizables por otros servicios ----------

    /** Crea y persiste un movimiento de cartera (libro inmutable). */
    public MovimientoCarteraEntity registrarMovimiento(
            CarteraEntity cartera, String tipo, String direccion, BigDecimal monto,
            com.ud.cobranzas.model.entity.CreditoEntity credito,
            com.ud.cobranzas.model.entity.OperacionPagoEntity operacion,
            CobradorEntity creadoPor, String descripcion) {
        return registrarMovimiento(cartera, tipo, direccion, monto, credito, operacion,
                null, null, creadoPor, descripcion);
    }

    /** Variante completa: permite enlazar devolución y movimiento revertido (ANULACION). */
    public MovimientoCarteraEntity registrarMovimiento(
            CarteraEntity cartera, String tipo, String direccion, BigDecimal monto,
            com.ud.cobranzas.model.entity.CreditoEntity credito,
            com.ud.cobranzas.model.entity.OperacionPagoEntity operacion,
            com.ud.cobranzas.model.entity.DevolucionProntoPagoEntity devolucion,
            MovimientoCarteraEntity movimientoRevertido,
            CobradorEntity creadoPor, String descripcion) {
        return movimientoRepository.save(MovimientoCarteraEntity.builder()
                .cartera(cartera)
                .tipo(tipo)
                .direccion(direccion)
                .monto(monto)
                .credito(credito)
                .operacionPago(operacion)
                .devolucion(devolucion)
                .movimientoRevertido(movimientoRevertido)
                .creadoPor(creadoPor)
                .descripcion(descripcion)
                .build());
    }

    private boolean esEnteroPositivo(BigDecimal v) {
        return v != null && v.signum() > 0 && v.stripTrailingZeros().scale() <= 0;
    }

    private boolean esEnteroNoNegativo(BigDecimal v) {
        return v != null && v.signum() >= 0 && v.stripTrailingZeros().scale() <= 0;
    }

    private CarteraResponseDto toResumen(CarteraEntity c) {
        BigDecimal colocado = movimientoRepository.totalDesembolsado(c.getId());
        BigDecimal recuperado = movimientoRepository.totalRecaudado(c.getId());
        return new CarteraResponseDto(
                c.getId(), c.getNombre(), c.getCobrador().getId(), c.getCobrador().getNombreCobrador(),
                c.getCapitalInicial(), c.getSaldoDisponible(), colocado, recuperado);
    }

    private MovimientoResponseDto toMovimientoDto(MovimientoCarteraEntity m) {
        return new MovimientoResponseDto(
                m.getId(), m.getCartera().getId(), m.getTipo(), m.getDireccion(), m.getMonto(),
                m.getCredito() != null ? m.getCredito().getId() : null,
                m.getOperacionPago() != null ? m.getOperacionPago().getId() : null,
                m.getDescripcion(), m.getFecha());
    }
}
