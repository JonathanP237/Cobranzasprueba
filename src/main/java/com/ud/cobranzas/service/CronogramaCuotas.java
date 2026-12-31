package com.ud.cobranzas.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.ud.cobranzas.exception.ApiException;

/**
 * Genera las fechas de vencimiento de las cuotas según la frecuencia.
 * - DIARIA: 24 cuotas, un día de cobro cada día hábil EXCLUYENDO SOLO domingos
 *   (los festivos SÍ son días válidos). Primer día = día siguiente al registro.
 * - SEMANAL: 4 cuotas cada 7 días; QUINCENAL: 2 cada 15 días; MENSUAL: 1 a un mes.
 *   Estas frecuencias permiten domingos y festivos.
 */
@Component
public class CronogramaCuotas {

    public int numeroCuotas(String frecuencia) {
        return switch (frecuencia) {
            case "DIARIA" -> 24;
            case "SEMANAL" -> 4;
            case "QUINCENAL" -> 2;
            case "MENSUAL" -> 1;
            default -> throw ApiException.conflict("INVALID_STATE", "Frecuencia de pago no válida.");
        };
    }

    public List<LocalDate> fechasVencimiento(LocalDate fechaInicio, String frecuencia) {
        return switch (frecuencia) {
            case "DIARIA" -> fechasDiarias(fechaInicio, 24);
            case "SEMANAL" -> fechasPeriodicas(fechaInicio, 7, 4);
            case "QUINCENAL" -> fechasPeriodicas(fechaInicio, 15, 2);
            case "MENSUAL" -> List.of(fechaInicio.plusMonths(1));
            default -> throw ApiException.conflict("INVALID_STATE", "Frecuencia de pago no válida.");
        };
    }

    // 24 días de cobro, empezando el día siguiente al registro, saltando domingos.
    private List<LocalDate> fechasDiarias(LocalDate fechaInicio, int n) {
        List<LocalDate> fechas = new ArrayList<>(n);
        LocalDate d = fechaInicio;
        while (fechas.size() < n) {
            d = d.plusDays(1);
            if (d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                fechas.add(d);
            }
        }
        return fechas;
    }

    private List<LocalDate> fechasPeriodicas(LocalDate fechaInicio, int periodoDias, int n) {
        List<LocalDate> fechas = new ArrayList<>(n);
        for (int i = 1; i <= n; i++) {
            fechas.add(fechaInicio.plusDays((long) periodoDias * i));
        }
        return fechas;
    }
}
