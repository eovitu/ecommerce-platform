# Direção visual

Referências: https://x8.adencys.com/ para o tom e https://loopsii.com/ para a rolagem e o movimento, vistas em 22/12/2026. Delas vieram o ritmo e o espaço, não o código nem as imagens.

## Identidade

**tátil** é uma loja fictícia de periféricos e áudio. O produto aparece recortado, grande e solto, sobre papel claro ou sobre uma cor chapada. As cores vêm em blocos, como peças de montar, e cada produto tem sempre a mesma, na loja e no painel.

| Cor | Valor | Uso |
|---|---|---|
| Tinta | `#121212` | Texto e botões principais |
| Papel | `#EFEFEC` | Fundo das páginas |
| Placa | `#FFFFFF` | Fundo de formulários, listas e painel, com canto de 28 px |
| Aprovado | `#3DDC7F` | Tela do pagamento aprovado |
| Recusado | `#DC2F22` | Tela do pagamento recusado |

A fonte é Host Grotesk, variável, servida pela própria loja. Preços e tabelas usam algarismos de largura fixa.

## Movimento

- Na home, os produtos saem das peças, giram ao redor da frase e caem conforme a rolagem.
- A rolagem desacelera por cerca de um segundo depois da roda do mouse (Lenis). No toque vale a do aparelho.
- Títulos e cartões surgem subindo, em 1,2 s, uma vez só.
- No pagamento, um selo muda de forma: gira enquanto o banco responde, vira um certo sobre a tela verde, um X sobre a vermelha ou um relógio sobre a amarela.
- No painel só as barras crescem ao carregar. Atualizações trocam o valor sem animar.

Com `prefers-reduced-motion`, a rolagem volta a ser a do navegador e as telas aparecem prontas.

## Técnica

- Access token só em memória. Carrinho em `localStorage`, sem dado pessoal.
- O painel, o pagamento e as páginas de compra são pacotes separados do que abre a home.
- Carregando usa blocos na forma do conteúdo. Vazio diz o próximo passo. Erro diz o que houve, oferece tentar de novo e mostra o código de correlação.
- Com a busca fora do ar, a loja avisa e mostra o catálogo.
- O contador da reserva é anunciado a leitores de tela em marcos. Cada tela passa pelo axe em dois tamanhos.
