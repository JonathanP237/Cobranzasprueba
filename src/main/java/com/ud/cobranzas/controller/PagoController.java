package com.ud.cobranzas.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ud.cobranzas.model.dto.AnulacionRequestDto;
import com.ud.cobranzas.model.dto.AnulacionResponseDto;
import com.ud.cobranzas.model.dto.PagoRequestDto;
import com.ud.cobranzas.model.dto.PagoResponseDto;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.service.AnulacionService;
import com.ud.cobranzas.service.PagoService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/pagos")
@RequiredArgsConstructor
public class PagoController {

    private final PagoService pagoService;
    private final AnulacionService anulacionService;

    /** Solo COBRADOR; la pertenencia a la cartera se valida en el servicio. */
    @PostMapping
    @PreAuthorize("hasRole('COBRADOR')")
    public ResponseEntity<PagoResponseDto> registrar(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PagoRequestDto req,
            @AuthenticationPrincipal CobradorEntity cobrador) {
        UUID key;
        try {
            key = UUID.fromString(idempotencyKey);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Idempotency-Key debe ser un UUID válido.");
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(pagoService.registrarPago(key, req, cobrador));
    }

    /** Anulación de una operación de pago. Exclusivo ADMIN. */
    @PostMapping("/{operacionId}/anular")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<AnulacionResponseDto> anular(
            @PathVariable Integer operacionId,
            @Valid @RequestBody AnulacionRequestDto req,
            @AuthenticationPrincipal CobradorEntity admin) {
        return ResponseEntity.ok(anulacionService.anular(operacionId, req.motivo(), admin));
    }
}
