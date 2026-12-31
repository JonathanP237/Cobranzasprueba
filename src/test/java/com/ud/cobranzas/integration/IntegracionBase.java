package com.ud.cobranzas.integration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.ClienteEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.model.entity.CreditoEntity;
import com.ud.cobranzas.model.entity.CuotaEntity;
import com.ud.cobranzas.repository.CarteraReasignacionRepository;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.ClienteRepository;
import com.ud.cobranzas.repository.CobradorRepository;
import com.ud.cobranzas.repository.CreditoRepository;
import com.ud.cobranzas.repository.CuotaRepository;
import com.ud.cobranzas.repository.DevolucionProntoPagoRepository;
import com.ud.cobranzas.repository.MovimientoCarteraRepository;
import com.ud.cobranzas.repository.OperacionPagoRepository;
import com.ud.cobranzas.repository.PagoRepository;
import com.ud.cobranzas.service.CronogramaCuotas;

/**
 * Base de las pruebas de INTEGRACIÓN contra PostgreSQL real (cobranzas_v2).
 *
 * Se activa solo con RUN_INTEGRATION_TESTS=true; en shell limpio se OMITE, de modo
 * que `.\mvnw.cmd test` sigue pasando sin BD ni secretos.
 *
 * Aislamiento: cada prueba crea sus propios cobradores/carteras/créditos (con commits
 * reales, necesarios para las pruebas de concurrencia) y los elimina en @AfterEach en
 * orden inverso de FK mediante JdbcTemplate, sin tocar el seed base ni cobranzasprueba.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
abstract class IntegracionBase {

    @Autowired protected CobradorRepository cobradorRepository;
    @Autowired protected CarteraRepository carteraRepository;
    @Autowired protected CarteraReasignacionRepository reasignacionRepository;
    @Autowired protected ClienteRepository clienteRepository;
    @Autowired protected CreditoRepository creditoRepository;
    @Autowired protected CuotaRepository cuotaRepository;
    @Autowired protected OperacionPagoRepository operacionPagoRepository;
    @Autowired protected PagoRepository pagoRepository;
    @Autowired protected MovimientoCarteraRepository movimientoRepository;
    @Autowired protected DevolucionProntoPagoRepository devolucionRepository;
    @Autowired protected PasswordEncoder passwordEncoder;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected CronogramaCuotas cronograma;

    /** IDs creados por la prueba, para limpiarlos en orden inverso de FK. */
    private final List<Integer> carterasCreadas = new ArrayList<>();
    private final List<Integer> cobradoresCreados = new ArrayList<>();

    protected static final BigDecimal COP(long v) { return new BigDecimal(v).setScale(2); }

    /** Crea un cobrador con rol y contraseña conocida (BCrypt). username único >= 3. */
    protected CobradorEntity crearCobrador(String rol, String password) {
        String suf = UUID.randomUUID().toString().substring(0, 8);
        CobradorEntity c = cobradorRepository.save(CobradorEntity.builder()
                .nombreCobrador("IT " + rol + " " + suf)
                .telefonoCobrador("3000000000")
                .username(("it" + rol.toLowerCase().charAt(0) + suf))
                .password(passwordEncoder.encode(password))
                .rol(rol)
                .activo(true)
                .build());
        cobradoresCreados.add(c.getId());
        return c;
    }

    /** Crea una cartera con saldo disponible inicial, propiedad del cobrador dado. */
    protected CarteraEntity crearCartera(CobradorEntity due, long saldo) {
        CarteraEntity ca = carteraRepository.save(CarteraEntity.builder()
                .cobrador(due)
                .nombre("Cartera IT " + UUID.randomUUID().toString().substring(0, 6))
                .capitalInicial(COP(saldo))
                .saldoDisponible(COP(saldo))
                .build());
        carterasCreadas.add(ca.getId());
        return ca;
    }

    protected ClienteEntity crearCliente(CarteraEntity cartera) {
        return clienteRepository.save(ClienteEntity.builder()
                .cartera(cartera)
                .nombreCliente("Cliente IT")
                .telefonoCliente("3100000000")
                .direccion("Calle IT 1-23")
                .build());
    }

    /**
     * Crea un crédito ABIERTO directamente (sin pasar por el servicio) con el calendario
     * real. Descuenta el capital del saldo disponible para reflejar el desembolso.
     * Útil para montar escenarios de mora/refinanciación con fecha_fin en el pasado.
     */
    protected CreditoEntity crearCredito(CarteraEntity cartera, ClienteEntity cliente,
            long capital, String frecuencia, LocalDate fechaInicio) {
        BigDecimal cap = COP(capital);
        BigDecimal total = cap.multiply(new BigDecimal("1.20")).setScale(2);
        int n = cronograma.numeroCuotas(frecuencia);
        List<LocalDate> fechas = cronograma.fechasVencimiento(fechaInicio, frecuencia);
        LocalDate fechaFin = fechas.get(fechas.size() - 1);
        BigDecimal montoCuota = total.divide(BigDecimal.valueOf(n)).setScale(2);

        CreditoEntity cr = creditoRepository.save(CreditoEntity.builder()
                .cliente(cliente).cartera(cartera)
                .capital(cap).tasaInteres(new BigDecimal("20.00")).totalOrdinario(total)
                .frecuenciaPago(frecuencia).fechaInicio(fechaInicio).fechaFin(fechaFin)
                .estado("ABIERTO").moraPagada(BigDecimal.ZERO).build());

        List<CuotaEntity> cuotas = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            cuotas.add(CuotaEntity.builder().credito(cr).numeroCuota(i + 1)
                    .montoCuota(montoCuota).montoPagado(BigDecimal.ZERO)
                    .fechaVencimiento(fechas.get(i)).estado("PENDIENTE").build());
        }
        cuotaRepository.saveAll(cuotas);

        // Reflejar desembolso (solo capital) en el saldo disponible + movimiento DESEMBOLSO,
        // igual que haría CreditoService, para que los escenarios sean realistas.
        CarteraEntity ca = carteraRepository.findById(cartera.getId()).orElseThrow();
        ca.setSaldoDisponible(ca.getSaldoDisponible().subtract(cap));
        carteraRepository.save(ca);
        movimientoRepository.save(com.ud.cobranzas.model.entity.MovimientoCarteraEntity.builder()
                .cartera(ca).tipo("DESEMBOLSO").direccion("SALIDA").monto(cap)
                .credito(cr).creadoPor(cartera.getCobrador())
                .descripcion("Desembolso IT crédito #" + cr.getId()).build());
        return cr;
    }

    /** Limpia TODO lo que crearon las carteras/cobradores de esta prueba (orden FK inverso). */
    @AfterEach
    void limpiar() {
        Deque<Integer> carteras = new ArrayDeque<>(carterasCreadas);
        for (Integer carteraId : carteras) {
            // Movimientos: primero los ANULACION (referencian otros movimientos), luego el resto.
            jdbc.update("DELETE FROM movimientos_cartera WHERE cartera_id = ? AND tipo = 'ANULACION'", carteraId);
            jdbc.update("DELETE FROM movimientos_cartera WHERE cartera_id = ?", carteraId);
            // Pagos y operaciones de los créditos de la cartera.
            jdbc.update("""
                    DELETE FROM pagos WHERE operacion_pago_id IN
                      (SELECT op.id FROM operaciones_pago op
                        JOIN creditos c ON c.id = op.credito_id WHERE c.cartera_id = ?)
                    """, carteraId);
            jdbc.update("""
                    DELETE FROM devoluciones_pronto_pago WHERE credito_id IN
                      (SELECT id FROM creditos WHERE cartera_id = ?)
                    """, carteraId);
            jdbc.update("""
                    DELETE FROM operaciones_pago WHERE credito_id IN
                      (SELECT id FROM creditos WHERE cartera_id = ?)
                    """, carteraId);
            jdbc.update("""
                    DELETE FROM cuotas WHERE credito_id IN
                      (SELECT id FROM creditos WHERE cartera_id = ?)
                    """, carteraId);
            // Créditos: primero los sucesores (credito_origen_id) para respetar la auto-FK.
            jdbc.update("DELETE FROM creditos WHERE cartera_id = ? AND credito_origen_id IS NOT NULL", carteraId);
            jdbc.update("DELETE FROM creditos WHERE cartera_id = ?", carteraId);
            jdbc.update("DELETE FROM clientes WHERE cartera_id = ?", carteraId);
            jdbc.update("DELETE FROM cartera_reasignaciones WHERE cartera_id = ?", carteraId);
            jdbc.update("DELETE FROM carteras WHERE id = ?", carteraId);
        }
        for (Integer cobId : cobradoresCreados) {
            jdbc.update("DELETE FROM cobradores WHERE id = ?", cobId);
        }
        carterasCreadas.clear();
        cobradoresCreados.clear();
    }

    // Consultas directas a BD para aserciones precisas.
    protected long contarMovimientos(Integer carteraId, String tipo) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM movimientos_cartera WHERE cartera_id = ? AND tipo = ?",
                Long.class, carteraId, tipo);
    }

    protected long contarMovimientosAnulacionConRevertido(Integer carteraId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM movimientos_cartera WHERE cartera_id = ? AND tipo = 'ANULACION' AND movimiento_revertido_id IS NOT NULL",
                Long.class, carteraId);
    }

    protected BigDecimal saldoCartera(Integer carteraId) {
        return jdbc.queryForObject("SELECT saldo_disponible FROM carteras WHERE id = ?", BigDecimal.class, carteraId);
    }
}
