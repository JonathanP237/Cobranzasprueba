package com.ud.cobranzas.model.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "carteras")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CarteraEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cobrador_id", nullable = false)
    private CobradorEntity cobrador;

    @Column(name = "nombre", nullable = false, length = 150)
    private String nombre;

    @Column(name = "capital_inicial", nullable = false, precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal capitalInicial = BigDecimal.ZERO;

    @Column(name = "saldo_disponible", nullable = false, precision = 14, scale = 2)
    @Builder.Default
    private BigDecimal saldoDisponible = BigDecimal.ZERO;

    @Column(name = "fecha_creacion", nullable = false, updatable = false, insertable = false)
    private LocalDateTime fechaCreacion;
}
