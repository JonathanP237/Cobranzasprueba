-- ============================================================================
-- 03_pruebas_consultas_vistas_transaccion.sql
-- PRUEBAS DE INTEGRACION CON DATOS TEMPORALES EN POSTGRESQL
-- REQUISITOS: haber ejecutado 01_ddl_esquema.sql y 02_objetos_consultas_transaccion.sql.
-- NO EJECUTAR SI HAY OTRAS OPERACIONES CONCURRENTES/USUARIOS EN LA BD.
-- Todo ocurre en UNA TRANSACCION y termina con ROLLBACK.
-- Ningun dato de prueba permanente permanece al finalizar correctamente.
-- No presupone IDs preexistentes ni contrasenas reales.
-- ============================================================================
BEGIN;

CREATE TEMP TABLE tmp_ids_prueba(
    clave TEXT PRIMARY KEY, id INTEGER NOT NULL
) ON COMMIT DROP;

-- A. Crear escenario aislado; se deshace al terminar la transaccion.
DO $$
DECLARE
    v_cobrador INTEGER;
    v_sin_creditos INTEGER;
    v_cliente INTEGER;
    v_credito1 INTEGER;
    v_credito2 INTEGER;
    v_cuota1 INTEGER;
    v_cuota2 INTEGER;
BEGIN
    INSERT INTO cobradores(
        nombre_cobrador,username,password,activo
    ) VALUES (
        'Cobrador Prueba SQL',
        'test_sql_' || txid_current()::TEXT,
        '!sin_acceso_de_prueba!', TRUE
    ) RETURNING id INTO v_cobrador;

    INSERT INTO cobradores(
        nombre_cobrador,username,password,activo
    ) VALUES (
        'Cobrador Sin Creditos SQL',
        'test_vacio_' || txid_current()::TEXT,
        '!sin_acceso_de_prueba!', TRUE
    ) RETURNING id INTO v_sin_creditos;

    INSERT INTO clientes(
        cobrador_id,nombre_cliente,telefono_cliente
    ) VALUES (
        v_cobrador,'Cliente de Prueba SQL','000-000'
    ) RETURNING id INTO v_cliente;

    -- El trigger asigna tasa 20%: un mes exacto.
    INSERT INTO creditos(
        cliente_id,cobrador_id,monto,fecha_inicio,
        fecha_limite,frecuencia_pago,estado
    ) VALUES (
        v_cliente,v_cobrador,100000.00,
        DATE '2026-01-01',DATE '2026-02-01','MENSUAL','AL_DIA'
    ) RETURNING id INTO v_credito1;

    INSERT INTO creditos(
        cliente_id,cobrador_id,monto,fecha_inicio,
        fecha_limite,frecuencia_pago,estado
    ) VALUES (
        v_cliente,v_cobrador,200000.00,
        DATE '2026-01-01',DATE '2026-02-01','MENSUAL','AL_DIA'
    ) RETURNING id INTO v_credito2;

    INSERT INTO cuotas(
        credito_id,numero_cuota,monto_cuota,fecha_vencimiento,estado
    ) VALUES (
        v_credito1,1,120000.00,DATE '2026-02-01','PENDIENTE'
    ) RETURNING id INTO v_cuota1;

    INSERT INTO cuotas(
        credito_id,numero_cuota,monto_cuota,fecha_vencimiento,estado
    ) VALUES (
        v_credito2,1,240000.00,DATE '2026-02-01','PENDIENTE'
    ) RETURNING id INTO v_cuota2;

    INSERT INTO tmp_ids_prueba(clave,id) VALUES
        ('cobrador',v_cobrador),('sin_creditos',v_sin_creditos),
        ('cliente',v_cliente),('credito1',v_credito1),
        ('credito2',v_credito2),('cuota1',v_cuota1),('cuota2',v_cuota2);
END; $$;

-- B. JOIN INNER (sin pagos aun, la nueva muestra sera vacia).
SELECT '01 - INNER JOIN SIN PAGOS' AS prueba, r.*
FROM fn_reporte_pagos_inner_join(
    (SELECT id FROM tmp_ids_prueba WHERE clave='cobrador')
) r;

-- C. JOIN LEFT, incluye cobrador sin creditos.
SELECT '02 - LEFT JOIN' AS prueba, r.*
FROM fn_reporte_cartera_left_join(
    (SELECT id FROM tmp_ids_prueba WHERE clave='sin_creditos')
) r;

DO $$
DECLARE v_total BIGINT;
BEGIN
    SELECT total_creditos INTO v_total
    FROM fn_reporte_cartera_left_join(
        (SELECT id FROM tmp_ids_prueba WHERE clave='sin_creditos')
    );
    IF v_total IS DISTINCT FROM 0 THEN
        RAISE EXCEPTION 'ERROR: LEFT JOIN no incluye cobrador sin creditos';
    END IF;
    RAISE NOTICE 'OK: LEFT JOIN incluye cobrador sin creditos';
END; $$;

-- D. SUBCONSULTA ESCALAR: entrega creditos superiores al AVG global.
SELECT '03 - SUBCONSULTA ESCALAR' AS prueba, r.*
FROM fn_reporte_creditos_promedio(
    (SELECT id FROM tmp_ids_prueba WHERE clave='cobrador')
) r;

-- Verificar que la función escalar no incluya importes <= promedio global.
DO $$
DECLARE v_err INTEGER;
BEGIN
    SELECT COUNT(*) INTO v_err
    FROM fn_reporte_creditos_promedio(
        (SELECT id FROM tmp_ids_prueba WHERE clave='cobrador')
    ) r
    JOIN creditos cr ON cr.id = r.credito_id
    WHERE cr.monto <= (SELECT AVG(monto) FROM creditos);
    IF v_err > 0 THEN
        RAISE EXCEPTION 'ERROR: subconsulta escalar incluyo un credito bajo promedio';
    END IF;
    RAISE NOTICE 'OK: subconsulta escalar respeta promedio global';
END; $$;

-- E. CORRELACIONADA EXISTS: cliente de prueba tiene cuota vencida.
SELECT '04 - EXISTS' AS prueba, r.*
FROM fn_reporte_clientes_morosos_exists(
    (SELECT id FROM tmp_ids_prueba WHERE clave='cobrador')
) r;

DO $$
DECLARE v_n INTEGER;
BEGIN
    SELECT COUNT(*) INTO v_n
    FROM fn_reporte_clientes_morosos_exists(
        (SELECT id FROM tmp_ids_prueba WHERE clave='cobrador')
    );
    IF v_n <> 1 THEN
        RAISE EXCEPTION 'ERROR: EXISTS esperaba 1 cliente, obtuvo %',v_n;
    END IF;
    RAISE NOTICE 'OK: EXISTS detecta cliente con cuota en mora';
END; $$;

-- F. VISTA NORMAL: debe incluir 2 cuotas de prueba.
SELECT '05 - VISTA NORMAL' AS prueba, v.*
FROM vista_cuotas_vencidas v
WHERE v.credito_id IN (
    SELECT id FROM tmp_ids_prueba WHERE clave IN ('credito1','credito2')
);

DO $$
DECLARE v_n INTEGER;
BEGIN
    SELECT COUNT(*) INTO v_n FROM vista_cuotas_vencidas
    WHERE credito_id IN (
        SELECT id FROM tmp_ids_prueba WHERE clave IN ('credito1','credito2')
    );
    IF CURRENT_DATE > DATE '2026-02-01' AND v_n <> 2 THEN
        RAISE EXCEPTION 'ERROR: vista normal esperaba 2 cuotas, obtuvo %',v_n;
    END IF;
    RAISE NOTICE 'OK: vista normal muestra cuotas vencidas';
END; $$;

-- G. VISTA MATERIALIZADA: requiere refresco tras los INSERT de prueba.
-- Este REFRESH NO CONCURRENTLY se realiza dentro de la transaccion de prueba;
-- se revierte con el ROLLBACK final.
REFRESH MATERIALIZED VIEW vista_resumen_creditos;
SELECT '06 - VISTA MATERIALIZADA' AS prueba, v.*
FROM vista_resumen_creditos v
WHERE v.credito_id IN (
    SELECT id FROM tmp_ids_prueba WHERE clave IN ('credito1','credito2')
);

DO $$
DECLARE v_n INTEGER;
BEGIN
    SELECT COUNT(*) INTO v_n FROM vista_resumen_creditos
    WHERE credito_id IN (
        SELECT id FROM tmp_ids_prueba WHERE clave IN ('credito1','credito2')
    );
    IF v_n <> 2 THEN
        RAISE EXCEPTION 'ERROR: MV esperaba 2 filas, obtuvo %', v_n;
    END IF;
    RAISE NOTICE 'OK: materializada contiene los 2 creditos de prueba';
END; $$;

-- H. TRANSACCION: probar ROLLBACK de un pago parcial con SAVEPOINT.
SAVEPOINT antes_del_pago_parcial;
SELECT '07 - PAGO PARCIAL (revertible)' AS prueba,
       fn_registrar_pago(
          (SELECT id FROM tmp_ids_prueba WHERE clave='cuota1'),
          NULL::INTEGER, 30000.00::NUMERIC, FALSE
       ) AS pago_id;
SELECT '07 - VISIBLE ANTES DEL ROLLBACK' AS prueba, p.id,p.monto
FROM pagos p
WHERE p.cuota_id=(SELECT id FROM tmp_ids_prueba WHERE clave='cuota1');
ROLLBACK TO SAVEPOINT antes_del_pago_parcial;

DO $$
DECLARE v_n INTEGER;
BEGIN
    SELECT COUNT(*) INTO v_n FROM pagos
    WHERE cuota_id=(SELECT id FROM tmp_ids_prueba WHERE clave='cuota1');
    IF v_n <> 0 THEN
        RAISE EXCEPTION 'ERROR: ROLLBACK TO SAVEPOINT conservo pago';
    END IF;
    RAISE NOTICE 'OK: ROLLBACK elimina el pago de prueba';
END; $$;

-- I. TRANSACCION: pago completo; su efecto existe SOLO hasta el ROLLBACK final.
SELECT '08 - PAGO COMPLETO (en transaccion)' AS prueba,
       fn_registrar_pago(
          (SELECT id FROM tmp_ids_prueba WHERE clave='cuota1'),
          NULL::INTEGER, 120000.00::NUMERIC, TRUE
       ) AS pago_id;

SELECT '08 - CUOTA ACTUALIZADA' AS prueba, cu.id, cu.estado
FROM cuotas cu
WHERE cu.id=(SELECT id FROM tmp_ids_prueba WHERE clave='cuota1');

DO $$
DECLARE v_estado VARCHAR(20); v_monto NUMERIC;
BEGIN
    SELECT estado INTO v_estado FROM cuotas
    WHERE id=(SELECT id FROM tmp_ids_prueba WHERE clave='cuota1');
    SELECT SUM(monto) INTO v_monto FROM pagos
    WHERE cuota_id=(SELECT id FROM tmp_ids_prueba WHERE clave='cuota1');
    IF v_estado <> 'PAGADA' OR v_monto <> 120000.00 THEN
        RAISE EXCEPTION 'ERROR: INSERT+UPDATE no son coherentes';
    END IF;
    RAISE NOTICE 'OK: INSERT pago + UPDATE cuota ejecutados juntos';
END; $$;

-- J. Verificar INNER JOIN ahora que existe un pago.
SELECT '09 - INNER JOIN CON PAGO' AS prueba, r.*
FROM fn_reporte_pagos_inner_join(
    (SELECT id FROM tmp_ids_prueba WHERE clave='cobrador')
) r;

DO $$
DECLARE v_n INTEGER;
BEGIN
    SELECT COUNT(*) INTO v_n FROM fn_reporte_pagos_inner_join(
        (SELECT id FROM tmp_ids_prueba WHERE clave='cobrador')
    ) r
    WHERE r.credito_id=(SELECT id FROM tmp_ids_prueba WHERE clave='credito1');
    IF v_n <> 1 THEN
        RAISE EXCEPTION 'ERROR: INNER JOIN no encontro el pago de prueba';
    END IF;
    RAISE NOTICE 'OK: INNER JOIN muestra el pago confirmado';
END; $$;

-- K. La vista normal ya no muestra la cuota1 pagada.
DO $$
DECLARE v_n INTEGER;
BEGIN
    SELECT COUNT(*) INTO v_n FROM vista_cuotas_vencidas
    WHERE cuota_id=(SELECT id FROM tmp_ids_prueba WHERE clave='cuota1');
    IF v_n <> 0 THEN
        RAISE EXCEPTION 'ERROR: vista normal incluye una cuota pagada';
    END IF;
    RAISE NOTICE 'OK: vista normal excluye cuota pagada';
END; $$;

-- L. La vista materializada permanece con el valor previo al REFRESH.
DO $$
DECLARE v_pagado NUMERIC;
BEGIN
    SELECT total_recaudado INTO v_pagado
    FROM vista_resumen_creditos
    WHERE credito_id=(SELECT id FROM tmp_ids_prueba WHERE clave='credito1');
    IF v_pagado <> 0 THEN
        RAISE EXCEPTION 'ERROR: materializada se actualizo sin REFRESH';
    END IF;
    RAISE NOTICE 'OK: materializada conserva snapshot anterior';
END; $$;

REFRESH MATERIALIZED VIEW vista_resumen_creditos;
DO $$
DECLARE v_pagado NUMERIC;
BEGIN
    SELECT total_recaudado INTO v_pagado
    FROM vista_resumen_creditos
    WHERE credito_id=(SELECT id FROM tmp_ids_prueba WHERE clave='credito1');
    IF v_pagado <> 120000.00 THEN
        RAISE EXCEPTION 'ERROR: refresco de materializada no incluyo el pago';
    END IF;
    RAISE NOTICE 'OK: REFRESH refleja el pago completo';
END; $$;

-- Al terminar se descartan TODOS los datos temporales y cambios a MV.
ROLLBACK;
-- Resultado esperado: NOTICE OK en todas las verificaciones, sin errores.
-- Para una demostracion de COMMIT, usar una BD DE PRUEBAS y una cuota real
-- verificada; ejecutar BEGIN; SELECT fn_registrar_pago(...); COMMIT;
