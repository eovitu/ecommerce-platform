# Resultados da fase 4

Medido em 22/12/2026 num Ryzen 5 5600G (6 núcleos, 12 threads), 15,3 GB de RAM, Windows 11, Docker com 9,7 GiB e um nó de Elasticsearch com 768 MB de heap. O catálogo tinha poucas dezenas de produtos ativos, então os tempos não dizem nada sobre um catálogo grande. Teste de carga da busca fica para a fase 8.

## Provas

Todas rodam com `./dev.ps1 search`, pela API, com os contêineres reais.

| Prova | Resultado |
|---|---|
| 15 buscas com acento, plural, erro de digitação e maiúsculas | O produto esperado veio em primeiro nas 15 |
| 30 mudanças de preço | Na busca em 991 ms (p50), 1.106 ms no pior caso. O Elasticsearch mostra gravações novas uma vez por segundo |
| Reposição de estoque e produto arquivado | Na busca em 1,1 s e 0,9 s |
| Compra paga | O último dos mais vendidos passou a primeiro em 2,9 s |
| Reindexação completa com buscas ao mesmo tempo | 35 buscas, nenhuma falha. Três preços alterados durante a cópia apareceram certos |
| Elasticsearch derrubado | A busca responde 503 em 2 a 3 s. Vitrine, login e compra continuam. As mudanças feitas na queda apareceram 32 s depois de religar, e nada foi para o dead letter topic |
| Índice apagado | Refeito sozinho em 13,9 s |

Na primeira subida, o serviço leu 237 mil eventos antigos do Kafka, quase todos de provas anteriores, a uma taxa entre 560 e 720 por segundo. Cada evento é uma transação.

O radical em português foi escolhido por comparação. Os números estão no [ADR 0007](adr/0007-search.md).

## Testes e varreduras

A suíte completa tem 513 testes e passou inteira em 246 s, com a plataforma parada. Na tentativa anterior, com a plataforma e as varreduras rodando junto, 11 testes de cache do `catalog` não começaram porque o banco temporário não respondeu a tempo. Rode a suíte com a plataforma parada.

O OSV-Scanner não achou falha conhecida nas 249 dependências Java. O Gitleaks só achou os valores locais que ficam fora do Git, exemplos, chaves de teste e um falso positivo em relatório de teste.

## Quedas, uma por vez

`./dev.ps1 failures`, com a página de saúde aberta em todas.

| Fora do ar | O que para | Volta sozinho em |
|---|---|---|
| identity | Login | 9,1 s |
| catalog | Vitrine | 9,2 s |
| order | Pedidos e compra | 9,7 s |
| search | Busca | 8,7 s |
| Elasticsearch | Busca | 25,0 s |
| Redis | Nada | 0,1 s |
| PostgreSQL | Login, pedidos e compra. A vitrine segue pelo cache e a busca pelo índice | 4,6 s |

As chamadas que falham recebem 503 em 0,5 a 6 s. A mais lenta é a lista de pedidos sem PostgreSQL. O tempo de volta conta depois de religar o contêiner. A página de saúde levou de 3,7 a 15,1 s para mostrar a queda.

## Problemas encontrados pelos testes e pela revisão

- Com o Elasticsearch travado, a busca esperava 3 minutos. O cliente ignora o `socket-timeout` do Spring Boot e usa um limite próprio. Agora são 3 s.
- O cliente só lança erro a partir do status 500. Um 400 ou 429 passava como resposta normal.
- Uma reindexação que não conseguisse criar o índice ficava em andamento para sempre, e nenhuma mudança chegava à busca. Agora ela falha e o índice no ar continua recebendo.
- Um produto recusado pelo índice fazia falhar a reindexação que o consertaria.
- "Porta" trazia o vinho do Porto. A tolerância a erro agora só entra quando a palavra não existe em produto nenhum.
- O `search` chegou a 353 de 384 MB lendo o histórico. O limite passou a 512 MB.
- A criação dos tópicos estourava a memória do contêiner com oito tópicos de uma vez. Agora cria até três por vez.

## Memória depois das provas

| Contêiner | Uso | Limite |
|---|---|---|
| elasticsearch | 1.223 MiB | 1.536 MiB |
| kafka | 776 MiB | 1.024 MiB |
| connect | 643 MiB | 1.024 MiB |
| postgres | 447 MiB | 768 MiB |
| order | 310 MiB | 512 MiB |
| catalog | 306 MiB | 512 MiB |
| search | 300 MiB | 512 MiB |
| gateway | 268 MiB | 384 MiB |
| identity | 209 MiB | 384 MiB |
| redis | 22 MiB | 128 MiB |
| Total | 4.504 MiB | 6.784 MiB |

## Limites conhecidos

- A busca atrasa cerca de 1 s em relação ao catálogo.
- O total vendido só conta vendas que ainda estavam no Kafka (7 dias) quando o serviço subiu pela primeira vez. Se o banco da busca for perdido, esse total não volta inteiro.
- Há um nó de Elasticsearch, sem réplica. Perder o disco dele custa só o tempo de refazer o índice.
- O tráfego entre `search` e Elasticsearch não usa TLS. A rede é interna e só os dois participam.
- O Connect chegou a 911 de 1.024 MiB logo depois da prova de eventos, que o reinicia várias vezes. Vale medir de novo na fase 8.
- Na época, o autocomplete não corrigia erro de digitação. Isso mudou na [fase 5](phase-5-6-results.md).
- O item da busca traz só a primeira imagem do produto.
