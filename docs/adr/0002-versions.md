# ADR 0002: Spring Boot 4.2 com Spring Cloud 2026.0

Situação: proposto, 22/12/2026

## Contexto
O monólito usa Boot 4.0.8, cujo suporte gratuito acaba em 31/12/2026. O Spring Cloud 2025.1 cobre só Boot 4.0 e 4.1.

## Decisão
Boot 4.2.1, Cloud 2026.0.1, Kafka 4.4.0, Debezium 3.8.0, PostgreSQL 18.7, Elasticsearch 9.5.8 e Redis 8.12.2, com imagens fixas por versão. Java 21 continua.

## Consequências
Suporte até o fim de 2027. As versões são recentes e podem ter defeitos ainda desconhecidos. A volta para Boot 4.1.4 com Cloud 2025.1.6 fica prevista até o fim da fase 1.
