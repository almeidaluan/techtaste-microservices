package br.com.techtaste.ms_pedidos.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import br.com.techtaste.ms_pedidos.model.Pedido;

public interface PedidoRepository extends JpaRepository<Pedido, UUID> {
}
