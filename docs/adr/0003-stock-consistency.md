# ADR 0003: o PostgreSQL decide o estoque; a trava do Redis só alivia

Situação: aceito, 22/12/2026

## Contexto
Muitas compras do mesmo item disputam uma linha. Com `SELECT FOR UPDATE`, cada requisição à espera prende uma conexão, e o pool acaba até para quem compra outro produto.

## Decisão
A reserva é um `UPDATE` condicional (`total - reserved >= quantidade`), em ordem de id, com constraint e `expires_at`. Antes de abrir a transação, `order` tenta uma trava por produto no Redis (`SET NX PX`, 3 s, liberada por script que confere o dono). A espera somada de todos os produtos do pedido é de até 500 ms. Sem Redis ou sem trava nesse tempo, a compra segue para o banco. Não há um limite extra de concorrência por instância.

A trava foi medida e fica ligada por padrão. `ORDERS_LOCK_ENABLED=false` desliga.

## Medição
Feita em 22/12/2026, num Ryzen 5 5600G com 15,3 GB de RAM, 9,7 GiB para o Docker e o k6 na mesma máquina. Cada rodada durou 15 s, com duas rodadas por modo, alternadas. Ao mesmo tempo, 100 pessoas compravam o mesmo produto, 20 compravam outros 10 e 20 liam os próprios pedidos. Os pares são as duas rodadas. Para repetir: `./dev.ps1 lock`.

| Medida | Sem trava | Com trava |
|---|---|---|
| Vendas por segundo do item disputado | 300 e 318 | 179 e 177 |
| Vendas por segundo dos outros itens | 62 e 63 | 264 e 254 |
| p95 da leitura de pedidos | 700 e 732 ms | 51 e 52 ms |
| Falhas | 0 e 3 | 0 e 0 |

## Consequências
Nenhuma falha do Redis causa venda a mais. A trava expirar no meio da transação também não. O custo é uma ida ao Redis por produto e menos vendas por segundo do item disputado. Em troca, quem compra outro produto ou lê pedidos deixa de esperar junto.
