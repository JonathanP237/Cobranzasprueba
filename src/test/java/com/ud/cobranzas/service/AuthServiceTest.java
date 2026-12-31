package com.ud.cobranzas.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.AuthResponseDto;
import com.ud.cobranzas.model.dto.LoginRequestDto;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.repository.CobradorRepository;
import com.ud.cobranzas.security.JwtService;

class AuthServiceTest {

    private final CobradorRepository cobradorRepository = mock(CobradorRepository.class);
    private final JwtService jwtService = mock(JwtService.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final AuthService authService = new AuthService(cobradorRepository, jwtService, passwordEncoder);

    private LoginRequestDto solicitud(String u, String p) {
        return LoginRequestDto.builder().username(u).password(p).build();
    }

    private CobradorEntity cobrador(boolean activo, String rol) {
        return CobradorEntity.builder()
                .id(1).username("admin").nombreCobrador("Admin")
                .password("$2a$12$hash").rol(rol).activo(activo).build();
    }

    @Test
    void loginValidoDevuelveTokenConRol() {
        when(cobradorRepository.findByUsername("admin")).thenReturn(Optional.of(cobrador(true, "ADMIN")));
        when(passwordEncoder.matches("secreta", "$2a$12$hash")).thenReturn(true);
        when(jwtService.generateToken(1, "admin", "Admin", "ADMIN")).thenReturn("token-xyz");

        AuthResponseDto res = authService.login(solicitud("Admin", "secreta"));

        assertEquals("token-xyz", res.getToken());
        assertEquals("ADMIN", res.getRol());
        assertEquals(1, res.getCobradorId());
    }

    @Test
    void usuarioInexistenteDevuelve401Unificado() {
        when(cobradorRepository.findByUsername("nadie")).thenReturn(Optional.empty());

        ApiException ex = assertThrows(ApiException.class, () -> authService.login(solicitud("nadie", "x")));

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatus());
        assertEquals("INVALID_CREDENTIALS", ex.getCode());
    }

    @Test
    void claveErroneaDevuelveElMismo401() {
        when(cobradorRepository.findByUsername("admin")).thenReturn(Optional.of(cobrador(true, "ADMIN")));
        when(passwordEncoder.matches("mala", "$2a$12$hash")).thenReturn(false);

        ApiException ex = assertThrows(ApiException.class, () -> authService.login(solicitud("admin", "mala")));

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatus());
        assertEquals("INVALID_CREDENTIALS", ex.getCode());
    }

    @Test
    void usuarioInactivoDevuelve401Unificado() {
        when(cobradorRepository.findByUsername("admin")).thenReturn(Optional.of(cobrador(false, "COBRADOR")));

        ApiException ex = assertThrows(ApiException.class, () -> authService.login(solicitud("admin", "secreta")));

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatus());
        assertEquals("INVALID_CREDENTIALS", ex.getCode());
    }
}
