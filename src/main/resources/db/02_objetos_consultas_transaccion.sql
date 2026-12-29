-- ============================================================================
-- SISTEMA DE CARTERA | 02_objetos_consultas_transaccion.sql
-- Ejecutar DESPUES de 01_ddl_esquema.sql, en una base NUEVA.
-- Objetos: 2 JOIN, 2 subconsultas, 1 vista normal, 1 materializada,
-- y la funcion simple de registro de pagos llamada por PagoRepository.java.
-- No contiene la transaccion historica de refinanciacion, sustituida en el
-- alcance academico por el registro de pago simple.
-- IMPORTANTE: CREATE MATERIALIZED VIEW no es idempotente: ejecutar una vez.
-- ============================================================================
BEGIN;

-- [1] JOIN INNER: pagos efectivos del cobrador; omite cuotas sin pago.
CREATE OR REPLACE FUNCTION fn_reporte_pagos_inner_join(p_cobrador_id INTEGER)
RETURNS TABLE (
    cobrador_id INTEGER,
    nombre_cobrador VARCHAR(150),
    nombre_cliente VARCHAR(150),
    credito_id INTEGER,
    cuota_numero INTEGER,
    pago_id INTEGER,
    monto_abono NUMERIC(12,2),
    fecha_pago TIMESTAMP
) LANGUAGE SQL STABLE AS $$
    SELECT cob.id, cob.nombre_cobrador, cl.nombre_cliente,
           cr.id, cu.numero_cuota, p.id, p.monto, p.fecha_pago
    FROM creditos cr
    INNER JOIN cobradores cob ON cob.id = cr.cobrador_id
    INNER JOIN clientes cl ON cl.id = cr.cliente_id
    INNER JOIN cuotas cu ON cu.credito_id = cr.id
    INNER JOIN pagos p ON p.cuota_id = cu.id
    WHERE cr.cobrador_id = p_cobrador_id;
$$;

-- [2] JOIN LEFT: incluso un cobrador sin creditos retorna una fila con 0.
CREATE OR REPLACE FUNCTION fn_reporte_cartera_left_join(p_cobrador_id INTEGER)
RETURNS TABLE (
    cobrador_id INTEGER,
    nombre_cobrador VARCHAR(150),
    total_creditos BIGINT,
    total_capital NUMERIC,
    total_interes NUMERIC,
    cartera_bruta NUMERIC
) LANGUAGE SQL STABLE AS $$
    SELECT cob.id, cob.nombre_cobrador, COUNT(cr.id),
           COALESCE(SUM(cr.monto),0),
           COALESCE(SUM(ROUND(cr.monto * cr.tasa_interes / 100,2)),0),
           COALESCE(SUM(cr.monto + ROUND(cr.monto * cr.tasa_interes / 100,2)),0)
    FROM cobradores cob
    LEFT JOIN creditos cr ON cr.cobrador_id = cob.id
    WHERE cob.id = p_cobrador_id
    GROUP BY cob.id, cob.nombre_cobrador;
$$;

-- [3] SUBCONSULTA ESCALAR: capital por encima del promedio general.
CREATE OR REPLACE FUNCTION fn_reporte_creditos_promedio(p_cobrador_id INTEGER)
RETURNS TABLE (
    credito_id INTEGER,
    nombre_cliente VARCHAR(150),
    capital NUMERIC(12,2),
    tasa_pct NUMERIC(5,2),
    estado VARCHAR(20),
    exceso_sobre_promedio NUMERIC
) LANGUAGE SQL STABLE AS $$
    SELECT cr.id, cl.nombre_cliente, cr.monto,
           cr.tasa_interes, cr.estado,
           ROUND(cr.monto - (SELECT AVG(monto) FROM creditos), 2)
    FROM creditos cr
    JOIN clientes cl ON cl.id = cr.cliente_id
    WHERE cr.cobrador_id = p_cobrador_id
      AND cr.monto > (SELECT AVG(monto) FROM creditos);
$$;

-- [4] SUBCONSULTA CORRELACIONADA EXISTS: clientes con cuota en mora y saldo.
CREATE OR REPLACE FUNCTION fn_reporte_clientes_morosos_exists(
    p_cobrador_id INTEGER
) RETURNS TABLE (
    cliente_id INTEGER,
    nombre_cliente VARCHAR(150),
    telefono_cliente VARCHAR(30)
) LANGUAGE SQL STABLE AS $$
    SELECT cl.id, cl.nombre_cliente, cl.telefono_cliente
    FROM clientes cl
    WHERE cl.cobrador_id = p_cobrador_id
      AND EXISTS (
        SELECT 1
        FROM creditos cr
        JOIN cuotas cu ON cu.credito_id = cr.id
        WHERE cr.cliente_id = cl.id
          AND cr.cobrador_id = p_cobrador_id
          AND cr.estado = 'AL_DIA'
          AND cu.estado = 'PENDIENTE'
          AND cu.fecha_vencimiento < CURRENT_DATE
          AND cu.monto_cuota > (
              SELECT COALESCE(SUM(p.monto),0)
              FROM pagos p WHERE p.cuota_id = cu.id
          )
      );
$$;

-- [5] VISTA NORMAL: cuotas vencidas con saldo actual (NO almacenado).
CREATE OR REPLACE VIEW vista_cuotas_vencidas AS
SELECT
    cu.id AS cuota_id,
    cl.id AS cliente_id,
    cr.id AS credito_id,
    cr.cobrador_id,
    cl.nombre_cliente,
    cl.telefono_cliente,
    cob.nombre_cobrador,
    cu.numero_cuota,
    cu.monto_cuota,
    cu.fecha_vencimiento,
    CURRENT_DATE - cu.fecha_vencimiento AS dias_de_mora,
    cr.tasa_interes AS tasa_credito,
    ROUND(cr.monto * cr.tasa_interes / 100,2) AS interes_credito,
    COALESCE(ab.total_pagado,0)::NUMERIC(14,2) AS pagado_cuota,
    (cu.monto_cuota - COALESCE(ab.total_pagado,0))::NUMERIC(14,2)
        AS saldo_cuota
FROM cuotas cu
JOIN creditos cr ON cr.id = cu.credito_id
JOIN clientes cl ON cl.id = cr.cliente_id
JOIN cobradores cob ON cob.id = cr.cobrador_id
LEFT JOIN (
    SELECT cuota_id, SUM(monto) AS total_pagado
    FROM pagos GROUP BY cuota_id
) ab ON ab.cuota_id = cu.id
WHERE cr.estado = 'AL_DIA'
  AND cu.estado = 'PENDIENTE'
  AND cu.fecha_vencimiento < CURRENT_DATE
  AND cu.monto_cuota > COALESCE(ab.total_pagado,0);

-- [6] VISTA MATERIALIZADA: fotografia financiera POR CREDITO.
CREATE MATERIALIZED VIEW vista_resumen_creditos AS
SELECT
    cr.id AS credito_id,
    cr.cliente_id,
    cr.cobrador_id,
    cl.nombre_cliente,
    cob.nombre_cobrador,
    cr.frecuencia_pago,
    cr.monto AS capital_prestado,
    cr.tasa_interes AS tasa_pct,
    ROUND(cr.monto * cr.tasa_interes / 100,2) AS interes_generado,
    cr.monto + ROUND(cr.monto * cr.tasa_interes / 100,2)
        AS total_a_recaudar,
    cr.estado AS estado_credito,
    COALESCE(SUM(cu.monto_cuota),0)::NUMERIC(14,2)
        AS suma_cuotas_programadas,
    COALESCE(SUM(ab.total_pagado),0)::NUMERIC(14,2)
        AS total_recaudado,
    GREATEST(
        cr.monto + ROUND(cr.monto * cr.tasa_interes / 100,2)
        - COALESCE(SUM(ab.total_pagado),0), 0
    )::NUMERIC(14,2) AS saldo_pendiente,
    (
      cr.estado = 'AL_DIA'
      AND COALESCE(SUM(ab.total_pagado),0) >=
          ROUND(cr.monto * cr.tasa_interes / 100,2)
    ) AS interes_cubierto_apto_refinanciar
FROM creditos cr
JOIN clientes cl ON cl.id = cr.cliente_id
JOIN cobradores cob ON cob.id = cr.cobrador_id
LEFT JOIN cuotas cu ON cu.credito_id = cr.id
LEFT JOIN (
    SELECT cuota_id, SUM(monto) AS total_pagado
    FROM pagos GROUP BY cuota_id
) ab ON ab.cuota_id = cu.id
GROUP BY cr.id, cl.id, cob.id
WITH DATA;

CREATE UNIQUE INDEX idx_mv_resumen_creditos
    ON vista_resumen_creditos(credito_id);
CREATE INDEX idx_mv_resumen_cobrador
    ON vista_resumen_creditos(cobrador_id);

-- [7] TRANSACCION DE PAGO (version SIMPLE solicitada para Bases de Datos).
CREATE OR REPLACE FUNCTION fn_registrar_pago(
    p_cuota_id INTEGER,
    p_gestion_id INTEGER,
    p_monto NUMERIC,
    p_pago_completo BOOLEAN
) RETURNS INTEGER LANGUAGE plpgsql AS $$
DECLARE v_pago_id INTEGER;
BEGIN
    INSERT INTO pagos(cuota_id,gestion_cobro_id,monto,fecha_pago)
    VALUES(p_cuota_id,p_gestion_id,p_monto,CURRENT_TIMESTAMP)
    RETURNING id INTO v_pago_id;

    IF p_pago_completo THEN
        UPDATE cuotas SET estado = 'PAGADA'
        WHERE id = p_cuota_id;
    END IF;

    RETURN v_pago_id;
END;
$$;

COMMIT;

-- CONSULTAS DE REFERENCIA (ejecutar manualmente en base con datos):
-- SELECT * FROM fn_reporte_pagos_inner_join(1);
-- SELECT * FROM fn_reporte_cartera_left_join(1);
-- SELECT * FROM fn_reporte_creditos_promedio(1);
-- SELECT * FROM fn_reporte_clientes_morosos_exists(1);
-- SELECT * FROM vista_cuotas_vencidas;
-- SELECT * FROM vista_resumen_creditos;
-- REFRESH MATERIALIZED VIEW vista_resumen_creditos;
-- REFRESH MATERIALIZED VIEW CONCURRENTLY vista_resumen_creditos;
-- NOTA: el indicador de interes de la vista materializada NO autoriza refinanciar.
