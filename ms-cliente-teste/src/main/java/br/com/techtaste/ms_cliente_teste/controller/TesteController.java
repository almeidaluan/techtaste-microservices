package br.com.techtaste.ms_cliente_teste.controller;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

@RestController
public class TesteController {

    private final RestClient restClient;

    public TesteController(RestClient.Builder builder) {
        this.restClient = builder.build();
    }

    // Chama o ms-pedidos pelo NOME várias vezes e mostra qual instância respondeu cada chamada.
    @GetMapping("/teste")
    public List<Map<String, String>> teste(@RequestParam(defaultValue = "6") int vezes) {
        List<Map<String, String>> respostas = new ArrayList<>();
        for (int i = 0; i < vezes; i++) {
            respostas.add(restClient.get()
                    .uri("http://ms-pedidos/instancia")
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, String>>() {}));
        }
        return respostas;
    }
}
