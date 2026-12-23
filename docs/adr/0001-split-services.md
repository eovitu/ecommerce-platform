# ADR 0001: seis serviços, com pedido, estoque e pagamento juntos

Situação: proposto, 22/12/2026

## Contexto
O monólito confirma pagamento, baixa estoque e muda o pedido numa transação só. Separar isso exigiria uma saga com compensações.

## Decisão
Seis serviços: gateway, identity, catalog, order, search e waiting-room. `order` fica com pedido, estoque e pagamento. Cada serviço tem banco, usuário e migrations próprios na mesma instância de PostgreSQL. Entre serviços, eventos; HTTP interno só na reindexação e, na fase 1, na consulta de preço.

## Consequências
A venda continua ACID. Produto e usuário não podem mais ser barrados por chave estrangeira, então são arquivados ou desativados. `order` guarda uma réplica do produto, atrasada em condições normais por pouco tempo. A instância única de PostgreSQL é ponto único de falha.
