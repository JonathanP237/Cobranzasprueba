package com.ud.cobranzas.repository;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ud.cobranzas.model.entity.MovimientoCarteraEntity;

@Repository
public interface MovimientoCarteraRepository extends JpaRepository<MovimientoCarteraEntity, Integer> {

    List<MovimientoCarteraEntity> findByCartera_IdOrderByFechaAscIdAsc(Integer carteraId);

    /** Capital colocado = desembolsos - (anulaciones de desembolso), bruto de desembolsos. */
    @Query("""
            SELECT COALESCE(SUM(CASE WHEN m.tipo = 'DESEMBOLSO' THEN m.monto ELSE 0 END), 0)
            FROM MovimientoCarteraEntity m
            WHERE m.cartera.id = :carteraId
            """)
    BigDecimal totalDesembolsado(@Param("carteraId") Integer carteraId);

    /** Dinero recuperado = total de pagos recibidos (entradas por PAGO). */
    @Query("""
            SELECT COALESCE(SUM(CASE WHEN m.tipo = 'PAGO' THEN m.monto ELSE 0 END), 0)
            FROM MovimientoCarteraEntity m
            WHERE m.cartera.id = :carteraId
            """)
    BigDecimal totalRecaudado(@Param("carteraId") Integer carteraId);

    /** Movimiento PAGO original de una operación (el que compensa una ANULACION). */
    @Query("""
            SELECT m FROM MovimientoCarteraEntity m
            WHERE m.tipo = 'PAGO' AND m.operacionPago.id = :opId
            """)
    java.util.Optional<MovimientoCarteraEntity> findMovimientoPagoDeOperacion(@Param("opId") Integer opId);

    /** Movimiento DEVOLUCION original de una devolución de pronto pago. */
    @Query("""
            SELECT m FROM MovimientoCarteraEntity m
            WHERE m.tipo = 'DEVOLUCION' AND m.devolucion.id = :devId
            """)
    java.util.Optional<MovimientoCarteraEntity> findMovimientoDevolucion(@Param("devId") Integer devId);
}
