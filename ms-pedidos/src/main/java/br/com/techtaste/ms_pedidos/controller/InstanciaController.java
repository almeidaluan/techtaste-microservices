package br.com.techtaste.ms_pedidos.controller;

import java.util.Map;

import org.springframework.cloud.client.serviceregistry.Registration;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// Endpoint de teste: mostra qual instância respondeu a chamada.
@RestController
public class InstanciaController {

    private final Registration registration;
    private final Environment environment;

    public InstanciaController(Registration registration, Environment environment) {
        this.registration = registration;
        this.environment = environment;
    }

    @GetMapping("/instancia")
    public Map<String, String> instancia() {
        return Map.of(
                "instanceId", registration.getInstanceId(),
                "porta", environment.getProperty("local.server.port", "?"));
    }
}
