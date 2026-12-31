package com.ud.cobranzas.model.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "cartera_reasignaciones")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CarteraReasignacionEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cartera_id", nullable = false)
    private CarteraEntity cartera;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cobrador_anterior_id")
    private CobradorEntity cobradorAnterior;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cobrador_nuevo_id", nullable = false)
    private CobradorEntity cobradorNuevo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "admin_id", nullable = false)
    private CobradorEntity admin;

    @Column(name = "fecha_reasignacion", nullable = false, updatable = false, insertable = false)
    private LocalDateTime fechaReasignacion;
}
