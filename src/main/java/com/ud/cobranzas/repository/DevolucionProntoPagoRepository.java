package com.ud.cobranzas.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.ud.cobranzas.model.entity.DevolucionProntoPagoEntity;

@Repository
public interface DevolucionProntoPagoRepository extends JpaRepository<DevolucionProntoPagoEntity, Integer> {

    Optional<DevolucionProntoPagoEntity> findByCredito_IdAndAnuladaFalse(Integer creditoId);
}
