package com.ud.cobranzas.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ud.cobranzas.model.entity.CreditoEntity;

import jakarta.persistence.LockModeType;

@Repository
public interface CreditoRepository extends JpaRepository<CreditoEntity, Integer> {

    List<CreditoEntity> findByCartera_IdOrderByIdAsc(Integer carteraId);

    List<CreditoEntity> findByCliente_IdOrderByIdAsc(Integer clienteId);

    boolean existsByCreditoOrigenId(Integer creditoOrigenId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CreditoEntity c WHERE c.id = :id")
    Optional<CreditoEntity> findByIdForUpdate(@Param("id") Integer id);
}
