# Kafka neste projeto

Projeto pessoal, em ambiente local, com um broker. Não é uso em produção nem demonstra alta disponibilidade.

## O que foi feito

O serviço de catálogo publica produto e preço, e o de pedidos mantém uma cópia para vender sem chamar o catálogo. No sentido inverso, o de pedidos avisa quando um produto esgota ou volta, e o catálogo mostra isso na lista.

1. A transação que muda o produto ou o estoque também grava uma linha na tabela de outbox.
2. O Debezium lê essa linha no WAL do PostgreSQL e publica no Kafka.
3. O consumidor grava o id do evento na mesma transação do efeito, então um evento repetido não muda nada.
4. Um evento que falha é tentado mais cinco vezes, com espera crescente, e vai para o dead letter topic. Um comando o devolve depois da correção.

Java 21, Spring Boot 4.2, Spring Kafka 4.2, Kafka 4.4 (KRaft), Debezium 3.8 e PostgreSQL 18.

## O que foi medido

Num Ryzen 5 5600G com 15,3 GB de RAM, tudo na mesma máquina. Detalhes em [resultados da fase 2](phase-2-results.md).

- Com cerca de 200 eventos por segundo, metade chegou ao outro serviço em até 120 ms e 99% em até 209 ms.
- Uma instância do consumidor aplicou 787 eventos por segundo numa carga de 20.000.
- Com o Kafka parado por 3 minutos, 2.185 compras foram aceitas e nenhuma foi recusada. Os 2.347 eventos atrasados foram aplicados 17,6 s depois da volta.
- Com o consumidor derrubado no meio de 10.000 eventos, 200 foram entregues de novo e nenhum teve efeito repetido.

## Para o currículo

> Plataforma de e-commerce em microsserviços (projeto pessoal): Java 21, Spring Boot, PostgreSQL, Kafka e Debezium. Implementei transactional outbox com leitura do WAL, consumidores idempotentes e dead letter topic. Em testes locais de falha, com o Kafka parado por 3 minutos, o sistema aceitou 2.185 compras e entregou todos os eventos pendentes depois da volta.

Versão de uma linha:

> Comunicação entre microsserviços com Kafka, Debezium e outbox, com testes de queda do broker, do consumidor e do banco.

## Para a entrevista

**Por que usar outbox?**
Porque gravar no banco e no Kafka são duas operações, e uma pode falhar depois da outra. Se o evento é gravado na mesma transação do pedido, ou os dois existem, ou nenhum existe.

**Por que Debezium, e não um job que lê a tabela?**
O job também funciona, e no meu projeto anterior era assim, com RabbitMQ. O Debezium lê o log do PostgreSQL, então não fica consultando a tabela e guarda a posição em que parou. O custo é mais um processo, que aqui usa cerca de 590 MB. Num sistema pequeno eu ficaria com o job.

**O que acontece com um evento repetido?**
O Kafka entrega pelo menos uma vez, então repetição é normal. Eu gravo o id do evento junto com o efeito, na mesma transação. Se o id já existe, não faço nada.

**E se chegarem fora de ordem?**
A chave da mensagem é o id do produto, então os eventos dele ficam na mesma partição, em ordem. Além disso, cada evento leva a versão do produto, e o consumidor ignora uma versão menor ou igual à que já tem.

**E se o Kafka cair?**
A venda continua, porque a compra só depende do PostgreSQL. Os eventos ficam no outbox e no WAL, e o Debezium segue de onde parou. Nesse período, o catálogo mostra a disponibilidade antiga, mas não vende a mais: quem confere o estoque é o banco de pedidos.

**Como o Debezium pode causar problema no banco?**
Se ele parar, o PostgreSQL guarda o WAL até ele voltar, e isso pode encher o disco. Limitei a 4 GB. Se passar disso, ele relê a tabela de outbox, e os repetidos são ignorados. Testei apagando os slots.

**O que é o dead letter topic?**
É para onde vai o evento que falhou em todas as tentativas, para não travar os outros. Separei dois casos: dado com defeito vai para lá, mas banco fora do ar não, porque nesse caso basta esperar.

**Qual problema você encontrou testando?**
Com o Kafka parado por 40 segundos, tudo voltava rápido. Com 3 minutos, demorava mais 5 para voltar. O Kafka Connect esperava um segundo processo que não existia no meu ambiente. Ajustei a configuração e repeti o teste: voltou em 17,6 segundos.

**O que falta para produção?**
Pelo menos três brokers com réplicas, TLS e autenticação no Kafka, alertas para o atraso dos consumidores e para o WAL retido, e testes em mais de uma máquina.
