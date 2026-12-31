package com.ud.cobranzas.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ud.cobranzas.model.dto.CarteraResponseDto;
import com.ud.cobranzas.model.dto.ClienteMorosoDto;
import com.ud.cobranzas.model.dto.CreditoResponseDto;
import com.ud.cobranzas.model.dto.MovimientoResponseDto;
import com.ud.cobranzas.model.dto.PagoDiaDto;
import com.ud.cobranzas.model.dto.ReasignacionResponseDto;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.service.ReportesService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/reportes")
@RequiredArgsConstructor
public class ReportesController {

    private final ReportesService reportesService;

    // COBRADOR (sus carteras) y ADMIN (todas, con filtros).

    @GetMapping("/clientes-morosos")
    public ResponseEntity<List<ClienteMorosoDto>> clientesMorosos(
            @RequestParam(required = false) Integer cobradorId,
            @RequestParam(required = false) Integer carteraId,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.ok(reportesService.clientesMorosos(usuario, cobradorId, carteraId));
    }

    @GetMapping("/pagos-dia")
    public ResponseEntity<List<PagoDiaDto>> pagosDia(
            @RequestParam(required = false) Integer cobradorId,
            @RequestParam(required = false) Integer carteraId,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.ok(reportesService.pagosDia(usuario, cobradorId, carteraId));
    }

    @GetMapping("/creditos")
    public ResponseEntity<List<CreditoResponseDto>> creditos(
            @RequestParam(required = false) Integer cobradorId,
            @RequestParam(required = false) Integer carteraId,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.ok(reportesService.creditos(usuario, cobradorId, carteraId));
    }

    // ADMIN (vistas globales).

    @GetMapping("/carteras")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<CarteraResponseDto>> carteras(
            @RequestParam(required = false) Integer cobradorId,
            @RequestParam(required = false) Integer carteraId,
            @AuthenticationPrincipal CobradorEntity admin) {
        return ResponseEntity.ok(reportesService.estadoCarteras(admin, cobradorId, carteraId));
    }

    @GetMapping("/movimientos")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<MovimientoResponseDto>> movimientos(
            @RequestParam(required = false) Integer cobradorId,
            @RequestParam(required = false) Integer carteraId,
            @AuthenticationPrincipal CobradorEntity admin) {
        return ResponseEntity.ok(reportesService.movimientos(admin, cobradorId, carteraId));
    }

    @GetMapping("/reasignaciones")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<ReasignacionResponseDto>> reasignaciones(
            @RequestParam(required = false) Integer cobradorId,
            @RequestParam(required = false) Integer carteraId,
            @AuthenticationPrincipal CobradorEntity admin) {
        return ResponseEntity.ok(reportesService.reasignaciones(admin, cobradorId, carteraId));
    }
}
