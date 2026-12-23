# ADR 0010: telemetria sem coletor e contratos sem Pact

Situação: proposto, 22/12/2026

## Decisão
Métricas pelo Actuator para o Prometheus. Rastros por OTLP direto ao Tempo, vistos no Grafana. O `traceparent` é gravado no outbox e enviado como cabeçalho do Kafka, ligando a requisição ao worker. Logs em JSON no console, com correlation id e trace id.

Eventos têm JSON Schema, conferido nos testes de quem produz e de quem consome. O OpenAPI de cada serviço é versionado; o CI falha se ele divergir do código, e o cliente TypeScript é gerado dele.

## Consequências
Menos um contêiner. Trocar o destino dos rastros exige mudar a configuração dos serviços. Não há busca central de logs. A documentação lida do Event Router não cita `traceparent`, então a ligação entre rastros precisa ser provada na fase 2.
