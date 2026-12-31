package com.ud.cobranzas.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ud.cobranzas.exception.ApiException;
import com.ud.cobranzas.model.dto.ClienteRequestDto;
import com.ud.cobranzas.model.dto.ClienteResponseDto;
import com.ud.cobranzas.model.entity.CarteraEntity;
import com.ud.cobranzas.model.entity.ClienteEntity;
import com.ud.cobranzas.model.entity.CobradorEntity;
import com.ud.cobranzas.repository.CarteraRepository;
import com.ud.cobranzas.repository.ClienteRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ClienteService {

    private final ClienteRepository clienteRepository;
    private final CarteraRepository carteraRepository;
    private final AutorizacionCartera autorizacion;

    @Transactional
    public ClienteResponseDto crear(ClienteRequestDto req, CobradorEntity usuario) {
        CarteraEntity cartera = carteraRepository.findById(req.carteraId())
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));
        autorizacion.exigirAccesoCartera(usuario, cartera);

        ClienteEntity cliente = clienteRepository.save(ClienteEntity.builder()
                .cartera(cartera)
                .nombreCliente(req.nombreCliente().trim())
                .telefonoCliente(req.telefonoCliente().trim())
                .direccion(req.direccion().trim())
                .build());

        return toDto(cliente);
    }

    @Transactional(readOnly = true)
    public List<ClienteResponseDto> listarPorCartera(Integer carteraId, CobradorEntity usuario) {
        CarteraEntity cartera = carteraRepository.findById(carteraId)
                .orElseThrow(() -> ApiException.notFound("CARTERA_NOT_FOUND", "Cartera no encontrada."));
        autorizacion.exigirAccesoCartera(usuario, cartera);
        return clienteRepository.findByCartera_IdOrderByNombreClienteAsc(carteraId)
                .stream().map(this::toDto).toList();
    }

    private ClienteResponseDto toDto(ClienteEntity c) {
        return new ClienteResponseDto(
                c.getId(), c.getCartera().getId(), c.getNombreCliente(),
                c.getTelefonoCliente(), c.getDireccion());
    }
}
