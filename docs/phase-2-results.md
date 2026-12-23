# Resultados da fase 2

Medido em 22/12/2026 num Ryzen 5 5600G (6 núcleos, 12 threads), 15,3 GB de RAM, Windows 11, Docker com 9,7 GiB, um broker Kafka e um Kafka Connect. Os números são de uma execução, anterior à [revisão de segurança](security-review.md); as provas foram repetidas depois dela. Teste de carga com p95 e p99 da API fica para a fase 8.

## Testes

| Módulo | Testes |
|---|---|
| platform-web, platform-events e platform-test | 44 |
| identity | 57 |
| catalog | 45 |
| order | 81 |
| gateway | 147 |
| Total | 374, todos passando |

## Caminho normal

20 segundos de compras, pagamentos e mudanças de preço pela API, com 200 eventos por segundo gravados no `catalog` ao mesmo tempo. O tempo vai da gravação no outbox ao início da transação no consumidor, medido pelo relógio do PostgreSQL.

| Fluxo | Eventos | p50 | p95 | p99 |
|---|---|---|---|---|
| catalog para order | 4.166 | 120 ms | 190 ms | 209 ms |
| order para catalog | 86 | 102 ms | 176 ms | 204 ms |

Com o intervalo padrão do Debezium, de 500 ms, o p50 do primeiro fluxo era 607 ms. Está em 100 ms.

Com 20.000 eventos gravados de uma vez, uma instância do `order` aplicou 787 por segundo e terminou 25,6 s depois da gravação. Cada evento é uma transação.

## Quedas

Em todas as provas, o script comparou cada evento gravado com os aplicados e, no fim, os preços e a disponibilidade dos dois bancos. Nenhum evento faltou.

| Situação | O que aconteceu |
|---|---|
| Kafka parado por 40 s | 497 compras e 334 mudanças de preço aceitas, nenhuma recusada. 504 eventos aplicados 15,3 s depois de religar |
| Kafka parado por 3 min | 2.185 compras aceitas, nenhuma recusada. 2.347 eventos aplicados em 17,6 s |
| Connect parado por 15 s | 197 compras aceitas. Os slots guardaram 15 e 28 MB de WAL, e 10.194 eventos foram aplicados em 29,2 s |
| Slots de replicação apagados | O Debezium releu a tabela de outbox e recuperou o que faltava em 24,9 s, e em 41,7 s na repetição |
| `order` derrubado com 2.385 de 10.000 eventos aplicados | Terminou os 10.000 em 25,1 s. O Kafka entregou 200 de novo, e todos foram ignorados |
| Duas instâncias do `order`, uma derrubada | A outra assumiu as partições e terminou os 10.000 eventos |
| PostgreSQL derrubado por 5 s | A API respondeu 503 durante a queda. 268 eventos entregues depois, nenhum perdido |
| Serviços reiniciados sem Kafka | Subiram em 11 s, venderam, e voltaram a consumir quando o Kafka voltou |
| Evento repetido e evento antigo | Sem efeito |
| Evento que o consumidor não consegue aplicar | Cinco novas tentativas em 31 s e dead letter topic. Corrigido o defeito, `./dev.ps1 replay` o aplicou |

A disputa da última unidade foi repetida com o código novo: 200 compras em 738 ms, 1 aceita e 199 `OUT_OF_STOCK`. Sem o `catalog`, a compra agora continua, porque o preço vem da cópia local.

## Problemas encontrados pelas provas

- Depois de 3 minutos sem Kafka, o Connect ficou mais 5 parado, à espera de um segundo trabalhador que não existe. A espera foi retirada.
- Com um consumidor morto, a retomada levava 55 s. O prazo para considerá-lo morto caiu de 45 para 15 s.
- O gateway guardava o endereço de cada serviço por até 10 minutos. Quando dois contêineres trocavam de IP, a requisição ia para o serviço errado. Agora são 5 s, e a prova de quedas confere isso. O erro existia desde a fase 1.
- O `kafka-clients` traz versões do `lz4-java` e do `snappy-java` com 6 falhas conhecidas. O projeto fixa as versões corrigidas.

## Memória em repouso

| Contêiner | Uso | Limite |
|---|---|---|
| connect | 587 MiB | 1.024 MiB |
| kafka | 449 MiB | 1.024 MiB |
| order | 227 MiB | 512 MiB |
| catalog | 214 MiB | 384 MiB |
| gateway | 206 MiB | 384 MiB |
| identity | 195 MiB | 384 MiB |
| postgres | 122 MiB | 768 MiB |
| Total | 2.000 MiB | 4.480 MiB |

## Limites conhecidos

- Há um broker e uma cópia de cada partição. Se o disco do Kafka se perder, o que ainda estiver no outbox (3 dias) pode ser republicado; o histórico do tópico não.
- Entre a mudança no `catalog` e a chegada à réplica, o `order` vende pelo preço anterior. O cliente vê o preço que confirmou.
- Se o Connect ficar parado até um slot passar de 4 GB de WAL, o slot é descartado e o Debezium relê o outbox inteiro. Eventos com mais de 3 dias não estariam mais lá.
- Enquanto um evento com defeito é tentado de novo, as três partições do tópico esperam por até 31 s, porque uma thread só cuida delas.
- Eventos de pedido ainda não têm consumidor. O primeiro é a busca, na fase 4.
- O `traceparent` chega ao cabeçalho do Kafka, mas só existe quando o cliente o envia. O rastreamento completo é da fase 8.
- Kafka, Connect e PostgreSQL conversam sem TLS nem senha no Kafka, numa rede interna do Docker. Isso serve só para uso local.
