package com.ud.cobranzas.service;

import org.springframework.stereotype.Component;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;

/** Reglas de pertenencia de cartera: un COBRADOR solo opera sus carteras; ADMIN todas. */
@Component
public class AutorizacionCartera {

    public boolean esAdmin(CobradorEntity usuario) {
        return usuario != null && "ADMIN".equals(usuario.getRol());
    }

    /** Lanza 403 si el usuario (no ADMIN) no es el propietario de la cartera. */
    public void exigirAccesoCartera(CobradorEntity usuario, CarteraEntity cartera) {
        if (esAdmin(usuario)) {
            return;
        }
        if (usuario == null || cartera.getCobrador() == null
                || !cartera.getCobrador().getId().equals(usuario.getId())) {
            throw ApiException.forbidden("No tienes acceso a esta cartera.");
        }
    }
}
