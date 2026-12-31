package com.ud.cobranzas.service;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.AuthResponseDto;
import com.ud.cobranzas.model.dto.LoginRequestDto;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.repository.CobradorRepository;
import com.ud.cobranzas.security.JwtService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final CobradorRepository cobradorRepository;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;

    public AuthResponseDto login(LoginRequestDto request) {
        // Mensaje unico para no exponer si el usuario existe (anti-enumeracion).
        final String credencialesInvalidas = "Credenciales inválidas.";

        if (request.getUsername() == null || request.getPassword() == null) {
            throw ApiException.unauthorized(credencialesInvalidas);
        }

        CobradorEntity cobrador = cobradorRepository
                .findByUsername(request.getUsername().trim().toLowerCase())
                .orElseThrow(() -> ApiException.unauthorized(credencialesInvalidas));

        // Usuario inactivo o contraseña incorrecta devuelven el MISMO 401.
        if (!Boolean.TRUE.equals(cobrador.getActivo())
                || !passwordEncoder.matches(request.getPassword(), cobrador.getPassword())) {
            throw ApiException.unauthorized(credencialesInvalidas);
        }

        String token = jwtService.generateToken(
                cobrador.getId(), cobrador.getUsername(),
                cobrador.getNombreCobrador(), cobrador.getRol());

        return AuthResponseDto.builder()
                .token(token)
                .cobradorId(cobrador.getId())
                .username(cobrador.getUsername())
                .nombreCobrador(cobrador.getNombreCobrador())
                .rol(cobrador.getRol())
                .build();
    }
}
