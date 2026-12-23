#!/bin/bash
# Cria a role e o usuário do serviço search, preso aos índices products*. Pode rodar quantas vezes for preciso.
set -euo pipefail

json() {
  local value=${1//\\/\\\\}
  printf '%s' "${value//\"/\\\"}"
}

# Senha e corpo chegam ao curl por descritor, nunca pela linha de comando.
put() {
  curl -sS --fail-with-body -o /dev/null -X PUT -H 'Content-Type: application/json' \
    -K <(printf 'user = "elastic:%s"\n' "$(json "$ELASTIC_PASSWORD")") \
    --data-binary @- "http://elasticsearch:9200/_security/$1"
}

# monitor é o que libera o _cluster/health da checagem de saúde do serviço.
put role/search <<'JSON'
{"cluster":["monitor"],"indices":[{"names":["products*"],"privileges":["manage","read","write"]}]}
JSON

printf '{"password":"%s","roles":["search"]}' "$(json "$SEARCH_ELASTIC_PASSWORD")" | put user/search
echo 'Usuário do Elasticsearch pronto.'
