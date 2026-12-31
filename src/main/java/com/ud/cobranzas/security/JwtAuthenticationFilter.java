package com.ud.cobranzas.security;

import java.io.IOException;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.repository.CobradorRepository;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private final JwtService jwtService;
    private final CobradorRepository cobradorRepository;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        final String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        final String jwt = authHeader.substring(7);

        try {
            final String username = jwtService.extractUsername(jwt);

            if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                CobradorEntity cobrador = cobradorRepository.findByUsername(username).orElse(null);

                if (cobrador != null && Boolean.TRUE.equals(cobrador.getActivo()) && jwtService.isTokenValid(jwt)) {
                    String authority = "ROLE_" + cobrador.getRol();   // ROLE_ADMIN / ROLE_COBRADOR
                    UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                            cobrador,
                            null,
                            List.of(new SimpleGrantedAuthority(authority)));
                    authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authToken);
                }
            }
        } catch (Exception e) {
            // No se autentica, pero se deja rastro para auditoría/diagnóstico.
            log.warn("Token JWT inválido o no procesable: {}", e.getMessage());
            log.debug("Detalle de la excepción de token", e);
        }

        filterChain.doFilter(request, response);
    }
}
