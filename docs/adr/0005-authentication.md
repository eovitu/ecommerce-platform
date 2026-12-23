# ADR 0005: access token de 5 minutos e refresh token rotativo

Situação: proposto, 22/12/2026

## Contexto
Hoje cada requisição consulta o usuário para conferir `session_version`. Isso revoga na hora, mas com serviços separados tornaria `identity` parada obrigatória de toda chamada.

## Decisão
Access token RS256 de 5 minutos, validado com JWKS em cache. Refresh token aleatório, salvo como hash, trocado a cada uso, em cookie `HttpOnly` e `SameSite=Strict`. Reuso revoga a família. O login não usa servidor OAuth completo: há um só cliente, e você pediu um serviço próprio.

## Consequências
Os serviços seguem funcionando com `identity` fora. Logout, troca de senha e perda de papel bloqueiam a renovação na hora, mas um token já emitido vale até 5 minutos. É mais fraco que o comportamento atual. Se isso não servir para o admin, dá para exigir consulta de revogação só em `/admin/**`.
