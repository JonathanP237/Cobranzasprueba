package com.ud.cobranzas.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ud.cobranzas.model.entity.CuotaEntity;

import jakarta.persistence.LockModeType;

@Repository
public interface CuotaRepository extends JpaRepository<CuotaEntity, Integer> {

    List<CuotaEntity> findByCredito_IdOrderByNumeroCuotaAsc(Integer creditoId);

    /**
     * Cuotas del crédito bloqueadas para escritura, en orden fijo por id ASC
     * (parte del orden de bloqueo cartera -> credito -> cuotas).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CuotaEntity c WHERE c.credito.id = :creditoId ORDER BY c.id ASC")
    List<CuotaEntity> findByCreditoIdForUpdate(@Param("creditoId") Integer creditoId);
}
