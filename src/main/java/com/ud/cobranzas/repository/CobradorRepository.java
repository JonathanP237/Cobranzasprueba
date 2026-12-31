package com.ud.cobranzas.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.ud.cobranzas.model.entity.CobradorEntity;

@Repository
public interface CobradorRepository extends JpaRepository<CobradorEntity, Integer> {
    Optional<CobradorEntity> findByUsername(String username);
}
