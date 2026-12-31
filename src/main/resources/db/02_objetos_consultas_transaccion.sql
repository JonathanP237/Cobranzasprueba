-- ============================================================================
-- 02_objetos_consultas_transaccion.sql  (esquema objetivo)
-- Vistas NORMALES de reporte por cartera (sin materializadas, §14.6).
-- Siempre frescas. Sin funciones/triggers: la logica financiera vive en Java.
-- La MORA no se calcula aqui (depende de fecha/congelacion en servicios Java);
-- estas vistas reportan saldos ordinarios y estado contable.
-- Ejecutar DESPUES de 01_ddl_esquema.sql.
-- ============================================================================
BEGIN;

-- [1] Estado financiero por cartera: capital colocado y dinero disponible.
--     capital_colocado y dinero_recuperado se DERIVAN de movimientos_cartera.
--     NOTA: los totales por tipo son BRUTOS (no netean anulaciones). Una ANULACION
--     genera su propio movimiento compensatorio (ENTRADA o SALIDA) que se refleja
--     en total_anulaciones_entrada / total_anulaciones_salida; para un neto por
--     concepto hay que restar la anulacion correspondiente. El saldo real de la
--     cartera es siempre ca.saldo_disponible (materializado).
--     Reconciliacion: saldo_disponible = capital_inicial + (todas las ENTRADAS) - (todas las SALIDAS).
CREATE OR REPLACE VIEW vista_estado_cartera AS
SELECT
    ca.id                         AS cartera_id,
    ca.nombre                     AS nombre_cartera,
    ca.cobrador_id,
    cob.nombre_cobrador,
    ca.capital_inicial,
    ca.saldo_disponible,
    COALESCE(SUM(m.monto) FILTER (WHERE m.tipo = 'APORTE'    AND m.direccion = 'ENTRADA'), 0) AS total_aportes,
    COALESCE(SUM(m.monto) FILTER (WHERE m.tipo = 'DESEMBOLSO' AND m.direccion = 'SALIDA'),  0) AS total_desembolsado,
    COALESCE(SUM(m.monto) FILTER (WHERE m.tipo = 'PAGO'       AND m.direccion = 'ENTRADA'), 0) AS total_recaudado,
    COALESCE(SUM(m.monto) FILTER (WHERE m.tipo = 'RETIRO'     AND m.direccion = 'SALIDA'),  0) AS total_retiros,
    COALESCE(SUM(m.monto) FILTER (WHERE m.tipo = 'DEVOLUCION' AND m.direccion = 'SALIDA'),  0) AS total_devoluciones,
    COALESCE(SUM(m.monto) FILTER (WHERE m.tipo = 'ANULACION'  AND m.direccion = 'ENTRADA'), 0) AS total_anulaciones_entrada,
    COALESCE(SUM(m.monto) FILTER (WHERE m.tipo = 'ANULACION'  AND m.direccion = 'SALIDA'),  0) AS total_anulaciones_salida
FROM carteras ca
JOIN cobradores cob ON cob.id = ca.cobrador_id
LEFT JOIN movimientos_cartera m ON m.cartera_id = ca.id
GROUP BY ca.id, ca.nombre, ca.cobrador_id, cob.nombre_cobrador,
         ca.capital_inicial, ca.saldo_disponible;

-- [2] Resumen por credito: total ordinario, pagado y saldo ordinario pendiente.
CREATE OR REPLACE VIEW vista_resumen_creditos AS
SELECT
    cr.id                         AS credito_id,
    cr.cartera_id,
    cr.cliente_id,
    cl.nombre_cliente,
    cr.capital,
    cr.tasa_interes,
    cr.total_ordinario,
    cr.frecuencia_pago,
    cr.fecha_inicio,
    cr.fecha_fin,
    cr.estado,
    COALESCE(SUM(cu.monto_pagado), 0)::NUMERIC(14,2)                 AS total_pagado_ordinario,
    GREATEST(cr.total_ordinario - COALESCE(SUM(cu.monto_pagado), 0), 0)::NUMERIC(14,2)
                                                                     AS saldo_ordinario_pendiente,
    cr.monto_mora_congelado,
    cr.mora_pagada,
    cr.fecha_congelacion_mora
FROM creditos cr
JOIN clientes cl ON cl.id = cr.cliente_id
LEFT JOIN cuotas cu ON cu.credito_id = cr.id
GROUP BY cr.id, cr.cartera_id, cr.cliente_id, cl.nombre_cliente, cr.capital,
         cr.tasa_interes, cr.total_ordinario, cr.frecuencia_pago, cr.fecha_inicio,
         cr.fecha_fin, cr.estado, cr.monto_mora_congelado, cr.mora_pagada,
         cr.fecha_congelacion_mora;

-- [3] Cuotas pendientes con saldo, para cobro y reporte de "pagos del dia".
CREATE OR REPLACE VIEW vista_cuotas_pendientes AS
SELECT
    cu.id                         AS cuota_id,
    cu.credito_id,
    cr.cartera_id,
    cl.id                         AS cliente_id,
    cl.nombre_cliente,
    cl.telefono_cliente,
    cl.direccion,
    cu.numero_cuota,
    cu.monto_cuota,
    cu.monto_pagado,
    (cu.monto_cuota - cu.monto_pagado)::NUMERIC(14,2) AS saldo_cuota,
    cu.fecha_vencimiento,
    cu.estado
FROM cuotas cu
JOIN creditos cr ON cr.id = cu.credito_id
JOIN clientes cl ON cl.id = cr.cliente_id
WHERE cu.estado = 'PENDIENTE'
  AND cr.estado = 'ABIERTO';

COMMIT;
-- Fin de vistas de reporte. Continuar con 03_pruebas_consultas_vistas_transaccion.sql
