-- ============================================================================
-- 99_seed_dev.sql  — DATOS DE DESARROLLO (SOLO entorno local/dev)
-- NO forma parte del DDL base. NO ejecutar en entornos reales.
-- Requisitos: 01_ddl_esquema.sql aplicado sobre una base limpia.
-- Inserta: 1 ADMIN, 2 COBRADOR, carteras con saldo, clientes con direccion real
-- y creditos de ejemplo, de forma idempotente por 'username' / nombres.
--
-- CONTRASENAS DE DESARROLLO (hashes BCrypt reales, factor 12, generados con el
-- PasswordEncoder de la app). SOLO para entorno local:
--   admin      -> admin123
--   cobrador1  -> cobrador123
--   cobrador2  -> cobrador123
-- Para cambiarlas, regenerar el hash con BCryptPasswordEncoder(12).encode("...")
-- y reemplazar el valor; la columna exige formato BCrypt (chk_cobrador_password_bcrypt).
-- ============================================================================
BEGIN;

-- --- Usuarios -------------------------------------------------------------
INSERT INTO cobradores (nombre_cobrador, telefono_cobrador, username, password, rol)
VALUES
  ('Administrador Dev', '3000000001', 'admin',
   '$2a$12$twUml5dg5ySXGgoRqDhasO5OiBHez6Sju2QLujA3YxTQR8gP1sh9y', 'ADMIN'),
  ('Cobrador Uno', '3000000002', 'cobrador1',
   '$2a$12$/uma0O34z4o51enuE3GLz.AJwdMsq6Mp.ht787O7ZtZPY64bIrTiK', 'COBRADOR'),
  ('Cobrador Dos', '3000000003', 'cobrador2',
   '$2a$12$wsWy/PmSIRuVuF16Q6vDFOml5YfrbtfW5nZ1e3wRtyEoGXjjiuu12', 'COBRADOR')
ON CONFLICT (username) DO NOTHING;

-- --- Carteras (una por cobrador, con saldo) -------------------------------
INSERT INTO carteras (cobrador_id, nombre, capital_inicial, saldo_disponible)
SELECT c.id, 'Cartera ' || c.nombre_cobrador, 5000000, 5000000
FROM cobradores c
WHERE c.username IN ('cobrador1', 'cobrador2')
  AND NOT EXISTS (SELECT 1 FROM carteras x WHERE x.cobrador_id = c.id);

-- Historial de asignacion inicial de cada cartera.
INSERT INTO cartera_reasignaciones (cartera_id, cobrador_anterior_id, cobrador_nuevo_id, admin_id)
SELECT ca.id, NULL, ca.cobrador_id, (SELECT id FROM cobradores WHERE username = 'admin')
FROM carteras ca
WHERE NOT EXISTS (SELECT 1 FROM cartera_reasignaciones r WHERE r.cartera_id = ca.id);

-- --- Clientes con direccion real ------------------------------------------
INSERT INTO clientes (cartera_id, nombre_cliente, telefono_cliente, direccion)
SELECT ca.id, 'Cliente Demo A', '3100000001', 'Carrera 10 # 20-30, Bogota'
FROM carteras ca JOIN cobradores c ON c.id = ca.cobrador_id
WHERE c.username = 'cobrador1'
  AND NOT EXISTS (SELECT 1 FROM clientes cl WHERE cl.cartera_id = ca.id AND cl.nombre_cliente = 'Cliente Demo A');

INSERT INTO clientes (cartera_id, nombre_cliente, telefono_cliente, direccion)
SELECT ca.id, 'Cliente Demo B', '3100000002', 'Calle 45 # 12-05, Medellin'
FROM carteras ca JOIN cobradores c ON c.id = ca.cobrador_id
WHERE c.username = 'cobrador2'
  AND NOT EXISTS (SELECT 1 FROM clientes cl WHERE cl.cartera_id = ca.id AND cl.nombre_cliente = 'Cliente Demo B');

-- --- Credito de ejemplo (capital 1.000.000, quincenal, 2 cuotas de 600.000) --
-- Desembolso: descuenta solo el capital del saldo disponible + movimiento.
DO $$
DECLARE
    v_cliente INTEGER;
    v_cartera INTEGER;
    v_cob INTEGER;
    v_credito INTEGER;
BEGIN
    SELECT cl.id, cl.cartera_id, ca.cobrador_id
      INTO v_cliente, v_cartera, v_cob
    FROM clientes cl JOIN carteras ca ON ca.id = cl.cartera_id
    WHERE cl.nombre_cliente = 'Cliente Demo A'
    LIMIT 1;

    IF v_cliente IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM creditos WHERE cliente_id = v_cliente) THEN
        INSERT INTO creditos(cliente_id, cartera_id, capital, total_ordinario,
                             frecuencia_pago, fecha_inicio, fecha_fin)
        VALUES (v_cliente, v_cartera, 1000000, 1200000, 'QUINCENAL',
                CURRENT_DATE, CURRENT_DATE + 30)
        RETURNING id INTO v_credito;

        INSERT INTO cuotas(credito_id, numero_cuota, monto_cuota, fecha_vencimiento)
        VALUES (v_credito, 1, 600000, CURRENT_DATE + 15),
               (v_credito, 2, 600000, CURRENT_DATE + 30);

        UPDATE carteras SET saldo_disponible = saldo_disponible - 1000000 WHERE id = v_cartera;
        INSERT INTO movimientos_cartera(cartera_id, tipo, direccion, monto, credito_id, creado_por_id, descripcion)
        VALUES (v_cartera, 'DESEMBOLSO', 'SALIDA', 1000000, v_credito, v_cob, 'Desembolso credito demo');
    END IF;
END $$;

COMMIT;
-- Fin del seed de desarrollo.
