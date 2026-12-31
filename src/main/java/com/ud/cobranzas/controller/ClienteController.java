package com.ud.cobranzas.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ud.cobranzas.model.dto.ClienteRequestDto;
import com.ud.cobranzas.model.dto.ClienteResponseDto;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.service.ClienteService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/clientes")
@RequiredArgsConstructor
public class ClienteController {

    private final ClienteService clienteService;

    @PostMapping
    public ResponseEntity<ClienteResponseDto> crear(
            @Valid @RequestBody ClienteRequestDto req,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.status(HttpStatus.CREATED).body(clienteService.crear(req, usuario));
    }

    @GetMapping
    public ResponseEntity<List<ClienteResponseDto>> listarPorCartera(
            @RequestParam Integer carteraId,
            @AuthenticationPrincipal CobradorEntity usuario) {
        return ResponseEntity.ok(clienteService.listarPorCartera(carteraId, usuario));
    }
}
