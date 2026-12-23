# ADR 0004: outbox lido pelo Debezium e publicado no Kafka

Situação: aceito e implementado na fase 2, 22/12/2026

## Contexto
O publicador atual consulta o outbox a cada 5 s e espera a confirmação de cada mensagem com o lote bloqueado. Funciona, mas é lento e só atende um consumidor por fila.

## Decisão
Um Kafka Connect com três conectores (catalog, order, waiting-room) usando `pgoutput` e o Outbox Event Router. A linha fica 3 dias na tabela. Consumidores guardam o id do evento na transação do efeito. Erro de dado vai ao dead letter topic após cinco novas tentativas; dependência fora do ar é tentada sem limite.

## Consequências
A entrega é pelo menos uma vez, com ordem por agregado. Surgem um processo a mais (limite previsto de 1.024 MB) e slots de replicação que precisam de vigilância. As tentativas seguram a partição por até 31 s, em troca de manter a ordem.
