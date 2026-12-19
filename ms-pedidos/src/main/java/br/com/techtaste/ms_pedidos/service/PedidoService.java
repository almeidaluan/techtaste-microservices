package br.com.techtaste.ms_pedidos.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import br.com.techtaste.ms_pedidos.dto.PedidoRequestDTO;
import br.com.techtaste.ms_pedidos.dto.PedidoResponseDTO;
import br.com.techtaste.ms_pedidos.model.Pedido;
import br.com.techtaste.ms_pedidos.model.Status;
import br.com.techtaste.ms_pedidos.repository.PedidoRepository;

@Service
public class PedidoService {

    private PedidoRepository pedidoRepository;

    public PedidoService(PedidoRepository pedidoRepository){
        this.pedidoRepository = pedidoRepository;
    }


    public PedidoResponseDTO cadastrarPedido(PedidoRequestDTO pedidoDto) { 
        
        Pedido pedido = new Pedido(); 
        BeanUtils.copyProperties(pedidoDto, pedido); 
        Status status = Status.AGUARDANDO_PAGAMENTO; 
        pedido.setStatus(status); 
        pedido.setData(LocalDate.now());
        pedido.calcularTotal();
        pedidoRepository.save(pedido);

        return new PedidoResponseDTO(pedido.getId(), pedido.getStatus(), 
                pedido.getCpf(), pedido.getItens(), pedido.getValorTotal(), 
                pedido.getData());
} 

public List<PedidoResponseDTO> obterTodos() { 
        return pedidoRepository.findAll().stream() 
                .map(pedido -> new PedidoResponseDTO(pedido.getId(), pedido.getStatus(), 
                        pedido.getCpf(), pedido.getItens(), pedido.getValorTotal(), 
                        pedido.getData())) 
                .collect(Collectors.toList()); 
    }

}
