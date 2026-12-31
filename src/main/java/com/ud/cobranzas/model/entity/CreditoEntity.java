package com.ud.cobranzas.model.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "creditos")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CreditoEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "credito_origen_id", unique = true)
    private Integer creditoOrigenId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cliente_id", nullable = false)
    private ClienteEntity cliente;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cartera_id", nullable = false)
    private CarteraEntity cartera;

    @Column(name = "capital", nullable = false, precision = 14, scale = 2)
    private BigDecimal capital;

    @Column(name = "tasa_interes", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal tasaInteres = new BigDecimal("20.00");

    @Column(name = "total_ordinario", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalOrdinario;

    @Column(name = "frecuencia_pago", nullable = false, length = 20)
    private String frecuenciaPago;

    @Column(name = "fecha_inicio", nullable = false)
    private LocalDate fechaInicio;

    @Column(name = "fecha_fin", nullable = false)
    private LocalDate fechaFin;

    @Column(name = "estado", nullable = false, length = 20)
    @Builder.Default
    private String estado = "ABIERTO";

    // Mora congelada (modelo combinado): nulo mientras el saldo ordinario > 0.
    @Column(name = "fecha_congelacion_mora")
    private LocalDate fechaCongelacionMora;

    @Column(name = "porcentaje_mora_congelado", precision = 5, scale = 2)
    private BigDecimal porcentajeMoraCongelado;

    @Column(name = "monto_mora_congelado", precision = 14, scale = 2)
    private BigDecimal montoMoraCongelado;

    @Column(name = "mora_pagada", nullable = false, precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal moraPagada = BigDecimal.ZERO;
}
