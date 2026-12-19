package br.com.techtaste.ms_cliente_teste.client;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;

@Service
public class PedidosClient {

    private static final Logger log = LoggerFactory.getLogger(PedidosClient.class);

    private final RestClient restClient;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    public PedidosClient(RestClient.Builder builder,
                         CircuitBreakerFactory<?, ?> circuitBreakerFactory,
                         RetryRegistry retryRegistry) {
        this.restClient = builder.build();
        // "ms-pedidos" liga cada um à sua configuração em resilience4j.*.instances.ms-pedidos
        this.circuitBreaker = circuitBreakerFactory.create("ms-pedidos");
        this.retry = retryRegistry.retry("ms-pedidos");

        // Log de cada nova tentativa, mostrando quanto tempo (com jitter) ele vai esperar
        this.retry.getEventPublisher().onRetry(evento -> log.warn(
                "Retry ms-pedidos: tentativa {} falhou ({}), aguardando {} ms para tentar de novo",
                evento.getNumberOfRetryAttempts(),
                evento.getLastThrowable().getClass().getSimpleName(),
                evento.getWaitInterval().toMillis()));
    }

    public Map<String, String> buscarInstancia() {
        return circuitBreaker.run(
                // Retry por dentro: tenta até 3 vezes antes de contar 1 falha no circuito
                () -> retry.executeSupplier(() -> restClient.get()
                        .uri("http://ms-pedidos/instancia")
                        .retrieve()
                        .body(new ParameterizedTypeReference<Map<String, String>>() {})),
                // fallback: usado quando todas as tentativas falham OU o circuito está aberto
                erro -> Map.of(
                        "fallback", "ms-pedidos indisponível, tente novamente em instantes",
                        "motivo", erro.getClass().getSimpleName()));
    }
}
