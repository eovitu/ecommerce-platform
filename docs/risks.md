# Riscos

Ordenados pelo estrago que causam. A última coluna diz onde o risco é verificado.

| # | Risco | O que fazer | Prova |
|---|---|---|---|
| 1 | Memória. O plano soma 7,8 GiB dos 9,7 GiB do Docker, e com o Docker cheio restam pouco mais de 5 GB para o Windows. Swap esconderia a falta de memória como lentidão | Limites por contêiner, perfis separados, medir a cada fase e vigiar o swap nos testes de carga. Se faltar: reduzir heaps, depois rodar busca e observabilidade em momentos diferentes. Mais RAM resolveria | Todas as fases |
| 2 | Escopo. São seis serviços, dois painéis e nove fases | Fase só termina com testes passando. Cortes possíveis sem quebrar o resto: destaque na busca, mais vendidos, upload de imagem | Fim de cada fase |
| 3 | Carga medida no mesmo PC que gera a carga | Relatar máquina, limites, perfil e uso de CPU do k6. Os números valem para este ambiente e não preveem produção | Fase 8 |
| 4 | Vender a mais | `UPDATE` condicional, constraint, ordem fixa de bloqueio. O Redis nunca decide | Fase 1, com duas instâncias de `order`. Fase 3: testes de concorrência com a trava, última unidade vendida uma vez só com o Redis pausado e, na [medição](phase-3-results.md), reservado igual à soma das reservas |
| 5 | WAL enche o disco com o Connect parado | `max_slot_wal_keep_size` de 4 GB e alerta. Passando disso o slot é perdido, e a tabela de outbox (3 dias) serve para republicar | Fases 2 e 8 |
| 6 | Slot de um banco parado segura o WAL dos outros, por ser uma instância só de PostgreSQL | Heartbeat do Debezium com gravação periódica em cada banco | Fase 2 |
| 7 | Queda do Elasticsearch manda tudo para o dead letter topic | O consumidor só grava no banco da busca, e um worker separado fala com o Elasticsearch | Fase 4: [`./dev.ps1 search`](phase-4-results.md) confere que nada foi para o dead letter topic |
| 8 | Pico de login. BCrypt consome CPU de propósito e pode derrubar `identity` | Concorrência limitada, resposta 503 rápida com `Retry-After`, refresh sem BCrypt | Fase 8 |
| 9 | Token já emitido vale até 5 minutos após logout, troca de senha ou perda do papel ADMIN | Aceito no ADR 0005. A alternativa é consultar uma lista de revogação a cada requisição | Fase 1 |
| 10 | Preço muda entre a vitrine e o checkout | `expectedUnitPrice` e `409 PRICE_CHANGED` | Fases 1 e 2 |
| 11 | Fila ativada, mas `order` ainda não sabe | Ativação agendada com 30 s ou mais e confirmação visível no admin | Fase 7 |
| 12 | Redis descarta dados da fila por falta de memória | Política `volatile-lru`: só chaves com TTL são descartadas, e as da fila não têm TTL. AOF ligado | Fase 7 |
| 13 | Uma pessoa com várias contas ocupa vários lugares na fila | Limite de cadastro por IP. Não há proteção completa sem verificação de identidade | Documentado |
| 14 | Rate limit por IP atrás de proxy: cabeçalho forjado ou todos com o mesmo IP | O gateway descarta `X-Forwarded-*`, `Forwarded` e `X-Client-Ip` do cliente e usa o endereço da conexão. No Docker Desktop os visitantes ainda podem aparecer com um só | Fase 3: teste com cabeçalho forjado e IPv6 contado por /64 |
| 15 | O gateway libera tudo se o Redis cair | Aceito: parar a loja seria pior. `identity` mantém o próprio limite no PostgreSQL | Fase 3: teste com o Redis pausado e [`./dev.ps1 redis`](phase-3-results.md) |
| 16 | Spring Boot 4.2 e Debezium 3.8 são muito novos | Versões fixas, testes de integração desde a fase 1, volta prevista para Boot 4.1.4 | Fase 1 |
| 17 | PostgreSQL, Kafka, Redis e gateway têm uma instância cada | Aceito neste ambiente. O README dirá que não é alta disponibilidade | Fase 8 |
| 18 | Motion prejudica desempenho ou acessibilidade | Só `transform` e `opacity`, `prefers-reduced-motion`, orçamento de tamanho no CI | Fase 5 |
| 19 | Imagens de produto sem licença | Só imagens próprias, geradas ou de domínio público, com a origem registrada | Fase 5 |

## Repositório atual

O Spring Boot 4.0 da demo sai do suporte gratuito em 31/12/2026. A atualização será tratada à parte.
