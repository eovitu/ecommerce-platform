# Resultados da fase 3

Medido em 22/12/2026 num Ryzen 5 5600G (6 núcleos, 12 threads), 15,3 GB de RAM, Windows 11, Docker com 9,7 GiB. O k6 rodou na mesma máquina e disputou CPU com o sistema. Os números valem para este ambiente e não preveem produção.

## Trava de compra

Cada rodada durou 15 s, duas por modo, alternadas: 100 pessoas comprando o mesmo produto, 20 comprando outros 10 e 20 lendo os próprios pedidos. Os pares são as duas rodadas.

| Medida | Sem trava | Com trava |
|---|---|---|
| Vendas por segundo do item disputado | 300 e 318 | 179 e 177 |
| Mediana da compra do item disputado | 236 e 207 ms | 581 e 580 ms |
| p95 da compra do item disputado | 747 e 797 ms | 723 e 725 ms |
| Vendas por segundo dos outros itens | 62 e 63 | 264 e 254 |
| p95 da leitura de pedidos | 700 e 732 ms | 51 e 52 ms |
| Falhas | 0 e 3 | 0 e 0 |

A trava reduz a venda do item disputado e impede que ele pare o resto da loja. Fica ligada por padrão. No fim, 30.592 reservas vencidas foram canceladas e o estoque reservado bateu com a soma das reservas em todos os produtos.

## Cache da vitrine

50 usuários virtuais lendo a lista e os produtos, duas rodadas por modo.

| Medida | Sem Redis | Com Redis |
|---|---|---|
| Requisições por segundo | 11.032 e 12.770 | 14.989 e 15.376 |
| p95 | 9,2 e 7,8 ms | 7,5 e 7,3 ms |
| Falhas | 0 | 0 |

O catálogo de exemplo é pequeno, e o PostgreSQL já o responde da memória. O ganho maior é tirar trabalho do banco: 500 leituras depois de uma mudança fizeram 4 consultas de produto.

## Mudança de preço e quedas do Redis

| Prova (`./dev.ps1 redis`) | Resultado |
|---|---|
| 30 mudanças de preço | Visíveis na vitrine em 83 ms (p50), 472 ms no pior caso |
| Redis derrubado | Login, vitrine, pedidos e compra continuam. O preço antigo não voltou depois da queda |
| Redis travado, sem responder | O mesmo, com as primeiras requisições em até 415 ms |
| Limite por conta, 100 pedidos de uma vez | 62 aceitos |
| Limite de login, 40 de uma vez | 30 aceitos |
| Limite de cadastro, 20 de uma vez | 10 aceitos |
| Limite por endereço, 600 de uma vez | 250 aceitos, e tudo voltou ao normal 3 s depois |

A disputa da última unidade foi repetida com duas instâncias: 200 compras em 2,0 s, 1 aceita e 199 `OUT_OF_STOCK`.

## Eventos

As provas da fase 2 foram repetidas depois da fase 4, com Redis e busca no ar (`./dev.ps1 events`). As 11 etapas passaram: tráfego normal, 20 mil eventos de uma vez, quedas de Kafka, Connect, consumidor e PostgreSQL, partida sem Kafka, mensagem repetida, mensagem com defeito, duas instâncias e perda do slot de replicação. Em todas, os eventos gravados e aplicados bateram e os dois bancos terminaram iguais.

| Medida | Resultado |
|---|---|
| Do catálogo ao pedido, em tráfego normal | 140 ms (p50), 258 ms (p99) |
| 20 mil eventos de uma vez | 496 aplicados por segundo, o último 40,5 s depois de gravado |
| 40 s sem Kafka | Nenhuma das 506 compras falhou. O atraso zerou 17,3 s depois de religar |
| Slot de replicação perdido | Recuperado pela tabela de outbox em 55,7 s |

## Problemas encontrados pelas provas e pela revisão

- O consumidor novo do `catalog` começava do início do tópico. Com 100 mil eventos na frente, a mudança de preço levava minutos para aparecer. Agora começa do fim e limpa o cache quando recebe as partições.
- O `catalog` bateu no limite de 384 MB 163 vezes sob carga. Com 512 MB, o pico foi de 387 MiB e o limite não foi atingido.
- Com o Redis travado, todas as requisições tentavam a volta ao mesmo tempo. Agora só uma testa.
- Enquanto o cache era limpo, as leituras faziam fila. Agora leem do banco.
- Se a resposta da trava se perdesse, ela só saía ao vencer, em 3 s. Agora é liberada no fim da compra.

## Memória depois da carga

| Contêiner | Uso | Limite |
|---|---|---|
| kafka | 786 MiB | 1.024 MiB |
| connect | 627 MiB | 1.024 MiB |
| postgres | 405 MiB | 768 MiB |
| catalog | 370 MiB | 512 MiB |
| gateway | 287 MiB | 384 MiB |
| order | 262 MiB | 512 MiB |
| identity | 226 MiB | 384 MiB |
| redis | 5 MiB | 128 MiB |
| Total | 2.968 MiB | 4.736 MiB |

## Limites conhecidos

- Sem Redis, o gateway deixa de limitar. O bloqueio de senha errada continua, porque fica no PostgreSQL.
- No Docker Desktop os visitantes podem aparecer com um só endereço, e aí dividem o limite por endereço.
- O usuário do `catalog` no Redis consegue listar os nomes das chaves dos outros serviços, porque `SCAN` não respeita a separação por prefixo. Não lê nem apaga os valores.
- Se o Redis e o PostgreSQL caírem em seguida, a primeira leitura da vitrine pode levar 3 s, até o gateway repetir e achar o cache.
