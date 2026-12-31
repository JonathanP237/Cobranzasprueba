package com.ud.cobranzas.model.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "movimientos_cartera")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class MovimientoCarteraEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cartera_id", nullable = false)
    private CarteraEntity cartera;

    @Column(name = "tipo", nullable = false, length = 20)
    private String tipo;

    @Column(name = "direccion", nullable = false, length = 10)
    private String direccion;

    @Column(name = "monto", nullable = false, precision = 14, scale = 2)
    private BigDecimal monto;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "credito_id")
    private CreditoEntity credito;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "operacion_pago_id")
    private OperacionPagoEntity operacionPago;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "devolucion_id")
    private DevolucionProntoPagoEntity devolucion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "movimiento_revertido_id")
    private MovimientoCarteraEntity movimientoRevertido;

    @Column(name = "descripcion", length = 255)
    private String descripcion;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creado_por_id", nullable = false)
    private CobradorEntity creadoPor;

    @Column(name = "fecha", nullable = false, updatable = false, insertable = false)
    private LocalDateTime fecha;
}
