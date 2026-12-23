# Resultados da fase 1

Medido em 22/12/2026 num Ryzen 5 5600G (6 núcleos, 12 threads), 15,3 GB de RAM, Windows 11, Docker com 9,7 GiB. Uma execução de cada prova. Teste de carga com p95 e p99 fica para a fase 8.

## Testes

| Módulo | Testes |
|---|---|
| platform-web e platform-test | 16 |
| identity | 56 |
| catalog | 32 |
| order | 65 |
| gateway | 139 |
| Total | 308, todos passando |

O OSV-Scanner 2.8.0 leu 208 pacotes e não encontrou vulnerabilidade conhecida.

## Última unidade

200 compras simultâneas divididas entre duas instâncias do order: 1 pedido criado, 199 respostas `OUT_OF_STOCK`, em 1.217 ms. As compras foram direto às instâncias, sem passar pelo gateway. Depois, o pagamento atrasado levou o pedido de `CANCELADO` para `RECONCILIACAO_PENDENTE`, e a unidade voltou ao estoque uma única vez.

## Quedas

| Fora do ar | Continua | Para | Volta depois de religar |
|---|---|---|---|
| identity | Produtos, pedidos e compra de quem já entrou | Login | 12,5 s |
| catalog | Login e pedidos | Produtos e compra | 12,9 s |
| order | Login e produtos | Pedidos e compra | 11,8 s |
| postgres | Página de saúde | O resto, com 503 | 1,7 s |

A página de saúde respondeu em todas as quedas. Para identity, catalog e order, ela mostrou `DOWN` entre 13 e 14 s.

Sem o identity, quem já entrou continua por até 5 minutos, que é a validade do token.

A primeira execução encontrou dois erros, já corrigidos: sem o banco, as requisições esperavam 5 s e terminavam em 504, e o order seguia como `UP`. Agora cada tentativa falha em cerca de 3 s com 503. Leituras levam cerca de 6 s, porque o gateway repete uma vez.

## Memória em repouso

| Contêiner | Uso | Limite |
|---|---|---|
| gateway | 197 MiB | 384 MiB |
| identity | 194 MiB | 384 MiB |
| catalog | 186 MiB | 384 MiB |
| order | 215 MiB | 512 MiB |
| postgres | 82 MiB | 768 MiB |
| Total | 874 MiB | 2.432 MiB |

## Limites conhecidos

- O workflow do GitHub Actions foi escrito, mas nunca rodou, porque o repositório ainda não está no GitHub.
- Não há limite de requisições por IP no gateway (fase 3). O limite de tentativas de login já existe no identity.
- Chaves de idempotência vencidas são ignoradas, mas ainda não são apagadas.
- Se 100 pedidos falharem sempre ao expirar, eles ocupam o lote e atrasam os outros.
- O arquivo OpenAPI lista só as respostas de sucesso.
- A tolerância de 4 horas sem o identity para as chaves do token está configurada, mas só foi testada com o cache recente.
