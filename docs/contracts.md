# Contratos

Rascunho da fase 0. Na implementação, a fonte passa a ser `contracts/`: OpenAPI e JSON Schema conferidos nos testes.

## Regras gerais

- Tudo sob `/api/v1`. O monólito usa `/auth`, `/orders` e `/payments` sem prefixo; aqui ficam iguais.
- Ids são UUID. Dinheiro vai como texto decimal (`"349.90"`) para não perder precisão no JavaScript. Datas em UTC, ISO 8601.
- Listas usam cursor: `?limit=20&cursor=...` devolve `{ "items": [], "nextCursor": null }`. Limite máximo de 100. A busca usa página, com teto de 10.000 resultados.
- Erros no formato RFC 9457:

```json
{
  "type": "about:blank",
  "title": "Estoque insuficiente",
  "status": 409,
  "code": "OUT_OF_STOCK",
  "detail": "Um ou mais produtos não têm a quantidade pedida.",
  "correlationId": "0b0f4c5e-6f0c-4a57-9d0e-0a3f2b9f5a11",
  "errors": [{ "field": "items[0].quantity", "message": "Disponível: 0" }]
}
```

| Status | Uso |
|---|---|
| 400 | JSON inválido, `Idempotency-Key` ausente |
| 401 / 403 | Sem token válido / sem permissão. 403 também para `ADMISSION_REQUIRED` |
| 404 | Não existe ou pertence a outro usuário |
| 409 | `OUT_OF_STOCK`, `PRICE_CHANGED`, `ORDER_LIMIT_EXCEEDED`, `IDEMPOTENCY_KEY_REUSED`, `INVALID_ORDER_STATE` |
| 422 | Validação de campos |
| 429 | Limite excedido, com `Retry-After`. `RATE_LIMITED` no gateway, `TOO_MANY_ATTEMPTS` no bloqueio de login |
| 503 / 504 | Serviço fora / tempo esgotado |

Hoje o pedido de outra pessoa retorna 403. Passa a 404, para não revelar que o id existe.

## Rotas

### identity

| Método e rota | Acesso | Observação |
|---|---|---|
| `POST /auth/register` | público | Regras de nome, telefone e senha atuais (8 caracteres a 72 bytes) |
| `POST /auth/login` | público | Devolve access token; refresh vai em cookie |
| `POST /auth/refresh` | cookie | Troca o refresh token |
| `POST /auth/logout` | usuário | Revoga todas as sessões, como hoje |
| `GET, PUT /users/me` | usuário | Nome e telefone |
| `PUT /users/me/password` | usuário | Exige a senha atual e revoga as sessões |
| `GET /admin/users` | ADMIN | Paginado (fase 6) |
| `GET /.well-known/jwks.json` | interno | Chaves públicas |

Access token, RS256, 5 minutos:

```json
{
  "iss": "https://identity.ecommerce.local",
  "aud": "ecommerce-api",
  "sub": "uuid do usuário",
  "name": "Nome",
  "roles": ["USER"],
  "sid": "uuid da sessão",
  "jti": "uuid",
  "iat": 0,
  "exp": 300
}
```

O e-mail não vai no token. O refresh token é aleatório, guardado como hash, em cookie `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth`, por 7 dias. Reutilizar um refresh já trocado revoga a família inteira, com 10 s de tolerância para duas abas renovando juntas. Das cópias criadas nesse intervalo, só uma continua: quando ela é trocada, as outras também são, e usá-las depois revoga a sessão.

### catalog

| Método e rota | Acesso |
|---|---|
| `GET /products`, `GET /products/{id}`, `GET /categories` | público; produto traz `available`, atualizado por evento, e `rating` (média e quantidade, ou nulo) |
| `GET /products/{id}/reviews`, `GET /reviews/featured` | público; só leitura, com avaliações de demonstração |
| `GET /media/{hash}-{largura}.jpg` | público, cache imutável |
| `GET, POST /admin/products`, `PUT /admin/products/{id}` | ADMIN |
| `POST /admin/products/{id}/archive` | ADMIN |
| `POST /admin/products/{id}/images` | ADMIN; até 6 MB, e o gateway espera 30 s pela resposta |
| `POST, PUT, DELETE /admin/categories` | ADMIN |

`PUT` exige a versão do produto e devolve 409 se outra pessoa editou antes.

### order

| Método e rota | Acesso | Observação |
|---|---|---|
| `GET /stock?productIds=` | público | Só `IN_STOCK`, `LOW_STOCK` ou `OUT_OF_STOCK` |
| `POST /orders` | usuário | `Idempotency-Key`; `X-Admission-Token` se houver fila |
| `GET /orders`, `GET /orders/{id}` | dono | |
| `POST /orders/{id}/payments` | dono | `Idempotency-Key`; responde 202 |
| `GET /admin/orders`, `GET /admin/orders/{id}` | ADMIN | Filtros por estado e período |
| `POST /admin/orders/{id}/ship`, `/deliver`, `/refund` | ADMIN | `refund` só em reconciliação |
| `GET /admin/stock`, `POST /admin/stock/{productId}/replenishments` | ADMIN | Só soma; registra autor e motivo. O `POST` exige `Idempotency-Key` |
| `GET /admin/sales?from=&to=` | ADMIN | Receita, pedidos, ticket médio, série diária |

```http
POST /api/v1/orders
Authorization: Bearer ...
Idempotency-Key: 6b1c7a4e-3d0b-4b77-a2e7-1b8f0c0f8d55

{ "items": [{ "productId": "uuid", "quantity": 1, "expectedUnitPrice": "349.90" }] }
```

```json
{
  "id": "uuid",
  "status": "AGUARDANDO_PAGAMENTO",
  "total": "349.90",
  "expiresAt": "2026-12-22T18:15:00Z",
  "serverTime": "2026-12-22T18:00:00Z",
  "items": [{ "productId": "uuid", "name": "Teclado mecânico", "unitPrice": "349.90", "quantity": 1 }]
}
```

`serverTime` permite que o contador da loja funcione com o relógio do aparelho errado.

`Idempotency-Key`: por usuário e operação, válida por 24 horas. Mesmo corpo devolve a resposta original; corpo diferente, 409. Requisições simultâneas com a mesma chave criam um pedido só. A repetição do checkout traz o `serverTime` atual, para o contador não recomeçar. Erros não são guardados, então dá para repetir após um 409 de estoque.

Pagamento: `{ "method": "PIX_SIMULADO", "scenario": "APROVAR" }`. Cenários `APROVAR`, `RECUSAR` e `ATRASAR`.

### search

| Método e rota | Acesso |
|---|---|
| `GET /search?q=&category=&minPrice=&maxPrice=&inStock=&sort=&page=&size=` | público |
| `GET /search/suggest?q=` | público |
| `POST /admin/search/reindex`, `GET /admin/search/reindex` | ADMIN |

`sort`: `relevance`, `price_asc`, `price_desc`, `newest`, `best_selling`. Sem `q`, `relevance` vira `newest`. `page` começa em 1, `size` vai até 100 e a busca mostra até 10.000 resultados.

```json
{
  "items": [{
    "id": "uuid", "name": "Teclado mecânico", "description": "Layout ABNT2", "price": "349.90",
    "categories": [{ "id": "uuid", "name": "Periféricos" }],
    "image": { "url": "/media/teclado.webp", "alt": "Teclado visto de cima" },
    "available": true,
    "highlights": { "name": [[0, 7]], "description": [] }
  }],
  "page": 1, "size": 20, "total": 1,
  "facets": {
    "categories": [{ "id": "uuid", "name": "Periféricos", "count": 1 }],
    "inStock": 1,
    "price": { "min": "349.90", "max": "349.90" }
  }
}
```

O destaque vai como posições `[início, fim)` no texto, nunca como HTML. A contagem por categoria ignora a categoria escolhida, para a loja continuar mostrando as outras. `suggest` devolve até 8 pares de `id` e `name`. Com o Elasticsearch fora, as duas rotas respondem `503 SEARCH_UNAVAILABLE`, e a loja oferece a navegação por categoria.

O `POST` da reindexação responde 202, ou `409 REINDEX_RUNNING` se já houver uma em andamento.

### waiting-room

| Método e rota | Acesso | Observação |
|---|---|---|
| `GET /queues/by-product/{productId}` | público | Diz se há fila |
| `POST /queues/{id}/entries` | usuário | Entrar de novo devolve o mesmo lugar |
| `GET /queues/{id}/entries/me` | usuário | Posição, estimativa, `nextPollMs`; quando admitido, `admissionToken` |
| `DELETE /queues/{id}/entries/me` | usuário | Sai da fila |
| `GET, POST, PUT /admin/queues` | ADMIN | Produtos, vagas simultâneas, validade, início |

Token de entrada, RS256, 10 minutos: `iss` do waiting-room, `aud` `order`, `sub` do usuário, `queueId`, `productIds`, `jti`.

### gateway

| Método e rota | Acesso |
|---|---|
| `GET /status` | público |
| `GET /admin/status` | ADMIN |

## Rate limit

São pontos de partida, a ajustar com os testes de carga.

| Rota | Chave | Limite |
|---|---|---|
| Geral | endereço | 100/s, rajada de 200 |
| Geral, com token válido | conta | 20/s, rajada de 60 |
| `POST /auth/login` | endereço | 30/min, rajada de 30 |
| `POST /auth/register` | endereço | 10/min, rajada de 10 |
| `POST /auth/refresh` | endereço | 60/min, rajada de 60 |

Os limites se somam. A resposta é `429` em `problem+json`, com código `RATE_LIMITED` e `Retry-After` em segundos. Endereços IPv6 contam por rede /64. Sem Redis, tudo passa.

`identity` bloqueia o login por 15 minutos: 10 falhas em 15 minutos por endereço, ou 50 por conta. Os testes de carga chamam os serviços pela rede interna, sem passar pelo gateway.

## Eventos

O nome do tópico tem a versão do contrato. Mudança que quebra consumidor cria `v2`.

| Tópico | Chave | Tipos | Consumidores |
|---|---|---|---|
| `catalog.product.v1` | productId | `product.upserted`, `product.archived` | order (réplica), search (índice), catalog (cache) |
| `order.order.v1` | orderId | `order.created`, `order.paid`, `order.cancelled`, `order.payment_late`, `order.refunded` | search usa `order.paid` para mais vendidos |
| `order.stock.v1` | productId | `stock.availability_changed` | catalog (disponibilidade na lista), search |
| `waitingroom.queue.v1` | queueId | `queue.scheduled`, `queue.updated`, `queue.closed` | order |

Três partições por tópico. O dead letter topic segue `{tópico}.{grupo}.dlt` e guarda a mensagem original com o motivo da falha. O reenvio é manual: `./dev.ps1 replay {tópico}`.

Cada tipo tem um JSON Schema em [contracts/events](../contracts/events), conferido nos testes de quem grava e de quem lê. Cabeçalhos: `id`, `eventType`, `traceparent` e `correlationId`. Corpo de exemplo:

```json
{
  "eventId": "uuid",
  "eventType": "product.upserted",
  "occurredAt": "2026-12-22T18:00:00Z",
  "aggregateId": "uuid",
  "aggregateVersion": 7,
  "data": {
    "name": "Teclado mecânico",
    "description": "Layout ABNT2 com switches táteis",
    "price": "349.90",
    "status": "ACTIVE",
    "categories": [{ "id": "uuid", "name": "Periféricos" }],
    "images": [{ "url": "/media/teclado.webp", "alt": "Teclado visto de cima" }],
    "createdAt": "2026-12-22T17:00:00Z"
  }
}
```

O evento leva o estado completo do produto, então o consumidor não precisa chamar o catálogo. Renomear uma categoria gera um evento por produto dela.

Tabela de outbox, com os nomes que o Event Router do Debezium espera:

```sql
CREATE TABLE outbox_event (
    id            uuid PRIMARY KEY,
    aggregatetype varchar(255) NOT NULL,
    aggregateid   varchar(255) NOT NULL,
    type          varchar(255) NOT NULL,
    payload       jsonb NOT NULL,
    traceparent   varchar(55),
    correlation_id varchar(64),
    created_at    timestamptz NOT NULL DEFAULT clock_timestamp()
);
```

`type`, `traceparent` e `correlation_id` viram cabeçalhos por configuração (`table.fields.additional.placement`). O usuário do Debezium só tem `SELECT` nessa tabela, além da permissão de replicação.
