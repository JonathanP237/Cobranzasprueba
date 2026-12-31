package com.ud.cobranzas.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ud.cobranzas.model.dto.CarteraRequestDto;
import com.ud.cobranzas.model.dto.CarteraResponseDto;
import com.ud.cobranzas.model.dto.MovimientoRequestDto;
import com.ud.cobranzas.model.dto.MovimientoResponseDto;
import com.ud.cobranzas.model.dto.ReasignacionRequestDto;
import com.ud.cobranzas.model.dto.ReasignacionResponseDto;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.service.CarteraService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/carteras")
@RequiredArgsConstructor
public class CarteraController {

    private final CarteraService carteraService;

    // ---------- ADMIN ----------

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<CarteraResponseDto> crear(
            @Valid @RequestBody CarteraRequestDto req,
            @AuthenticationPrincipal CobradorEntity admin) {
        return ResponseEntity.status(HttpStatus.CREATED).body(carteraService.crear(req, admin));
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<CarteraResponseDto>> listarTodas() {
        return ResponseEntity.ok(carteraService.listarTodas());
    }

    @PostMapping("/{carteraId}/reasignacion")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ReasignacionResponseDto> reasignar(
            @PathVariable Integer carteraId,
            @Valid @RequestBody ReasignacionRequestDto req,
            @AuthenticationPrincipal CobradorEntity admin) {
        return ResponseEntity.ok(carteraService.reasignar(carteraId, req.nuevoCobradorId(), admin));
    }

    @PostMapping("/{carteraId}/aportes")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<MovimientoResponseDto> aportar(
            @PathVariable Integer carteraId,
            @Valid @RequestBody MovimientoRequestDto req,
            @AuthenticationPrincipal CobradorEntity admin) {
        return ResponseEntity.status(HttpStatus.CREATED).body(carteraService.registrarAporte(carteraId, req, admin));
    }

    @PostMapping("/{carteraId}/retiros")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<MovimientoResponseDto> retirar(
            @PathVariable Integer carteraId,
            @Valid @RequestBody MovimientoRequestDto req,
            @AuthenticationPrincipal CobradorEntity admin) {
        return ResponseEntity.status(HttpStatus.CREATED).body(carteraService.registrarRetiro(carteraId, req, admin));
    }

    // ---------- COBRADOR / común (pertenencia validada en el servicio) ----------

    @GetMapping("/mias")
    @PreAuthorize("hasRole('COBRADOR')")
    public ResponseEntity<List<CarteraResponseDto>> misCarteras(
            @AuthenticationPrincipal CobradorEntity cobrador) {
        return ResponseEntity.ok(carteraService.listarPropias(cobrador));
    }

    @GetMapping("/{carteraId}")
    public ResponseEntity<CarteraResponseDto> resumen(
            @PathVariable Integer carteraId,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.ok(carteraService.resumen(carteraId, usuario));
    }

    @GetMapping("/{carteraId}/movimientos")
    public ResponseEntity<List<MovimientoResponseDto>> movimientos(
            @PathVariable Integer carteraId,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.ok(carteraService.movimientos(carteraId, usuario));
    }

    @GetMapping("/{carteraId}/reasignaciones")
    public ResponseEntity<List<ReasignacionResponseDto>> reasignaciones(
            @PathVariable Integer carteraId,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.ok(carteraService.historialReasignaciones(carteraId, usuario));
    }
}
