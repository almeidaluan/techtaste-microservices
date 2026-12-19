package br.com.techtaste.ms_cliente_teste.config;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpConfig {

    // @LoadBalanced: faz "http://ms-pedidos" ser trocado por uma instância
    // real (host:porta) da lista do Eureka, alternando entre elas.
    @Bean
    @LoadBalanced
    RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }
}
