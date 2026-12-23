# Resultados das fases 5 e 6

Medido em 23/12/2026 num Ryzen 5 5600G (6 núcleos, 12 threads), 15,3 GB de RAM, Windows 11, Docker com 9,7 GiB. A loja foi servida pelo nginx do contêiner e falou com a API de verdade.

## O que ficou pronto

- Loja: início, busca com sugestões e filtros, produto com avaliações, carrinho, checkout com contador, pagamento aprovado, recusado e atrasado, login, conta e pedidos.
- Painel: visão geral, produtos com envio de foto, estoque, pedidos, vendas, usuários e saúde dos serviços.
- Avaliações vêm do `catalog`, pela API, com nota média, distribuição e paginação.
- As sugestões da busca aceitam erro numa palavra inteira: "tevlado" e "tecldo" trazem os teclados. Uma palavra incompleta e errada, como "tevla", ainda não traz nada.

A sala de espera ficou para a fase 7, junto do serviço que a controla.

## Testes

| Conjunto | Resultado |
|---|---|
| Serviços e bibliotecas, `./mvnw verify` | 632 testes, nenhuma falha, 6 min 56 s |
| Loja e painel, Vitest | 105 testes |
| 20 telas em dois tamanhos, Playwright com API simulada | 40 testes, sem violação do axe, erro no console ou rolagem lateral |
| Fluxos na plataforma no ar, Playwright | 4 testes, duas rodadas seguidas |
| `./dev.ps1 smoke` | Passou |
| `./dev.ps1 race` | 200 compras do último item com duas instâncias do `order`: 1 aceita, 199 `OUT_OF_STOCK`, em 1,8 s. Uma rodada anterior, com o computador ocupado, levou 6,2 s com o mesmo resultado |

## Quedas

`./dev.ps1 failures` derruba um serviço por vez e testa logo em seguida.

| Fora do ar | Logo após a queda | Voltou sozinho em |
|---|---|---|
| `order` | Loja, login e busca funcionam. Compra e pedidos respondem 503 | 9,7 s |
| `search` | Só a busca para | 13,2 s |
| Elasticsearch | Só a busca para | 29,7 s |
| Redis | Nada para | 0,1 s |
| PostgreSQL | Produtos e busca funcionam. Login, compra e pedidos respondem 503 | 10,6 s |

O tempo conta depois de religar o contêiner. `identity` e `catalog` também caíram e voltaram, mas o tempo deles não ficou registrado nesta rodada. A tabela completa anterior está na [fase 4](phase-4-results.md).

## Velocidade da loja

Mediana de três aberturas com o cache vazio, no Chromium. Outros programas usavam o computador, e uma segunda medição deu quase o mesmo: 3.020 ms no início e 3.636 ms em produtos, no celular simulado. O celular é simulado: Pixel 7, rede de 1,6 Mb/s com 150 ms de atraso e processador 4 vezes mais lento.

| Página | LCP | CLS |
|---|---|---|
| Início, desktop | 140 ms | 0,002 |
| Produtos, desktop | 216 ms | 0,010 |
| Início, celular simulado | 3.096 ms | 0,000 |
| Produtos, celular simulado | 3.616 ms | 0,000 |

O [ADR 0009](adr/0009-frontend.md) pede LCP abaixo de 2,5 s, e o celular simulado não chega lá. A tela só aparece depois de baixar e executar o JavaScript: 147,8 KB no arquivo principal e 177 KB na página inicial inteira, comprimidos. Baixar disso exige montar a página no servidor ou gerar o início pronto no build.

A rolagem da página inicial, numa RX 6600, ficou em 5,6 ms por quadro (p50) e 11,1 ms (p99). Dez de 3.247 quadros passaram de 25 ms.

## Memória

Depois da compra completa e dos testes de fluxo, os 11 contêineres usavam 4,0 GiB. Os maiores: Elasticsearch 1,2 GiB, Connect 878 MiB e Kafka 451 MiB.

## Problemas encontrados pelos testes

- Um endereço com caractere de controle em `voltar` levava a pessoa para outro site depois do login.
- O painel lia o preço "1.234" como 1 real e 23 centavos.
- A página de saúde do painel não tratava um serviço em estado desconhecido.
- "Sair de todos os aparelhos" levava para o login em vez do início.
- A imagem dos serviços não era construída do zero, porque a pasta `/media` já existe na imagem base.
- O teste de cache falhava às vezes ao começar logo depois do teste que pausa o Redis.
