package com.ud.cobranzas.model.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "operaciones_pago")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class OperacionPagoEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "idempotency_key", nullable = false, unique = true)
    private UUID idempotencyKey;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "credito_id", nullable = false)
    private CreditoEntity credito;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cobrador_id", nullable = false)
    private CobradorEntity cobrador;

    @Column(name = "monto_recibido", nullable = false, precision = 14, scale = 2)
    private BigDecimal montoRecibido;

    @Column(name = "payload_hash", length = 64)
    private String payloadHash;

    @Column(name = "fecha", nullable = false, updatable = false, insertable = false)
    private LocalDateTime fecha;

    @Column(name = "anulada", nullable = false)
    @Builder.Default
    private Boolean anulada = false;

    @Column(name = "fecha_anulacion")
    private LocalDateTime fechaAnulacion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "anulada_por_id")
    private CobradorEntity anuladaPor;

    @Column(name = "motivo_anulacion", length = 255)
    private String motivoAnulacion;
}
