package com.ud.cobranzas.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ud.cobranzas.model.dto.AuthResponseDto;
import com.ud.cobranzas.model.dto.LoginRequestDto;
import com.ud.cobranzas.model.dto.UsuarioActualDto;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.service.AuthService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public ResponseEntity<AuthResponseDto> login(@Valid @RequestBody LoginRequestDto request) {
        return ResponseEntity.ok(authService.login(request));
    }

    @GetMapping("/me")
    public ResponseEntity<UsuarioActualDto> me(@AuthenticationPrincipal CobradorEntity cobrador) {
        return ResponseEntity.ok(new UsuarioActualDto(
                cobrador.getId(),
                cobrador.getUsername(),
                cobrador.getNombreCobrador(),
                cobrador.getRol()));
    }
}
