package com.ud.cobranzas.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ud.cobranzas.model.entity.CarteraEntity;

import jakarta.persistence.LockModeType;

@Repository
public interface CarteraRepository extends JpaRepository<CarteraEntity, Integer> {

    List<CarteraEntity> findByCobrador_IdOrderByIdAsc(Integer cobradorId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CarteraEntity c WHERE c.id = :id")
    Optional<CarteraEntity> findByIdForUpdate(@Param("id") Integer id);
}
