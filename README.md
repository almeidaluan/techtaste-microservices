# TechTaste — Microsserviços com Spring Cloud

Projeto de estudo de arquitetura de microsserviços com **Spring Boot** e **Spring Cloud**: configuração centralizada com o **Spring Cloud Config**, service discovery com **Eureka**, load balancing client-side com o **Spring Cloud LoadBalancer**, roteamento com o **Spring Cloud Gateway** e resiliência com **Resilience4j** (circuit breaker, retry com jitter e time limiter).

## Sumário

- [Arquitetura](#arquitetura)
- [Stack e versões](#stack-e-versões)
- [Projetos](#projetos)
  - [config-server](#config-server--configuração-centralizada)
  - [service-registry](#service-registry--eureka-server)
  - [ms-pedidos](#ms-pedidos--serviço-de-pedidos)
  - [api-gateway](#api-gateway--porta-de-entrada)
  - [ms-cliente-teste](#ms-cliente-teste--cliente-com-load-balancing-e-resiliência)
- [Como rodar](#como-rodar)
- [Testes](#testes)
- [Cenário de exemplo: circuit breaker + retry com jitter](#cenário-de-exemplo-circuit-breaker--retry-com-jitter)
- [Conceitos](#conceitos)
- [Problemas comuns](#problemas-comuns)

---

## Arquitetura

```mermaid
flowchart TB
    user(["Navegador / Postman"])

    subgraph chamadores["Quem chama o ms-pedidos"]
        direction LR
        gw["api-gateway :8082<br/>(entrada externa)"]
        cli["ms-cliente-teste :8090<br/>(serviço interno)"]
    end

    subgraph pedidos["ms-pedidos · porta aleatória"]
        direction LR
        a["instância A"]
        b["instância B"]
    end

    eureka[("service-registry<br/>Eureka :8081")]
    db[("PostgreSQL")]
    config[["config-server :8888<br/>(configurações de todas as apps)"]]

    user -->|"GET /ms-pedidos/..."| gw
    gw -->|"lb://ms-pedidos<br/>(rota criada pelo discovery locator)"| pedidos
    cli -->|"http://ms-pedidos<br/>(load balancer pelo @LoadBalanced)"| pedidos
    pedidos --> db

    pedidos -. "registra + heartbeat" .-> eureka
    chamadores -. "consulta a lista" .-> eureka

    config == "entrega a config ao subir" ==> chamadores
    config ==> pedidos
    config ==> eureka
```

**Como ler o diagrama:**
- **Setas cheias** são o caminho das **requisições**. Elas vão direto para uma instância do `ms-pedidos`, sem passar pelo Eureka.
- **Setas tracejadas** são o **service discovery**: as instâncias se registram e mandam heartbeat, e quem chama consulta a lista de onde elas estão.
- **Setas grossas** são a **configuração centralizada**: ao subir, cada app (inclusive o Eureka) busca as suas configurações no `config-server`, que entrega o arquivo de cada uma. Por isso ele é o primeiro a subir.
- **Os dois chamadores usam load balancer** (Spring Cloud LoadBalancer, round-robin), mas indicam isso de formas diferentes:
  - **api-gateway:** a rota `lb://ms-pedidos` não está escrita em nenhum arquivo. Ela é **criada automaticamente** pelo *discovery locator* (`spring.cloud.gateway.server.webflux.discovery.locator.enabled=true`), uma para cada serviço registrado no Eureka. O esquema `lb://` é o que manda o gateway resolver o nome pelo load balancer.
  - **ms-cliente-teste:** usa uma URL `http://` comum; quem liga o load balancer é a anotação `@LoadBalanced` no `RestClient.Builder`.

- **Config server** é o "cofre de configurações": porta, endereço do Eureka, regras do Resilience4j etc. ficam num só lugar, e cada app guarda localmente só o próprio nome e o endereço do config server.
- **Eureka** é a "lista telefônica": cada serviço se registra nele ao subir e manda um sinal de vida (heartbeat) a cada 30 s. Ele **não fica no caminho das requisições**, só informa onde as instâncias estão.
- **Quem chama escolhe a instância** (client-side load balancing): o gateway e o `ms-cliente-teste` consultam o Eureka e alternam entre as instâncias do `ms-pedidos` em round-robin.
- **De fora** (navegador, Postman, front-end), a entrada é o **api-gateway**.
- **Entre serviços**, a chamada usa o **nome** do serviço (`http://ms-pedidos/...`), nunca host:porta.

## Stack e versões

| Tecnologia | Versão | Usada em |
|---|---|---|
| Java | 25 | todos |
| Spring Boot | 4.2.1 | todos |
| Spring Cloud | 2026.0.1 | todos |
| Spring Cloud Config (server/client) | 5.1.1 | config-server / todas as apps |
| Spring Cloud Netflix Eureka (server/client) | 5.1.x | todos |
| Spring Cloud Gateway (WebFlux) | 5.1.1 | api-gateway |
| Spring Cloud LoadBalancer | 5.1.x | vem junto com o Eureka client |
| Resilience4j | 2.4.0 | ms-cliente-teste |
| PostgreSQL + Spring Data JPA | — | ms-pedidos |
| Maven Wrapper | — | todos (`./mvnw`) |

Pacote base de todos os projetos: `br.com.techtaste`. O Java não aceita hífen em nome de pacote, então `api-gateway` vira `api_gateway`, `ms-pedidos` vira `ms_pedidos`, e assim por diante.

## Projetos

| Projeto | Porta | Papel |
|---|---|---|
| `config-server` | 8888 | Spring Cloud Config Server (configuração centralizada) |
| `service-registry` | 8081 | Eureka Server (service discovery) |
| `ms-pedidos` | aleatória (`0`) | Serviço de negócio (pedidos), roda com várias instâncias |
| `api-gateway` | 8082 | Porta de entrada para clientes externos |
| `ms-cliente-teste` | 8090 | Cliente interno de exemplo: load balancing, circuit breaker e retry |

---

### config-server — configuração centralizada

Guarda as configurações de **todas** as apps num lugar só. Ao subir, cada app pergunta ao config server "quais são as minhas configurações?" e recebe o arquivo dela mais o arquivo compartilhado.

**Dependência:** `spring-cloud-config-server`

**Classe de start:** anotada com `@EnableConfigServer`.

**`application.yaml`**
```yaml
spring:
  application:
    name: config-server
  profiles:
    active: native                          # lê as configurações de arquivos locais (não de um repositório Git)
  cloud:
    config:
      server:
        native:
          search-locations: classpath:/config   # pasta src/main/resources/config

server:
  port: 8888                                # porta padrão do Spring Cloud Config
```

**Onde ficam as configurações:** `config-server/src/main/resources/config/`

| Arquivo | Vale para |
|---|---|
| `application.yaml` | **Todas** as apps (configuração compartilhada: endereço do Eureka) |
| `service-registry.yaml` | `service-registry` |
| `ms-pedidos.yaml` | `ms-pedidos` |
| `api-gateway.yaml` | `api-gateway` |
| `ms-cliente-teste.yaml` | `ms-cliente-teste` |

O config server escolhe o arquivo pelo **`spring.application.name`** da app que pediu. Se a mesma propriedade estiver nos dois, o arquivo da app **vence** o compartilhado.

**Compartilhado (`config/application.yaml`)**
```yaml
eureka:
  client:
    service-url:
      defaultZone: http://localhost:8081/eureka
```

**Como cada app usa o config server.** Todas as apps ganharam a dependência `spring-cloud-starter-config`, e o arquivo local ficou só com o nome e o endereço do config server:
```properties
spring.application.name=api-gateway
spring.config.import=configserver:http://localhost:8888
```
O import **não** é `optional:`. Se o config server estiver fora do ar, a app **não sobe**, em vez de subir com configurações erradas (porta, Eureka...).

**Ver o que uma app recebe:** `GET http://localhost:8888/<app>/default`
```bash
curl -s http://localhost:8888/ms-pedidos/default | python3 -m json.tool
```
A resposta lista as fontes na ordem de prioridade: `ms-pedidos.yaml` e depois `application.yaml`.

**Observações:**
- O perfil **`native`** lê arquivos de dentro do próprio projeto. É o mais simples para estudo, mas mudar uma configuração exige gerar o jar e reiniciar o config server. Em produção, o comum é o backend **Git**: as configurações ficam num repositório e o config server lê de lá, com histórico e revisão de cada mudança:
  ```yaml
  spring:
    cloud:
      config:
        server:
          git:
            uri: https://github.com/<usuario>/<repo-de-configs>
  ```
- As apps leem a configuração **ao subir**. Depois de mudar um arquivo no config server, reinicie as apps afetadas. Para atualizar sem reiniciar, existem o `@RefreshScope` com o Actuator e o Spring Cloud Bus, que não estão neste projeto.
- **Segredos não vão para o config server.** A senha do banco continua no `.env` local do `ms-pedidos`; o config server guarda só o *placeholder* `${DB_PASSWORD}`.

---

### service-registry — Eureka Server

Servidor de descoberta de serviços. Guarda quais instâncias existem, onde estão e se continuam vivas.

**Dependências:** `spring-cloud-starter-netflix-eureka-server` e `spring-cloud-starter-config`

**Classe de start:** anotada com `@EnableEurekaServer`.

**Local (`application.properties`)**
```properties
spring.application.name=service-registry
spring.config.import=configserver:http://localhost:8888
```

**Central (`config-server/.../config/service-registry.yaml`)**
```yaml
server:
  port: 8081

eureka:
  client:
    register-with-eureka: false             # o próprio servidor não se registra
    fetch-registry: false                   # nem busca a lista (ele É a lista)
```
O `defaultZone` vem do `application.yaml` compartilhado.

**Painel:** http://localhost:8081

- A tabela **"Instances currently registered with Eureka"** lista os serviços registrados.
- **"Instance Info"**, no fim da página, mostra dados do **próprio servidor**, não de um serviço registrado.

**API (JSON):**
```bash
curl -s -H "Accept: application/json" http://localhost:8081/eureka/apps | python3 -m json.tool
```
Sem o header `Accept: application/json`, a API responde em XML.

---

### ms-pedidos — serviço de pedidos

Serviço de negócio com JPA e PostgreSQL. Roda com **várias instâncias** para demonstrar o load balancing.

**Dependências principais:** `spring-boot-starter-webmvc`, `spring-boot-starter-data-jpa`, `spring-boot-starter-validation`, `postgresql`, `spring-cloud-starter-netflix-eureka-client`, `spring-cloud-starter-config`.

**Local (`application.yaml`)**
```yaml
spring:
  application:
    name: ms-pedidos                          # nome usado no Eureka e nas chamadas (http://ms-pedidos)
  config:
    import:
      - optional:file:.env[.properties]       # segredos locais: não vão para o config server
      - configserver:http://localhost:8888    # todo o resto
```

**Central (`config-server/.../config/ms-pedidos.yaml`)**
```yaml
server:
  port: 0                                   # porta livre aleatória: permite várias instâncias

spring:
  datasource:
    url: ${DB_URL}                          # valores vêm do .env local de cada máquina
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}
  jpa:
    show-sql: true
    hibernate:
      ddl-auto: update

eureka:
  client:
    register-with-eureka: true
    fetch-registry: true
  instance:
    instance-id: ${spring.application.name}:${random.int[1,50]}   # id por instância
```
O config server guarda só os **placeholders** (`${DB_URL}`). Quem preenche os valores é o `.env` local, lido pelo próprio `ms-pedidos`.

**Banco de dados:** copie o `.env.example` para `.env` na pasta do `ms-pedidos` e preencha:
```properties
DB_URL=jdbc:postgresql://localhost:5432/<banco>
DB_USERNAME=<usuario>
DB_PASSWORD=<senha>
```
O `.env` é lido a partir da **pasta onde a aplicação é iniciada**, então rode o `ms-pedidos` de dentro da pasta dele.

**Endpoints**

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/pedidos` | Lista os pedidos |
| `POST` | `/pedidos` | Cadastra um pedido |
| `GET` | `/instancia` | **Endpoint de estudo:** devolve qual instância respondeu (`instanceId` e `porta`) |

Exemplo de corpo do `POST /pedidos`:
```json
{
  "cpf": "12345678900",
  "itens": [
    { "descricao": "Pizza margherita", "valorUnitario": 49.90, "quantidade": 2 }
  ]
}
```

**Observações:**
- Com `server.port=0`, a porta muda a cada inicialização. Veja a porta no log (`Tomcat started on port ...`) ou no painel do Eureka.
- O `random.int[1,50]` pode repetir o número entre duas instâncias; se acontecer, uma substitui a outra no Eureka. Para ids sempre únicos, use `${random.value}`.
- O `InstanciaController` existe só para os testes de load balancing e pode ser removido sem afetar o resto.

---

### api-gateway — porta de entrada

Recebe as chamadas de fora e repassa para o serviço certo, distribuindo entre as instâncias. Usa a versão **reativa** (WebFlux/Netty) do Spring Cloud Gateway.

**Dependências:** `spring-cloud-starter-gateway-server-webflux`, `spring-cloud-starter-netflix-eureka-client` e `spring-cloud-starter-config`.

**Local (`application.properties`)**
```properties
spring.application.name=api-gateway
spring.config.import=configserver:http://localhost:8888
```

**Central (`config-server/.../config/api-gateway.yaml`)**
```yaml
server:
  port: 8082

eureka:
  client:
    register-with-eureka: true
    fetch-registry: true

spring:
  cloud:
    gateway:
      server:
        webflux:
          discovery:
            locator:
              enabled: true                 # cria uma rota lb://<serviço> para cada serviço do Eureka
              lower-case-service-id: true   # permite /ms-pedidos em minúsculo na URL
```

**Formato da URL:** `http://localhost:8082/<nome-do-serviço>/<rota>`

**Rota gerada pelo discovery locator.** Com `discovery.locator.enabled=true`, o gateway cria sozinho, para cada serviço do Eureka, uma rota equivalente a:
```properties
uri       = lb://MS-PEDIDOS                                   # destino via load balancer
predicate = Path=/ms-pedidos/**                               # o que entra na rota
filter    = RewritePath=/ms-pedidos/(?<resto>.*), /${resto}   # remove o prefixo
```
Assim, `GET /ms-pedidos/pedidos` entra na rota, vira `GET /pedidos` e é enviado para uma instância escolhida pelo load balancer.

| URL no gateway | Vai para |
|---|---|
| http://localhost:8082/ms-pedidos/pedidos | `GET /pedidos` em uma instância do `ms-pedidos` |
| http://localhost:8082/ms-pedidos/instancia | `GET /instancia` em uma instância do `ms-pedidos` |

**Observações:**
- Nas versões atuais, o prefixo das propriedades é `spring.cloud.gateway.server.webflux.*`. O antigo `spring.cloud.gateway.discovery.*`, comum em tutoriais, não funciona mais.
- O `@EnableDiscoveryClient` é **opcional**: ter o Eureka client no `pom.xml` já ativa o registro.
- Por dentro, o gateway usa o mesmo Spring Cloud LoadBalancer (rotas `lb://ms-pedidos`).
- O discovery locator expõe **todos** os serviços registrados, inclusive os internos (ex.: `/ms-cliente-teste/...`). Em produção, prefira desligá-lo e declarar **rotas manuais**, escolhendo o que fica público:
  ```properties
  spring.cloud.gateway.server.webflux.routes[0].id=pedidos
  spring.cloud.gateway.server.webflux.routes[0].uri=lb://ms-pedidos
  spring.cloud.gateway.server.webflux.routes[0].predicates[0]=Path=/pedidos/**
  ```

---

### ms-cliente-teste — cliente com load balancing e resiliência

Serviço de exemplo que chama o `ms-pedidos` **pelo nome**, como um microsserviço real faria. Demonstra:
1. load balancing client-side com `@LoadBalanced`;
2. circuit breaker com fallback;
3. retry com backoff exponencial e jitter;
4. time limiter.

**Dependências:** `spring-boot-starter-webmvc`, `spring-cloud-starter-netflix-eureka-client`, `spring-cloud-starter-circuitbreaker-resilience4j` e `spring-cloud-starter-config`.

**Local (`application.yaml`)**
```yaml
spring:
  application:
    name: ms-cliente-teste
  config:
    import: configserver:http://localhost:8888
```
A porta (`8090`) e todas as regras do Resilience4j abaixo ficam em `config-server/.../config/ms-cliente-teste.yaml`.

**Estrutura**
```
ms_cliente_teste/
├── MsClienteTesteApplication.java      ← classe de start (fica na raiz do pacote)
├── config/
│   └── HttpConfig.java                 ← RestClient.Builder com @LoadBalanced
├── client/
│   └── PedidosClient.java              ← chamada ao ms-pedidos com circuit breaker + retry
└── controller/
    ├── TesteController.java            ← GET /teste
    └── CircuitBreakerController.java   ← GET /pedidos-protegido e GET /circuito
```

#### Load balancing (`HttpConfig`)
```java
@Bean
@LoadBalanced          // faz "http://ms-pedidos" virar host:porta de uma instância do Eureka
RestClient.Builder restClientBuilder() {
    return RestClient.builder();
}
```
- Só os clientes **marcados com `@LoadBalanced`** usam o load balancer. Um `RestClient.create()` comum não usa.
- Um cliente `@LoadBalanced` trata o host da URL como **nome de serviço**, então não serve para chamar APIs externas. Se precisar das duas coisas, crie dois builders: um com `@LoadBalanced` e outro com `@Primary`, e escolha qual injetar em cada classe.
- O Spring Cloud LoadBalancer já vem junto com o Eureka client e usa **round-robin** por padrão.

#### Resiliência (`PedidosClient`)
A chamada passa por três camadas:
```
CircuitBreaker  →  TimeLimiter (5s)  →  Retry (até 3x, com jitter)  →  ms-pedidos
```
```java
circuitBreaker.run(
    () -> retry.executeSupplier(() -> /* GET http://ms-pedidos/instancia */),
    erro -> /* fallback: resposta alternativa */);
```
O retry fica **dentro** do circuit breaker: as 3 tentativas de uma chamada contam como **uma** falha para o circuito.

**Central (`config-server/.../config/ms-cliente-teste.yaml`)**
```yaml
resilience4j:
  circuitbreaker:
    instances:
      ms-pedidos:
        sliding-window-type: COUNT_BASED
        sliding-window-size: 5                 # olha as últimas 5 chamadas
        minimum-number-of-calls: 5             # só avalia depois de 5 chamadas
        failure-rate-threshold: 50             # 50% de falha -> abre o circuito
        wait-duration-in-open-state: 10s       # fica aberto 10s antes de testar de novo
        permitted-number-of-calls-in-half-open-state: 2
        automatic-transition-from-open-to-half-open-enabled: true

  retry:
    instances:
      ms-pedidos:
        max-attempts: 3                        # 1 chamada original + 2 novas tentativas
        wait-duration: 500ms                   # espera base
        enable-exponential-backoff: true       # a espera cresce: 500ms -> 1s
        exponential-backoff-multiplier: 2
        enable-randomized-wait: true           # jitter
        randomized-wait-factor: 0.5            # sorteia ±50% em cima da espera
        retry-exceptions:                      # só tenta de novo nestes erros
          - org.springframework.web.client.ResourceAccessException
          - org.springframework.web.client.HttpServerErrorException

  timelimiter:
    instances:
      ms-pedidos:
        timeout-duration: 5s                   # o padrão (1s) cortaria as novas tentativas
```

| Peça | O que faz | Espera |
|---|---|---|
| **Retry** | Tenta de novo erros passageiros, dentro da mesma chamada | 250–750 ms, depois 500 ms–1,5 s (**com jitter**) |
| **TimeLimiter** | Limita o tempo total da chamada | 5 s |
| **Circuit breaker** | Para de chamar quando muitas chamadas falham | 10 s aberto (**sem jitter**) |

Erros como 404 e 400 e "nenhuma instância disponível" (`IllegalStateException`) **não** são repetidos, porque tentar de novo não mudaria o resultado.

**Endpoints**

| Rota | Descrição |
|---|---|
| `GET /teste?vezes=6` | Chama `ms-pedidos/instancia` N vezes e mostra qual instância respondeu cada uma |
| `GET /pedidos-protegido` | Chama o `ms-pedidos` com circuit breaker + retry e mostra o estado do circuito |
| `GET /circuito` | Mostra só o estado do circuito (`CLOSED`, `OPEN`, `HALF_OPEN`), a taxa de falha e as chamadas bloqueadas |

O `PedidosClient` registra no log cada nova tentativa, com o tempo de espera sorteado:
```
Retry ms-pedidos: tentativa 1 falhou (ResourceAccessException), aguardando 315 ms para tentar de novo
```

---

## Como rodar

**Pré-requisitos:** Java 25 e um PostgreSQL acessível para o `ms-pedidos`. O Maven não precisa estar instalado, porque cada projeto tem o `./mvnw`.

**Ordem de inicialização** (cada um em um terminal):

```bash
# 1. Config server (sempre primeiro: todas as apps buscam a configuração nele)
cd config-server && ./mvnw spring-boot:run

# 2. Service registry
cd service-registry && ./mvnw spring-boot:run

# 3. ms-pedidos — duas instâncias
#    Gere o jar uma vez e rode duas cópias; dois "spring-boot:run"
#    simultâneos no mesmo projeto disputam a pasta target/.
cd ms-pedidos && ./mvnw -DskipTests package
java -jar target/ms-pedidos-0.0.1-SNAPSHOT.jar     # terminal A
java -jar target/ms-pedidos-0.0.1-SNAPSHOT.jar     # terminal B

# 4. API gateway
cd api-gateway && ./mvnw spring-boot:run

# 5. Cliente de teste
cd ms-cliente-teste && ./mvnw spring-boot:run
```

Confira no painel do Eureka (http://localhost:8081) se aparecem `MS-PEDIDOS` (2 instâncias), `API-GATEWAY` e `MS-CLIENTE-TESTE`, todos `UP`.

O Eureka e os clientes atualizam a lista a cada **30 s**. Logo depois de subir um serviço, espere esse tempo antes de testar.

---

## Testes

### 0. Config server
```bash
curl -s http://localhost:8888/ms-pedidos/default | python3 -m json.tool
```
Esperado: duas fontes, `ms-pedidos.yaml` e `application.yaml`. No log de cada app, ao subir:
```
Fetching config from server at : http://localhost:8888
Located environment: name=ms-pedidos, profiles=[default], ...
```

### 1. Registro no Eureka
```bash
curl -s -H "Accept: application/json" http://localhost:8081/eureka/apps \
  | python3 -c "import sys,json;d=json.load(sys.stdin);[print(a['name'],i['instanceId'],i['port']['\$'],i['status']) for a in d['applications']['application'] for i in a['instance']]"
```
Esperado:
```
MS-PEDIDOS ms-pedidos:16 55615 UP
MS-PEDIDOS ms-pedidos:25 55616 UP
API-GATEWAY ...:api-gateway:8082 8082 UP
MS-CLIENTE-TESTE ...:ms-cliente-teste:8090 8090 UP
```

### 2. Load balancing entre serviços (`@LoadBalanced`)
```bash
curl -s "http://localhost:8090/teste?vezes=4" | python3 -m json.tool
```
Esperado: as instâncias se alternam (round-robin):
```
ms-pedidos:16 (55615) → ms-pedidos:25 (55616) → ms-pedidos:16 → ms-pedidos:25
```

### 3. Load balancing pelo gateway
```bash
for i in 1 2 3 4; do curl -s http://localhost:8082/ms-pedidos/instancia; echo; done
```
Esperado: o mesmo revezamento, agora entrando pelo gateway. Também funciona no navegador: http://localhost:8082/ms-pedidos/instancia

### 4. Circuit breaker
1. Com o `ms-pedidos` no ar, chame algumas vezes:
   ```bash
   curl -s http://localhost:8090/pedidos-protegido
   ```
   Esperado: `"circuito":"CLOSED"` e a resposta de uma instância.
2. **Derrube as instâncias do `ms-pedidos`** e chame várias vezes:
   ```bash
   for i in $(seq 1 8); do curl -s http://localhost:8090/pedidos-protegido; echo; done
   ```
   Esperado:
   - as primeiras chamadas devolvem o **fallback**, com `"motivo":"ResourceAccessException"` e o circuito ainda `CLOSED`;
   - ao passar de 50% de falha nas últimas 5 chamadas, o circuito vai para **`OPEN`**;
   - com o circuito aberto, o motivo vira `CallNotPermittedException` e a resposta chega em cerca de 1 ms, sem nem tentar chamar o `ms-pedidos`.
3. **Suba o `ms-pedidos` de novo**, espere uns 30 s e chame:
   - depois de 10 s aberto, o circuito vai para **`HALF_OPEN`**;
   - as chamadas de teste dão certo e ele volta para **`CLOSED`**.

Estado a qualquer momento: http://localhost:8090/circuito

### 5. Retry com backoff exponencial e jitter
O retry só aparece quando a instância **ainda está na lista do Eureka, mas caiu**. Para simular, derrube uma instância de forma abrupta, sem ela avisar o Eureka:
```bash
kill -9 $(lsof -nP -iTCP:<porta-da-instancia> -sTCP:LISTEN -t)
```
Logo em seguida:
```bash
for i in 1 2 3; do curl -s -w "  (%{time_total}s)\n" http://localhost:8090/pedidos-protegido; done
```
No log do `ms-cliente-teste`:
```
Retry ms-pedidos: tentativa 1 falhou (ResourceAccessException), aguardando 315 ms para tentar de novo
Retry ms-pedidos: tentativa 2 falhou (ResourceAccessException), aguardando 751 ms para tentar de novo
Retry ms-pedidos: tentativa 1 falhou (ResourceAccessException), aguardando 576 ms para tentar de novo
Retry ms-pedidos: tentativa 2 falhou (ResourceAccessException), aguardando 1025 ms para tentar de novo
```
O que observar:
- **backoff exponencial:** a segunda espera é maior que a primeira;
- **jitter:** os tempos nunca se repetem, porque são sorteados em torno da base;
- **tempo de cada chamada:** fica entre 1 e 2 s (as 3 tentativas), abaixo do limite de 5 s.

Se **nenhuma** instância estiver registrada, o erro é `IllegalStateException` (sem instâncias) e o retry não é acionado, como configurado.

---

## Cenário de exemplo: circuit breaker + retry com jitter

Para entender como as peças trabalham juntas, imagine um caso real. O `ms-cliente-teste` faz o papel de um serviço de **pagamentos**, que precisa consultar o `ms-pedidos` antes de cobrar cada pedido. Os tempos usados abaixo são os da configuração do projeto.

### Contexto
Sexta-feira, 20h, horário de pico. Existem **50 instâncias** do serviço de pagamentos, cada uma fazendo várias chamadas por segundo ao `ms-pedidos`, que roda com 2 instâncias.

### Ato 1 — Uma falha passageira: o retry com jitter resolve
Às **20:00:00**, a instância A do `ms-pedidos` reinicia por causa de um deploy. Por alguns instantes ela continua na lista do Eureka, mas não aceita conexões.

- Uma chamada de pagamentos cai na instância A e recebe `ResourceAccessException` (conexão recusada).
- O **retry** não desiste: espera um tempo e tenta de novo. A próxima tentativa passa pelo load balancer, que agora escolhe a **instância B**, e **dá certo**.
- Resultado para o cliente: a resposta demorou um pouco mais, **mas veio certa**. O **circuit breaker nem percebe** o problema, porque para ele essa chamada foi um sucesso.

**Onde o jitter entra:** nesse mesmo instante, **dezenas** de chamadas das 50 instâncias de pagamentos falharam ao mesmo tempo na instância A. Sem jitter, todas esperariam **exatamente 500 ms** e tentariam de novo **no mesmo milissegundo**, criando um pico concentrado sobre a instância B, que agora carrega sozinha todo o tráfego. Com jitter, cada uma espera um tempo **sorteado** entre 250 e 750 ms:

```
sem jitter:  ████████████████  (todas as novas tentativas em t = 500 ms)
com jitter:  ▂▃▅▆▇▆▅▃▂         (espalhadas entre 250 e 750 ms)
```

A carga se distribui no tempo e a instância B aguenta.

### Ato 2 — Uma falha persistente: o circuit breaker assume
Às **20:05:00**, o **banco de dados** do `ms-pedidos` cai. Agora as **duas** instâncias respondem com erro 500 (`HttpServerErrorException`), e não é algo que passa em meio segundo.

- Cada chamada tenta 3 vezes, com esperas sorteadas de cerca de 0,5 s e depois cerca de 1 s, e **falha nas três**. O cliente recebe o **fallback**: "ms-pedidos indisponível, tente novamente em instantes".
- Cada uma dessas chamadas conta como **uma falha** no circuit breaker.
- Com **3 falhas nas últimas 5 chamadas (60%)**, acima do limite de 50%, o circuito **ABRE**.

**Por que abrir é bom:** sem o circuit breaker, cada pagamento continuaria fazendo 3 tentativas ao `ms-pedidos`, que já está fora do ar. Seriam milhares de requisições inúteis por segundo, e o cliente esperaria cerca de 1,5 s para receber o erro. Com o circuito **aberto**:
- o `ms-pedidos` **para de receber chamadas** e ganha tempo para se recuperar;
- o cliente recebe o fallback **na hora, em cerca de 1 ms**, sem retry e sem espera;
- o serviço de pagamentos pode reagir ao fallback, por exemplo guardando o pagamento numa fila para processar depois.

### Ato 3 — Recuperação: o circuito testa com cuidado
- Às **20:05:10**, depois de **10 s aberto**, o circuito vai para **HALF_OPEN** e deixa passar só **2 chamadas de teste**.
- **Se o banco ainda estiver fora:** os testes falham e o circuito **abre de novo** por mais 10 s. O `ms-pedidos` recebeu só 2 chamadas, não milhares.
- **Se o banco já voltou:** os testes dão certo e o circuito **FECHA**. O tráfego normal volta, ainda com o retry protegendo contra falhas pequenas.

### Resumo do cenário

| Situação | Quem age | O que acontece | O cliente percebe |
|---|---|---|---|
| Falha rápida e isolada (restart, oscilação de rede) | **Retry com jitter** | Tenta de novo em outra instância, com esperas sorteadas | Resposta um pouco mais lenta, mas certa |
| Falha que dura (banco fora, serviço caído) | **Circuit breaker** | Para de chamar e responde o fallback na hora | Fallback imediato |
| Serviço voltando | **Circuit breaker (HALF_OPEN)** | Testa com poucas chamadas antes de liberar tudo | Volta ao normal sem sobrecarregar o serviço |

Em uma frase: **o retry com jitter tenta resolver o problema, e o circuit breaker decide quando parar de tentar**. O jitter garante que, ao tentar de novo, os clientes não façam isso todos ao mesmo tempo.

---

## Conceitos

| Conceito | Resumo |
|---|---|
| **Configuração centralizada** | As configurações de todas as apps ficam num config server. Cada app busca as suas ao subir, pelo `spring.application.name`. |
| **Service discovery** | Cada serviço se registra no Eureka ao subir. Quem precisa chamar consulta o Eureka para saber onde as instâncias estão. |
| **Heartbeat** | A cada 30 s, cada instância avisa o Eureka que está viva. Sem esse sinal por cerca de 90 s, ela sai da lista. |
| **Client-side load balancing** | Quem chama (um serviço ou o gateway) escolhe a instância, com o Spring Cloud LoadBalancer e a lista do Eureka. A chamada vai direto para a instância. |
| **Server-side load balancing** | Um intermediário (gateway, Nginx, AWS ALB) fica no meio do caminho e escolhe a instância. |
| **API Gateway** | Porta de entrada única para quem está fora do sistema. Em produção, costuma ter um load balancer externo (ex.: ALB) na frente de várias instâncias do gateway. |
| **Circuit breaker** | Depois de muitas falhas, para de chamar o serviço por um tempo e responde com fallback, evitando que a falha se espalhe. Estados: `CLOSED` → `OPEN` → `HALF_OPEN` → `CLOSED`. |
| **Retry** | Tenta de novo falhas passageiras antes de desistir. |
| **Backoff exponencial** | A espera entre as tentativas cresce (500 ms, 1 s, 2 s...). |
| **Jitter** | Variação aleatória na espera, para que muitos clientes não tentem de novo no mesmo instante. |
| **Time limiter** | Tempo máximo de uma chamada antes de ir para o fallback. |

---

## Problemas comuns

| Sintoma | Causa | Solução |
|---|---|---|
| `NumberFormatException: For input string: "8081 "` | Espaço no fim de uma linha do `.properties` | Remova os espaços no fim das linhas. Em `.properties`, eles fazem parte do valor |
| `http://ms-pedidos/...` não funciona no navegador | O navegador não conhece o Eureka; esse nome só existe dentro dos serviços Spring | Use o gateway: `http://localhost:8082/ms-pedidos/...` |
| Serviço novo não aparece / instância derrubada continua aparecendo | Atualização da lista a cada 30 s; remoção de instância morta leva cerca de 90 s; o Eureka remove no máximo 1 instância por rodada (a cada 60 s) quando há poucas instâncias | Aguarde alguns minutos |
| Instância aparece como `DOWN` no painel | A instância foi parada e avisou que estava saindo, mas o cadastro ainda não venceu | Some sozinha depois que o cadastro vence; não recebe chamadas |
| Rotas do gateway não funcionam | Propriedade com o prefixo antigo `spring.cloud.gateway.discovery.*` | Use `spring.cloud.gateway.server.webflux.discovery.*` |
| `fetch-registry`/`register-with-eureka` sem efeito | Colocadas dentro de `service-url` (ex.: `eureka.client.service-url.fetch-registry`) | Use `eureka.client.fetch-registry` e `eureka.client.register-with-eureka` |
| Fallback sempre acionado depois de ~1 s | Time limiter padrão de 1 s do Spring Cloud CircuitBreaker | Ajuste `resilience4j.timelimiter.instances.<nome>.timeout-duration` |
| App não sobe; log fala em `configserver` ou `http://localhost:8888` | Config server fora do ar (o import não é `optional:`) | Suba o `config-server` antes das outras apps |
| Mudei um arquivo no config server e nada mudou | As apps leem a configuração só ao subir; no perfil `native` o arquivo vai dentro do jar | Gere o jar do config server, reinicie-o e reinicie as apps afetadas |
| `IllegalStateException` no fallback | Nenhuma instância do serviço registrada no Eureka | Suba o serviço e espere ele aparecer no Eureka |
