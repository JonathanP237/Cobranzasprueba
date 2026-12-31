package com.ud.cobranzas.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ud.cobranzas.model.entity.OperacionPagoEntity;

import jakarta.persistence.LockModeType;

@Repository
public interface OperacionPagoRepository extends JpaRepository<OperacionPagoEntity, Integer> {
    Optional<OperacionPagoEntity> findByIdempotencyKey(UUID idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OperacionPagoEntity o WHERE o.id = :id")
    Optional<OperacionPagoEntity> findByIdForUpdate(@Param("id") Integer id);
}
