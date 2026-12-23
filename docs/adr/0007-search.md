# ADR 0007: Elasticsearch como cópia descartável, com um worker entre ele e os eventos

Situação: aceito, 22/12/2026. A proposta gravava no índice direto do consumidor e reindexava por uma API interna do `catalog`.

## Decisão
O documento da busca junta três fontes: produto (`catalog`), disponibilidade e vendas (`order`). O serviço `search` guarda essa junção numa tabela própria, uma linha por produto. Cada mudança aumenta a revisão da linha. Um worker lê as linhas com revisão ainda não indexada e as grava em lote no Elasticsearch, com a revisão como versão externa.

A reindexação lê a mesma tabela. Ela cria outro índice, grava as mudanças novas nos dois, copia em lotes, confere a contagem e troca o alias `products` numa operação só. Se o índice não existir, o worker refaz sozinho. Só uma instância trabalha por vez, com trava no PostgreSQL, e outra continua de onde ela parar.

O analisador usa `minimal_portuguese`. Num conjunto de 38 pares que deveriam se encontrar e 22 que não deveriam, comparei os cinco radicais de português da Elastic:

| Radical | Não juntou, de 38 | Juntou errado, de 22 |
|---|---|---|
| `minimal_portuguese` | 8 | 0 |
| `light_portuguese` | 6 | 8 (bolsa e bolso, prato e prata) |
| `portuguese_rslp` | 9 | 15 |
| `portuguese` e `brazilian` | 16 e 18 | 14 |

Quem digita sem acento ("botoes", "lencois") era o motivo de quase todas as faltas. Três regras devolvem o acento desses plurais antes do radical, e as faltas caíram de 8 para 2, ainda sem juntar errado.

## Consequências
O Elasticsearch fora do ar não atrasa o consumo do Kafka nem manda evento para o dead letter topic. Não há API interna no `catalog`, e refazer o índice não depende dele.

O custo é uma cópia dos produtos no PostgreSQL e um passo a mais até o índice. A busca atrasa em relação ao catálogo. O total vendido só conta vendas que ainda estavam no tópico (7 dias) quando o serviço subiu pela primeira vez.

São 2.048 MB no perfil busca. O PostgreSQL faria uma busca textual aceitável com menos, mas o Elasticsearch é requisito.
