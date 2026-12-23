# tátil

Plataforma de e-commerce de estudo.

![Página inicial da tátil, a loja do projeto](docs/capa.jpg)

<p align="center">
  <a href="https://www.eovitu.com.br"><img src="docs/readme/portfolio.svg" height="44" alt="Portfólio"></a>
  <a href="https://www.linkedin.com/in/eovitu"><img src="docs/readme/linkedin.svg" height="44" alt="LinkedIn"></a>
</p>

[![CI](https://github.com/eovitu/ecommerce-platform/actions/workflows/ci.yml/badge.svg)](https://github.com/eovitu/ecommerce-platform/actions/workflows/ci.yml)

Loja e painel de administração em React sobre cinco serviços em Java, feitos para continuar vendendo certo quando muita gente chega junto ou quando uma parte cai.
A loja é fictícia e nenhum pagamento real é processado.

**[Abrir a loja de demonstração](https://tatil-loja.vercel.app)**: roda inteira no navegador, com dados de exemplo. Os serviços em Java, o Kafka e os bancos rodam só na sua máquina, com o Docker.

**Stack:** Java 21, Spring Boot 4, Spring Cloud Gateway, PostgreSQL 18, Redis 8, Kafka 4 com Debezium, Elasticsearch 9,
React 19, TypeScript, Vite, Tailwind, Docker Compose, Testcontainers e Playwright.

<p align="center">
  <img src="docs/readme/1.svg" width="270" alt="200 compras ao mesmo tempo e uma só leva a última unidade">
  <img src="docs/readme/2.svg" width="270" alt="0 eventos perdidos com Kafka e banco caindo">
  <img src="docs/readme/3.svg" width="270" alt="781 testes, boa parte em bancos e filas reais">
</p>

## Problemas que o projeto resolve

- **Duas pessoas comprando a última unidade.** A reserva é uma atualização atômica no PostgreSQL e vale 15 minutos.
  Uma trava no Redis alivia a disputa, mas quem garante o estoque é o banco. [A prova](tests/concurrency/last-unit.mjs) manda 200 compras juntas a duas instâncias do serviço.
- **Pagamento que chega depois do prazo.** O estoque já voltou, então o pedido vai para uma lista de reconciliação no painel em vez de virar uma venda sem produto.
- **Pedido ou pagamento enviado duas vezes.** A `Idempotency-Key` devolve a primeira resposta.
- **Evento perdido entre o banco e a fila.** Cada serviço grava o evento na mesma transação do dado. O Debezium lê o log do PostgreSQL e publica no Kafka, e os consumidores ignoram repetição.
- **Serviço fora do ar.** Sem a busca, a loja mostra o catálogo. Sem o Redis, tudo continua, mais devagar. A página de saúde mostra o que caiu.
- **Busca com erro de digitação.** "tecldo" encontra os teclados, na busca e nas sugestões.

Como as peças se ligam está na [arquitetura](docs/architecture.md).

## Como executar

Você precisa do Docker Desktop. Deixe 8 GB de memória para ele: a plataforma inteira usou 4,0 GiB depois de uma compra completa e dos testes.

```powershell
./dev.ps1 up
```

O primeiro comando cria as senhas e a chave dos tokens no seu computador, constrói as imagens e espera tudo ficar pronto.

| Endereço | O que é |
| --- | --- |
| <http://localhost:3000> | Loja |
| <http://localhost:3000/admin> | Painel, com a conta de administrador que está no `.env` |
| <http://localhost:8080/swagger-ui.html> | API |

`./dev.ps1 down` para tudo e mantém os dados.

## Testes

| Comando | O que faz |
| --- | --- |
| `./dev.ps1 test` | Testes dos serviços, com PostgreSQL, Redis, Kafka e Elasticsearch em contêineres (precisa do Java 21) |
| `npm test` em `web` | Testes da loja e do painel |
| `npx playwright test` em `web` | Cada tela em dois tamanhos, com acessibilidade, e os fluxos de compra e de painel na plataforma no ar |
| `./dev.ps1 smoke` | Uma compra completa pelo gateway |
| `./dev.ps1 race` | 200 pessoas disputam a última unidade do Teclado Menta |
| `./dev.ps1 failures` | Derruba um serviço por vez e mede a volta |
| `./dev.ps1 events` | Derruba Kafka, Connect, banco e consumidor e confere cada evento |
| `./dev.ps1 redis`, `search`, `lock`, `cache` | Provas do cache, da busca e da trava de compra |

São 632 testes nos serviços, 105 na loja e no painel e 44 no Playwright. O CI roda todos eles, mais a compra pelo gateway, a cada push na `main` e em cada pull request.

Os números medidos, com a máquina usada, estão nos resultados de cada fase: [serviços](docs/phase-1-results.md), [eventos](docs/phase-2-results.md), [Redis](docs/phase-3-results.md), [busca](docs/phase-4-results.md) e [loja e painel](docs/phase-5-6-results.md).

<details>
<summary><b>Limitações conhecidas</b></summary>

- A fila de espera virtual, o Grafana com rastreamento e o teste de carga com k6 ainda não foram feitos.
- Tudo roda numa máquina só, com uma cópia do banco, do Kafka e do Elasticsearch.
- Kafka, Redis e Elasticsearch conversam sem TLS, dentro da rede interna do Docker.
- No celular com rede lenta simulada, a página inicial leva 3,1 s para aparecer, acima da meta de 2,5 s.
- Produtos e avaliações são de demonstração. A loja mostra avaliações, mas não recebe novas.
- Os scripts de prova foram feitos no PowerShell do Windows.

</details>

Mais em [contratos](docs/contracts.md), [decisões](docs/adr/), [riscos](docs/risks.md), [revisão de segurança](docs/security-review.md), [Kafka neste projeto](docs/kafka-summary.md) e [licenças](docs/licenses.md).

## Autor

Victor Hugo Araujo: [LinkedIn](https://www.linkedin.com/in/eovitu) · [Portfólio](https://www.eovitu.com.br)
