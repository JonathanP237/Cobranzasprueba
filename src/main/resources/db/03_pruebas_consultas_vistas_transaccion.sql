-- ============================================================================
-- 03_pruebas_consultas_vistas_transaccion.sql  (esquema objetivo)
-- PRUEBAS DE INTEGRIDAD con datos temporales. TODO en UNA transaccion que
-- termina en ROLLBACK: no deja datos permanentes.
-- Requisitos: 01_ddl_esquema.sql y 02_objetos_consultas_transaccion.sql aplicados.
-- Verifica: inserciones validas, vistas de reporte y una muestra de CHECKs.
-- ============================================================================
BEGIN;

-- Hash BCrypt de ejemplo (formato valido, NO es una credencial real de uso).
-- 60 chars: $2a$ + 2 dig + $ + 53 chars.
DO $$
DECLARE
    v_admin INTEGER;
    v_cob INTEGER;
    v_cartera INTEGER;
    v_cliente INTEGER;
    v_credito INTEGER;
    v_cuota1 INTEGER;
    v_cuota2 INTEGER;
    v_op INTEGER;
    v_bcrypt TEXT := '$2a$12$abcdefghijklmnopqrstuuvwxyzABCDEFGHIJKLMNOPQRSTUVWX12';
BEGIN
    -- Cobradores: un ADMIN y un COBRADOR.
    INSERT INTO cobradores(nombre_cobrador, username, password, rol)
    VALUES ('Admin Prueba', 'admin_test_' || txid_current()::text, v_bcrypt, 'ADMIN')
    RETURNING id INTO v_admin;

    INSERT INTO cobradores(nombre_cobrador, username, password, rol)
    VALUES ('Cobrador Prueba', 'cob_test_' || txid_current()::text, v_bcrypt, 'COBRADOR')
    RETURNING id INTO v_cob;

    -- Cartera con saldo disponible.
    INSERT INTO carteras(cobrador_id, nombre, capital_inicial, saldo_disponible)
    VALUES (v_cob, 'Cartera Prueba', 1000000, 1000000)
    RETURNING id INTO v_cartera;

    -- Historial de asignacion inicial.
    INSERT INTO cartera_reasignaciones(cartera_id, cobrador_anterior_id, cobrador_nuevo_id, admin_id)
    VALUES (v_cartera, NULL, v_cob, v_admin);

    -- Cliente con telefono y direccion obligatorios.
    INSERT INTO clientes(cartera_id, nombre_cliente, telefono_cliente, direccion)
    VALUES (v_cartera, 'Cliente Prueba', '3000000000', 'Calle 1 # 2-3')
    RETURNING id INTO v_cliente;

    -- Credito quincenal: 2 cuotas, capital 1.000.000, total ordinario 1.200.000.
    INSERT INTO creditos(cliente_id, cartera_id, capital, total_ordinario,
                         frecuencia_pago, fecha_inicio, fecha_fin)
    VALUES (v_cliente, v_cartera, 1000000, 1200000, 'QUINCENAL',
            DATE '2026-01-01', DATE '2026-02-01')
    RETURNING id INTO v_credito;

    -- Desembolso: descuenta SOLO el capital del saldo disponible.
    UPDATE carteras SET saldo_disponible = saldo_disponible - 1000000 WHERE id = v_cartera;
    INSERT INTO movimientos_cartera(cartera_id, tipo, direccion, monto, credito_id, creado_por_id, descripcion)
    VALUES (v_cartera, 'DESEMBOLSO', 'SALIDA', 1000000, v_credito, v_cob, 'Desembolso de credito');

    -- Dos cuotas de 600.000 (total 1.200.000, enteras exactas).
    INSERT INTO cuotas(credito_id, numero_cuota, monto_cuota, fecha_vencimiento)
    VALUES (v_credito, 1, 600000, DATE '2026-01-16') RETURNING id INTO v_cuota1;
    INSERT INTO cuotas(credito_id, numero_cuota, monto_cuota, fecha_vencimiento)
    VALUES (v_credito, 2, 600000, DATE '2026-02-01') RETURNING id INTO v_cuota2;

    -- Operacion de pago idempotente que cubre la cuota 1 completa.
    INSERT INTO operaciones_pago(idempotency_key, credito_id, cobrador_id, monto_recibido, payload_hash)
    VALUES (gen_random_uuid(), v_credito, v_cob, 600000, 'hash-demo')
    RETURNING id INTO v_op;

    INSERT INTO pagos(operacion_pago_id, cuota_id, tipo, monto)
    VALUES (v_op, v_cuota1, 'ORDINARIO', 600000);
    UPDATE cuotas SET monto_pagado = 600000, estado = 'PAGADA' WHERE id = v_cuota1;

    -- El pago recibido vuelve INTEGRO al saldo disponible + movimiento de caja.
    UPDATE carteras SET saldo_disponible = saldo_disponible + 600000 WHERE id = v_cartera;
    INSERT INTO movimientos_cartera(cartera_id, tipo, direccion, monto, credito_id, operacion_pago_id, creado_por_id, descripcion)
    VALUES (v_cartera, 'PAGO', 'ENTRADA', 600000, v_credito, v_op, v_cob, 'Pago cuota 1');

    RAISE NOTICE 'Escenario base insertado: cartera=%, credito=%, saldo_disponible esperado=600000', v_cartera, v_credito;
END $$;

-- Consultas sobre las vistas (deben devolver filas coherentes).
SELECT 'vista_estado_cartera' AS vista, cartera_id, saldo_disponible, total_desembolsado, total_recaudado
FROM vista_estado_cartera;
SELECT 'vista_resumen_creditos' AS vista, credito_id, total_ordinario, total_pagado_ordinario, saldo_ordinario_pendiente
FROM vista_resumen_creditos;
SELECT 'vista_cuotas_pendientes' AS vista, cuota_id, saldo_cuota FROM vista_cuotas_pendientes;

-- Muestra de verificaciones de integridad (cada bloque debe FALLAR y se captura).
DO $$
BEGIN
    BEGIN
        INSERT INTO cobradores(nombre_cobrador, username, password, rol)
        VALUES ('X', 'xx', '$2a$12$abcdefghijklmnopqrstuuvwxyzABCDEFGHIJKLMNOPQRSTUVWX12', 'OTRO');
        RAISE EXCEPTION 'FALLO: se permitio rol invalido';
    EXCEPTION WHEN check_violation THEN RAISE NOTICE 'OK: rol invalido rechazado'; END;

    BEGIN
        INSERT INTO cobradores(nombre_cobrador, username, password, rol)
        VALUES ('Y', 'yy_' || txid_current()::text, 'texto_plano', 'ADMIN');
        RAISE EXCEPTION 'FALLO: se permitio password no BCrypt';
    EXCEPTION WHEN check_violation THEN RAISE NOTICE 'OK: password no BCrypt rechazado'; END;
END $$;

ROLLBACK;
-- Fin de pruebas. Nada persiste.
