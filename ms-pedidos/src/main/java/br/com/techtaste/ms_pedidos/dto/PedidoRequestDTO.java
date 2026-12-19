package br.com.techtaste.ms_pedidos.dto;

import java.util.List;

import br.com.techtaste.ms_pedidos.model.ItemPedido;

public record PedidoRequestDTO(String cpf, List<ItemPedido> itens) {

}
