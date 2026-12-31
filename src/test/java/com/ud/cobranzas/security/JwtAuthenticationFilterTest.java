package com.ud.cobranzas.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.repository.CobradorRepository;

import jakarta.servlet.FilterChain;

class JwtAuthenticationFilterTest {

    private final JwtService jwtService = mock(JwtService.class);
    private final CobradorRepository cobradorRepository = mock(CobradorRepository.class);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtService, cobradorRepository);

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private CobradorEntity cobrador(String rol) {
        return CobradorEntity.builder()
                .id(1).username("admin").nombreCobrador("Admin")
                .password("$2a$12$hash").rol(rol).activo(true).build();
    }

    @Test
    void tokenValidoAutenticaConAutoridadDeRol() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer tok");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        when(jwtService.extractUsername("tok")).thenReturn("admin");
        when(cobradorRepository.findByUsername("admin")).thenReturn(Optional.of(cobrador("ADMIN")));
        when(jwtService.isTokenValid("tok")).thenReturn(true);

        filter.doFilter(req, res, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals(true, auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")));
        verify(chain).doFilter(req, res);
    }

    @Test
    void sinCabeceraBearerNoAutenticaYContinua() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest();
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(chain).doFilter(req, res);
    }

    @Test
    void tokenInvalidoNoRompeLaCadena() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer malo");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        when(jwtService.extractUsername("malo")).thenThrow(new RuntimeException("firma inválida"));

        filter.doFilter(req, res, chain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(chain).doFilter(req, res);   // la cadena sigue; Spring responderá 401 en el endpoint
    }
}
