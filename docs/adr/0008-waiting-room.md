# ADR 0008: fila no Redis e uso do token controlado no PostgreSQL

Situação: proposto, 22/12/2026

## Decisão
Fila em sorted sets, com ordem dada por contador do Redis e mudanças em Lua. O lugar pertence à conta, então é preciso login. A posição é obtida por consulta periódica com intervalo definido pelo servidor. O token de entrada é RS256, de 10 minutos, e seu `jti` é gravado por `order` com chave única na transação do pedido.

## Consequências
Pular a fila chamando a API dá 403, e um token não serve para dois pedidos. Se o pedido falhar por falta de estoque, a transação desfaz o uso e o token continua valendo. O login antes da fila concentra carga em `identity`; quem já tem sessão não passa pelo BCrypt.
