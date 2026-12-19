package br.com.techtaste.ms_cliente_teste.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;

import br.com.techtaste.ms_cliente_teste.client.PedidosClient;

@RestController
public class CircuitBreakerController {

    private final PedidosClient pedidosClient;
    private final CircuitBreakerRegistry registry;

    public CircuitBreakerController(PedidosClient pedidosClient, CircuitBreakerRegistry registry) {
        this.pedidosClient = pedidosClient;
        this.registry = registry;
    }

    // Chama o ms-pedidos protegido pelo circuit breaker e mostra o estado do circuito.
    @GetMapping("/pedidos-protegido")
    public Map<String, Object> pedidosProtegido() {
        Map<String, Object> resposta = new LinkedHashMap<>();
        resposta.put("resposta", pedidosClient.buscarInstancia());
        resposta.putAll(estado());
        return resposta;
    }

    // Só mostra o estado atual do circuito.
    @GetMapping("/circuito")
    public Map<String, Object> estado() {
        CircuitBreaker cb = registry.circuitBreaker("ms-pedidos");
        CircuitBreaker.Metrics m = cb.getMetrics();
        Map<String, Object> estado = new LinkedHashMap<>();
        estado.put("circuito", cb.getState().name());
        estado.put("taxaDeFalha", m.getFailureRate() + "%");
        estado.put("chamadasComFalha", m.getNumberOfFailedCalls());
        estado.put("chamadasBloqueadas", m.getNumberOfNotPermittedCalls());
        return estado;
    }
}
