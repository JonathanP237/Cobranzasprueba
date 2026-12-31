package com.ud.cobranzas.model.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "devoluciones_pronto_pago")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class DevolucionProntoPagoEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "credito_id", nullable = false)
    private CreditoEntity credito;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cartera_id", nullable = false)
    private CarteraEntity cartera;

    @Column(name = "monto_devuelto", nullable = false, precision = 14, scale = 2)
    private BigDecimal montoDevuelto;

    @Column(name = "porcentaje", nullable = false, precision = 5, scale = 2)
    private BigDecimal porcentaje;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cobrador_id", nullable = false)
    private CobradorEntity cobrador;

    @Column(name = "fecha", nullable = false, updatable = false, insertable = false)
    private LocalDateTime fecha;

    @Column(name = "anulada", nullable = false)
    @Builder.Default
    private Boolean anulada = false;
}
