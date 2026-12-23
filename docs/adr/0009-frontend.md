# ADR 0009: um app React servido fora do gateway

Situação: aceito, 23/12/2026

## Decisão
Loja e admin no mesmo projeto, com o admin em pacote separado. Um nginx próprio serve os arquivos na porta 3000 e a API fica na 8080, com CORS restrito a essa origem. O cookie de refresh funciona porque portas diferentes de `localhost` contam como o mesmo site.

## Consequências
A tela abre mesmo com o gateway fora e consegue avisar. O código do admin pode ser baixado por qualquer pessoa; quem protege os dados é o backend. Num domínio real, loja e API devem ficar sob o mesmo domínio principal.
