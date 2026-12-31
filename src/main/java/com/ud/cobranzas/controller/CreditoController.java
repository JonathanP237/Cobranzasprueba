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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ud.cobranzas.model.dto.CreditoRequestDto;
import com.ud.cobranzas.model.dto.CreditoResponseDto;
import com.ud.cobranzas.model.dto.DevolucionResponseDto;
import com.ud.cobranzas.model.dto.RefinanciacionRequestDto;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.service.CreditoService;
import com.ud.cobranzas.service.ProntoPagoService;
import com.ud.cobranzas.service.RefinanciacionService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/creditos")
@RequiredArgsConstructor
public class CreditoController {

    private final CreditoService creditoService;
    private final RefinanciacionService refinanciacionService;
    private final ProntoPagoService prontoPagoService;

    @PostMapping
    public ResponseEntity<CreditoResponseDto> crear(
            @Valid @RequestBody CreditoRequestDto req,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.status(HttpStatus.CREATED).body(creditoService.crear(req, usuario));
    }

    @GetMapping("/{creditoId}")
    public ResponseEntity<CreditoResponseDto> obtener(
            @PathVariable Integer creditoId,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.ok(creditoService.obtener(creditoId, usuario));
    }

    @GetMapping
    public ResponseEntity<List<CreditoResponseDto>> listarPorCartera(
            @RequestParam Integer carteraId,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.ok(creditoService.listarPorCartera(carteraId, usuario));
    }

    @PostMapping("/{creditoId}/refinanciar")
    public ResponseEntity<CreditoResponseDto> refinanciar(
            @PathVariable Integer creditoId,
            @Valid @RequestBody RefinanciacionRequestDto req,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(refinanciacionService.refinanciar(creditoId, req.frecuenciaPago(), usuario));
    }

    @PostMapping("/{creditoId}/pronto-pago")
    @PreAuthorize("hasRole('COBRADOR')")
    public ResponseEntity<DevolucionResponseDto> prontoPago(
            @PathVariable Integer creditoId,
            @AuthenticationPrincipal CobradorEntity cobrador) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(prontoPagoService.aplicar(creditoId, cobrador));
    }
}
