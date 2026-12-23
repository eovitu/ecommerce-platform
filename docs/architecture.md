# Arquitetura da plataforma de e-commerce

Escrito na fase 0 e atualizado ao fim de cada uma. As fases 1 a 6 estão prontas, com a loja e o painel; fila virtual e observabilidade ainda são proposta. O que foi medido está nos resultados de cada fase.

Outros documentos: [contratos](contracts.md), [riscos](risks.md), [direção visual](design-direction.md) e [ADRs](adr/).

## Visão geral

```mermaid
flowchart TB
    B[Navegador<br/>loja e admin em React]
    W[web: nginx com os arquivos do React]
    G[gateway<br/>rotas, JWT, rate limit, CORS,<br/>circuit breaker, saúde]

    B -->|:3000| W
    B -->|:8080| G

    G --> ID[identity]
    G --> CA[catalog]
    G --> OR[order]
    G --> SE[search]
    G --> WR[waiting-room]

    subgraph PG[PostgreSQL 18, um banco e um usuário por serviço]
        DI[(identity)]
        DC[(catalog)]
        DO[(orders)]
        DS[(search)]
        DW[(waiting_room)]
    end

    ID --> DI
    CA --> DC
    OR --> DO
    SE --> DS
    WR --> DW

    R[(Redis 8)]
    G -. rate limit .-> R
    CA -. cache .-> R
    OR -. trava curta .-> R
    WR -. fila .-> R

    DC -->|WAL, tabela outbox| DBZ[Kafka Connect com Debezium]
    DO -->|WAL, tabela outbox| DBZ
    DW -->|WAL, tabela outbox| DBZ
    DBZ --> K[[Kafka 4.4, KRaft]]
    K -->|produto| OR
    K -->|produto, estoque, venda| SE
    K -->|estoque, produto: limpa cache| CA
    K -->|fila ativa| OR
    SE --> ES[(Elasticsearch 9.5)]
```

Só `web` e `gateway` publicam porta para fora do Docker. As portas dos serviços e da infraestrutura ficam na rede interna, dividida em quatro: aplicações, banco, eventos e cache. O gateway só alcança a de aplicações e a de cache.

## O que existe hoje e o que muda

| Hoje, no monólito | Na plataforma | Motivo |
|---|---|---|
| `OrderService.create` bloqueia usuário e estoques com `SELECT FOR UPDATE` | Mesma ordem determinística, com `UPDATE` atômico condicional no estoque | Menos idas ao banco com a linha quente presa |
| Limite de 5 pedidos ativos por usuário e 10 unidades por produto | Mantidos e configuráveis | Regra de negócio testada |
| Reserva fixa de 15 minutos (`StockReservation.RESERVATION_DURATION`) | Configurável, padrão de 15 minutos | Pedido seu |
| Expiração a cada 60 s | A cada 5 s, em lotes; duas instâncias não disputam o mesmo pedido | Hoje a reserva pode vencer e o estoque demorar mais um minuto para voltar |
| Pagamento atrasado vira `RECONCILIACAO_PENDENTE`, sem evento e sem saída | Mesmo estado, com evento e ação do admin para registrar o reembolso simulado | O estado atual não tem fim |
| `OutboxPublisher` consulta a tabela e publica no RabbitMQ | Debezium lê o WAL e publica no Kafka | ADR 0004 |
| Só a expiração gera evento | Pedido criado, pago, cancelado e pago com atraso, mais produto, estoque e fila | Busca, cache e réplica de preço dependem disso |
| JWT HS256 de 1 hora, com consulta ao usuário a cada requisição | RS256 de 5 minutos com JWKS e refresh token rotativo | ADR 0005 |
| `session_version` revoga na hora | Refresh revogado na hora; access token já emitido vale até 5 minutos | Mudança de comportamento, ver ADR 0005 |
| Falhas de login por IP e conta no PostgreSQL | Mantido em `identity`, somado ao limite do gateway no Redis | A proteção contra força bruta continua mesmo sem Redis |
| BCrypt roda dentro da transação, com linhas bloqueadas (`LoginAttemptService.authenticate`) | BCrypt fora da transação, com concorrência limitada | Num pico de login, cada cálculo prende uma conexão do pool |
| `DELETE` de produto barrado por chave estrangeira | Produto é arquivado | A chave estrangeira não atravessa bancos |
| `DELETE` de usuário barrado por pedidos | Conta é desativada | Mesmo motivo |
| Listas de pedidos, usuários e pagamentos sem paginação, com N+1 em itens e produtos | Paginação por cursor e nome do produto gravado no item | Inviável com volume |
| `POST /orders` repetido cria outro pedido | `Idempotency-Key` obrigatória | Pedido seu. Em 09/10 você tinha aprovado como opcional; obrigatória evita pedido duplicado por cliente que esqueceu a chave |
| Webhook público confirma o pagamento com segredo no cabeçalho | Simulador interno chama a mesma regra; cada tentativa de pagamento é concluída uma única vez | Não há provedor externo, então a rota pública só aumentaria o risco |

Os testes de domínio (`OrderStateTest`, `StockStateTest`), concorrência, webhook, expiração, limite de login e contrato de senha serão levados e adaptados. Testes de RabbitMQ e das migrations antigas não se aplicam.

## Serviços

Todos em Java 21 e Spring Boot, num monorepo Maven. Cada um valida a assinatura, o emissor, a audiência e o papel do token por conta própria.

### gateway
Spring Cloud Gateway sobre WebFlux. Não tem banco.

- Limite geral por IP e, com token válido, por usuário. Login e cadastro têm limites próprios, menores.
- Timeout por rota e um circuit breaker por serviço. Retry só em `GET` e `HEAD`, uma vez, em erro de conexão ou 503. `POST` nunca é repetido pelo gateway.
- Remove do cliente os cabeçalhos internos e gera `X-Correlation-Id` se faltar ou for inválido.
- Verifica a saúde dos serviços a cada 5 s e guarda o último resultado em memória.
- Agrega o Swagger. Rotas `/internal/**` e `/actuator/**` não são publicadas.

O limite é um token bucket em código próprio, num script Lua no Redis, somado entre as instâncias. O `RedisRateLimiter` do Spring Cloud Gateway esconde os erros do Redis, responde 429 sem `Retry-After` nem corpo `problem+json` e só conta em segundos inteiros. O limite por endereço vem antes da conferência do token, e o limite por conta vem depois. Endereços IPv6 contam por rede /64. Sem Redis, tudo passa. Os valores estão nos [contratos](contracts.md#rate-limit).

### identity
Cadastro, login, refresh, logout, perfil, papéis e JWKS. A chave privada entra por arquivo gerado no setup, fora do Git. O primeiro ADMIN continua vindo do `AdminBootstrap`.

### catalog
Produtos, categorias, preços e imagens. O admin envia JPEG ou PNG de até 5 MB; o serviço confere os bytes, regrava em três larguras (isso também remove metadados) e salva num volume com o hash no nome. As imagens da loja de exemplo já vão em AVIF e WebP.

### order
Pedido, estoque, reserva e pagamento na mesma transação. Guarda uma réplica mínima do produto (nome, preço, versão, situação), alimentada por evento. Assim o checkout funciona com o catálogo fora do ar.

### search
Busca, autocomplete e reindexação. O banco próprio guarda uma linha por produto, com os dados do `catalog`, a disponibilidade e o total vendido, que chegam por evento. Um worker leva cada mudança ao Elasticsearch, e o índice inteiro pode ser refeito a partir dessa tabela. Os detalhes estão no [ADR 0007](adr/0007-search.md).

### waiting-room
Fila no Redis e configuração das filas no PostgreSQL. Assina o token de entrada com chave própria.

### Workers
Os consumidores rodam dentro do serviço dono do dado. Um processo separado por worker seria mais uma JVM na memória, sem ganho nesta escala. Um perfil Spring permite subir uma instância só de worker, se a carga pedir.

## Fluxos principais

### Checkout

```mermaid
sequenceDiagram
    participant C as Loja
    participant O as order
    participant R as Redis
    participant P as PostgreSQL
    C->>O: POST /orders + Idempotency-Key<br/>(+ X-Admission-Token se houver fila)
    O->>O: valida JWT, limites e token de entrada
    O->>R: SET lock:sku:{id} dono NX PX 3000, em ordem de id
    Note over O,R: Redis fora do ar: segue direto para o banco
    O->>P: BEGIN
    O->>P: registra Idempotency-Key e trava o comprador
    O->>P: consome o token de entrada
    O->>P: grava pedido, itens, pagamento pendente e outbox
    O->>P: UPDATE stock ... WHERE total - reserved >= qtd, em ordem de id
    alt todas as linhas atualizadas
        O->>P: grava reservas com expires_at, COMMIT
        O-->>C: 201 com expiresAt
    else faltou estoque
        O->>P: ROLLBACK
        O-->>C: 409 OUT_OF_STOCK
    end
    O->>R: libera a trava se ainda for o dono (Lua)
```

O estoque é atualizado no fim da transação para que a linha disputada fique presa o menor tempo possível. A constraint `reserved_quantity <= total_quantity` continua como última barreira.

A trava do Redis dura milissegundos. A reserva de 15 minutos é a linha em `stock_reservation`. Se a trava durasse 15 minutos por produto, um item com 100 unidades venderia uma por vez.

O preço vem da réplica local. A loja manda o preço que mostrou; se for diferente, a resposta é `409 PRICE_CHANGED` com o valor atual, e o cliente confirma.

Ordem única de bloqueio: idempotência, comprador, estoques por id, reservas, pedido, pagamento. O código atual trava o pedido primeiro em `PaymentService.create` e o estoque primeiro no webhook; o novo pagamento seguirá só a ordem acima.

### Pagamento e expiração

```mermaid
stateDiagram-v2
    [*] --> AGUARDANDO_PAGAMENTO: checkout reserva o estoque
    AGUARDANDO_PAGAMENTO --> PAGO: aprovado antes de expires_at
    AGUARDANDO_PAGAMENTO --> AGUARDANDO_PAGAMENTO: recusado, pode tentar de novo
    AGUARDANDO_PAGAMENTO --> CANCELADO: worker expira a reserva
    AGUARDANDO_PAGAMENTO --> RECONCILIACAO_PENDENTE: aprovado após expires_at, antes do worker
    CANCELADO --> RECONCILIACAO_PENDENTE: aprovado depois do cancelamento
    RECONCILIACAO_PENDENTE --> REEMBOLSADO: admin registra reembolso simulado
    PAGO --> ENVIADO
    ENVIADO --> ENTREGUE
```

1. `POST /orders/{id}/payments` grava a tentativa e responde `202`.
2. Um simulador interno decide depois de um atraso configurável. O corpo escolhe o cenário: aprovar, recusar ou atrasar. Nenhum campo de cartão existe.
3. A confirmação trava estoque, reserva, pedido e pagamento e olha `expires_at` com o relógio do banco.
4. Aprovação no prazo baixa o estoque. Aprovação atrasada nunca baixa: libera a reserva, se ainda ativa, e manda para reconciliação.
5. O worker de expiração faz a mesma sequência de bloqueios. Quem chegar primeiro decide, e a mudança de `ATIVA` para outro estado só acontece uma vez, portanto o estoque volta uma única vez.

### Evento, da gravação ao consumidor

1. A transação de negócio grava também uma linha em `outbox_event`, com o `traceparent` da requisição.
2. O Debezium lê o `INSERT` no WAL e publica no tópico, com o id do agregado como chave.
3. O consumidor grava o id do evento em `processed_event` na mesma transação do efeito. Evento repetido não faz nada, e a versão do agregado impede que um evento antigo sobrescreva um novo.
4. Erro no dado: cinco novas tentativas com espera crescente (1, 2, 4, 8 e 16 s) e depois dead letter topic.
5. Dependência fora do ar: o consumidor para e tenta de novo indefinidamente, com espera de até 30 s. O Elasticsearch não entra nessa conta: o consumidor da busca só grava no banco dela.

A linha do outbox fica 3 dias e um job a apaga. O Debezium ignora o `DELETE`.

### Cache do catálogo
Um hash por produto e outro para as primeiras páginas da lista, com TTL de 5 minutos e variação de 10%. Quem não acha o valor pega uma licença de 3 s no mesmo hash; as outras esperam até 300 ms e depois leem do banco. A invalidação por evento apaga o valor e a licença juntos. Admin lê sempre do banco. Os detalhes estão no [ADR 0006](adr/0006-cache.md).

### Busca
- Analisador próprio: minúsculas, stopwords, radical em português e remoção de acento. O campo original também é indexado sem radical, para dar mais peso à palavra exata.
- `search_as_you_type` no autocomplete, filtros por categoria, preço e disponibilidade, destaque nos resultados.
- A tolerância a erro de digitação (`fuzziness: AUTO`, com a primeira letra fixa) só entra quando a busca exata não acha nada. Junto dela, "porta" traria também o vinho do Porto.
- Ordenação por relevância, preço, novidade e mais vendidos.
- Estoque chega à busca e ao catálogo só quando o produto esgota ou volta. Publicar cada reserva geraria um evento por compra durante o pico.
- Reindexação: cria `products-{n}`, passa a gravar as mudanças novas nos dois índices, copia os produtos do banco da busca em lotes de 500, confere a contagem e troca o alias numa única operação.

### Fila virtual
- Três sorted sets por fila: espera (ordem de chegada por contador do Redis), último sinal de vida e pessoas admitidas com prazo. Scripts Lua fazem cada mudança de forma atômica.
- A cada segundo o serviço remove quem ficou 45 s sem sinal, libera vagas vencidas e admite os próximos até o limite configurado.
- O navegador consulta a posição; a resposta diz quando voltar a consultar, com intervalo maior para quem está longe. Não há conexão aberta por pessoa.
- É preciso estar logado. Cada conta tem um lugar por fila, então F5, outra aba ou outro aparelho mantêm a posição.
- O token de entrada vale 10 minutos, para um usuário, uma fila e um pedido. `order` valida a assinatura e grava o `jti` com chave única na transação do pedido; o limite de uso não depende do Redis.
- `order` sabe quais produtos exigem fila por evento. Para não haver janela sem proteção, a fila é ativada com horário futuro, de pelo menos 30 s, e o admin mostra quando `order` confirmou.

## Quando algo cai

É o comportamento desejado. A fase 8 derruba cada peça e registra o que aconteceu de fato.

| Fora do ar | Continua | Para ou piora | Recuperação |
|---|---|---|---|
| Redis | Catálogo pelo PostgreSQL, compra pelo lock do banco, login | Rate limit do gateway deixa de contar; filas param de admitir e produtos com fila ficam bloqueados | Cache se refaz; fila volta do AOF, com perda possível de até 1 s de entradas |
| Kafka ou Connect | Compra, pagamento, expiração, catálogo, login | Busca, cache e réplica de preço ficam atrasados | Debezium retoma do slot no WAL |
| Elasticsearch ou search | Todo o resto; a loja lista por categoria | Busca por texto e autocomplete | O worker grava o que mudou durante a queda. Se o índice sumir, refaz sozinho |
| catalog | Checkout de produto já replicado, busca, pedidos | Página de produto e edição no admin | Automática |
| identity | Quem já tem token navega e compra por até 5 minutos | Login, cadastro e refresh | Automática; serviços usam o JWKS em cache |
| order | Catálogo e busca | Checkout, pagamento e pedidos | Worker expira o que venceu enquanto estava fora |
| waiting-room | Produtos sem fila | Entrada nova; quem tem token ainda compra | Automática |
| PostgreSQL | Páginas em cache e busca | Quase tudo | Ponto único de falha neste ambiente |
| gateway | A página da loja abre e avisa | Toda a API | Ponto único de falha neste ambiente |

## Página de saúde

Fica no admin. Há um detalhe no pedido: se `identity` cair, o token do admin vence em 5 minutos e a página fecharia justo quando é necessária. Por isso existe um resumo público (`GET /api/v1/status`, só com nome, estado e horário da checagem) e um detalhado só para ADMIN (latência p95, erros, atraso do Kafka por consumidor). Sem sessão válida, a tela mostra o resumo.

"Lento" significa checagem acima de 500 ms ou p95 acima de 1 s nos últimos 5 minutos. "Fora" significa três checagens seguidas com falha. O atraso do Kafka é lido pelo gateway no próprio broker, porque um consumidor caído não informa o seu atraso.

## Versões

Consultadas em 22/12/2026 no Maven Central, Docker Hub, Quay e documentação de cada projeto.

| Peça | Versão | Base da compatibilidade |
|---|---|---|
| Java | 21 | Instalado; mesmo do monólito |
| Spring Boot | 4.2.1 | Suporte gratuito até 31/12/2027. O 4.0 do monólito perde o suporte em [31/12/2026](https://endoflife.date/spring-boot) |
| Spring Cloud | 2026.0.1 | [Baseado no Boot 4.2](https://github.com/spring-cloud/spring-cloud-release/wiki/Spring-Cloud-2026.0-Release-Notes). O 2025.1 só cobre 4.0 e 4.1 |
| springdoc | 3.3.0 | POM herda do Boot 4.2.0 |
| Kafka | 4.4.0 | Cliente no BOM do Boot 4.2.1 e versão usada na imagem Debezium 3.8 |
| Debezium | 3.8.0.Final | [Testado](https://debezium.io/releases/) com PostgreSQL 15 a 19 e Kafka Connect 3.1 ou mais novo |
| PostgreSQL | 18.7 | Dentro da faixa do Debezium. O 19.0 acabou de sair |
| Elasticsearch | 9.5.8 | Cliente 9.5.7 no BOM; a Elastic [garante](https://www.elastic.co/docs/reference/elasticsearch/clients/java) cliente com servidor de versão igual ou maior |
| Redis | 8.12.2 | Cliente Lettuce 7.8.0 no BOM. Não achei matriz oficial entre os dois; os testes confirmam |
| React, Vite, TypeScript | 19.3, 8.4, 7.1 | Node 26 atende ao mínimo do Vite |

Alternativa conservadora: Boot 4.1.4 com Cloud 2025.1.6. Boot 4.2 e Debezium 3.8 têm menos de um mês. Prefiro o 4.2 porque o projeto começa agora e o 4.1 obrigaria a uma atualização em sete meses. Se aparecer incompatibilidade na fase 1, a troca é barata.

## Memória

Medido no seu PC: Ryzen 5 5600G (6 núcleos, 12 threads), 15,3 GB de RAM, SSD NVMe. O Docker passou de 7,4 para 9,7 GiB (`memory=10GB` no `.wslconfig`) e o Windows tinha 6,1 GB livres com nenhum contêiner rodando. O arquivo também dá 16 GB de swap, que fica fora do planejamento e invalida um teste de carga se for usado.

Os valores abaixo são limites. O consumo em repouso foi de 874 MiB na [fase 1](phase-1-results.md) e de 2.000 MiB na [fase 2](phase-2-results.md). Depois das provas, foi de 2.968 MiB na [fase 3](phase-3-results.md) e de 4.504 MiB na [fase 4](phase-4-results.md).

| Perfil | Contêineres | Limite somado |
|---|---|---|
| essencial | postgres 768, redis 128, kafka 1.024, connect 1.024, gateway 384, identity 384, catalog 512, order 512, waiting-room 320, web 32 | 5.088 MB |
| busca | elasticsearch 1.536, search 512 | + 2.048 MB |
| observabilidade | prometheus 256, grafana 256, tempo 384 | + 896 MB |
| Tudo | | 8.032 MB (7,8 GiB) |

Sobram cerca de 2 GiB no Docker para Testcontainers, k6 ou uma segunda instância de um serviço. Na fase 4, sem waiting-room e web, os limites no `compose.yaml` somam 6.784 MB. Com o Docker no máximo, restam pouco mais de 5 GB para o Windows, então feche navegador e IDE pesados nos testes de carga. O k6 roda na mesma máquina e disputa CPU com o sistema, o que entra no relatório.

## Estrutura do repositório

```text
ecommerce-platform/
  services/      gateway, identity, catalog, order, search, waiting-room
  libs/          platform-web (erros, JWT, correlação), platform-events (envelope, outbox, consumo idempotente), platform-redis (timeout curto e pausa após falha)
  contracts/     openapi/ e events/ (JSON Schema)
  web/           React, com loja e admin em rotas separadas, e os testes do Playwright em e2e/
  infra/         postgres, redis, connect, elasticsearch, grafana, prometheus
  tests/         provas: compra completa, última unidade, quedas, eventos, Redis, busca e carga
  docs/
  compose.yaml   perfis essencial, busca, observabilidade
```

As bibliotecas compartilhadas só levam infraestrutura. Regra de negócio e entidade nunca vão para `libs/`.

`./dev.ps1 up` será o comando único: gera o `.env` e as chaves se faltarem, sobe os contêineres, registra os conectores, carrega os exemplos e espera tudo ficar saudável.

## Ordem das fases

O Kafka passa da fase 3 para a 2. Ele não depende do Redis, e a troca ainda elimina uma etapa provisória: o cache já nasce com invalidação por evento.

| Fase | Entrega | Mudança em relação ao pedido |
|---|---|---|
| 1 | Monorepo, CI, gateway, identity, catalog, order e health checks. Compra com reserva, expiração, idempotência e teste do último item, só com PostgreSQL | O teste de concorrência do banco vem da fase 2, porque a regra já existe no monólito |
| 2 | Outbox, Debezium, Kafka e workers | Era a 3 |
| 3 | Redis: cache, rate limit e trava curta, com a medição da trava ligada e desligada | Era a 2 |
| 4 a 8 | Busca, loja, admin e saúde, fila virtual, observabilidade e carga | Sem mudança |

O que sai da fase 1 e fica para depois:

- Rate limit do gateway: fase 3. O bloqueio de login por falhas entra já na 1, no PostgreSQL.
- Upload de imagens, relatório de vendas e lista de usuários: fase 6, junto das telas que os usam. Até lá os produtos usam imagens dos dados de exemplo.
- Swagger agregado: fase 5, quando a loja precisar dele. Cada serviço já publica o seu na 1.

Login com refresh rotativo, papéis, validação do token em cada serviço, idempotência e testes não são adiados.

Na fase 1, `order` consulta o preço em `catalog` por HTTP com timeout. Na 2 essa chamada sai. Correlation id entra na 1 e o `traceparent` do outbox na 2. As fases 5 e 6 começam por um protótipo para você aprovar.

### Fase 2: o que o Kafka faz e como provar

São dois fluxos de negócio, um em cada direção:

- `catalog` publica produto e preço; `order` mantém a réplica usada no checkout.
- `order` publica quando um produto esgota ou volta; `catalog` mostra a disponibilidade na lista sem chamar `order`.

Os eventos de pedido também são publicados, mas o primeiro consumidor deles é a busca, na fase 4.

| Prova | O que será medido |
|---|---|
| Caminho normal | p50, p95 e p99 entre o commit e o efeito no consumidor; eventos por segundo sustentados |
| Kafka parado durante compras | Compras aceitas no período, tempo até zerar o atraso, eventos gravados contra eventos aplicados |
| Connect parado e reiniciado | Continuação a partir do slot, WAL acumulado, nenhum evento faltando |
| Worker derrubado no meio do processamento | Efeito aplicado uma vez só |
| Evento repetido e fora de ordem | Nenhum efeito duplicado, versão antiga ignorada |
| Evento inválido | Cinco tentativas, dead letter topic, reenvio pelo comando manual |
| Duas instâncias do consumidor | Divisão das partições e rebalanceamento sem perda |

A fase termina com `docs/kafka-summary.md`: o que foi feito, o que foi testado, os números medidos com a máquina e o volume usados, texto curto para currículo e respostas para entrevista. O texto dirá que é projeto próprio em ambiente local com um broker, sem sugerir uso em produção ou alta disponibilidade.

## Onde a complexidade não se paga sozinha

Para o tráfego de uma loja comum, o monólito atual com cache bastaria. Os seis serviços se justificam porque o objetivo é demonstrar o sistema sob pico e falha.

| Pedido | Opinião | Proposta |
|---|---|---|
| Trava no Redis | O lock do PostgreSQL já impede vender a mais. O ganho real é não prender conexões do pool à espera do mesmo item | Implementar com chave liga e desliga e medir os dois modos na fase 3. Se não ajudar, fica desligada por padrão |
| Debezium | O publicador por consulta do monólito resolveria sem o contêiner do Connect, que tem limite previsto de 1.024 MB | Manter, porque Kafka com leitura do WAL é o que você quer mostrar no currículo |
| Coletor OpenTelemetry | Um contêiner a mais para repassar dados | Serviços enviam OTLP direto ao Tempo |
| Spring Cloud Contract ou Pact | O Contract saiu do Spring Cloud 2026.0 | JSON Schema para eventos e OpenAPI versionado, com o cliente TypeScript gerado dele |
| Dois apps React | Builds e componentes duplicados | Um app, com o admin em pacote carregado sob demanda |
