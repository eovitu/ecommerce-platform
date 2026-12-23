# ADR 0006: cache-aside no catálogo com uma só recarga por item

Situação: aceito, 22/12/2026

## Decisão
Cada produto é um hash no Redis, e as primeiras páginas da lista ficam juntas em outro. O TTL é de 5 minutos, com variação de 10% para mais ou para menos. Da lista, só entra a primeira página, no limite padrão e com pelo menos um item.

Quem não acha o valor pega uma licença de recarga de 3 s, guardada no mesmo hash. Os outros pedidos esperam até 300 ms e depois leem do banco. Na mesma instância, pedidos iguais ao mesmo tempo viram uma carga só.

A invalidação vem por evento e apaga o hash, com o valor e a licença juntos. Sem a licença, uma leitura feita antes da mudança não consegue gravar depois dela. Por isso não há comparação de versão nem valor antigo servido por 30 s, como a proposta previa.

Sem posição salva, o consumidor de produto começa do fim do tópico. Ao receber partições, o serviço limpa o cache. Se uma invalidação não chega ao Redis, o cache inteiro é apagado quando ele volta.

Estoque e preço de checkout nunca saem do cache. O comando no Redis tem timeout de 200 ms e, depois de uma falha, ninguém o procura por 2 s. Sem ele, a leitura vai ao PostgreSQL com uma consulta por item em cada instância.

Um Redis só, com `volatile-lru` e AOF. Chaves de cache têm TTL e podem ser descartadas; as da fila não têm e permanecem.

## Consequências
Depois de uma edição, a vitrine pode mostrar o valor antigo até o evento chegar. O checkout detecta a diferença de preço.
