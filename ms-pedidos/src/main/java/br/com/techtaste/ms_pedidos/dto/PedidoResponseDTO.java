package br.com.techtaste.ms_pedidos.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import br.com.techtaste.ms_pedidos.model.ItemPedido;
import br.com.techtaste.ms_pedidos.model.Status;

public record PedidoResponseDTO(UUID id, 
                                Status status, 
                                String cpf, 
                                List<ItemPedido> itens, 
                                BigDecimal valorTotal, 
                                LocalDate data) {
    
}
