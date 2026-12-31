package com.ud.cobranzas.repository;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ud.cobranzas.model.entity.PagoEntity;

@Repository
public interface PagoRepository extends JpaRepository<PagoEntity, Integer> {

    List<PagoEntity> findByOperacionPago_Id(Integer operacionPagoId);

    @Query("""
            SELECT COALESCE(SUM(p.monto), 0) FROM PagoEntity p
            WHERE p.operacionPago.id = :operacionId AND p.tipo = :tipo
            """)
    BigDecimal totalPorOperacionYTipo(@Param("operacionId") Integer operacionId, @Param("tipo") String tipo);

    /** Fecha del último pago ORDINARIO de un crédito (para el tramo de pronto pago). */
    @Query("""
            SELECT MAX(p.fechaPago) FROM PagoEntity p
            WHERE p.operacionPago.credito.id = :creditoId AND p.tipo = 'ORDINARIO'
              AND p.operacionPago.anulada = false
            """)
    java.time.LocalDateTime ultimaFechaPagoOrdinario(@Param("creditoId") Integer creditoId);
}
