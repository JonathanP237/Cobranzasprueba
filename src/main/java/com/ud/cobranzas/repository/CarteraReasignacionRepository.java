package com.ud.cobranzas.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.ud.cobranzas.model.entity.CarteraReasignacionEntity;

@Repository
public interface CarteraReasignacionRepository extends JpaRepository<CarteraReasignacionEntity, Integer> {

    List<CarteraReasignacionEntity> findByCartera_IdOrderByFechaReasignacionAscIdAsc(Integer carteraId);
}
