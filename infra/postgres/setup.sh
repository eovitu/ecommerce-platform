#!/bin/sh
# Um banco e um usuário por serviço, mais o usuário do Debezium. Pode rodar quantas vezes for preciso.
set -eu

role() {
  # Pelo ambiente, para a senha não aparecer na lista de processos.
  ROLE_PASSWORD="$2" psql -v ON_ERROR_STOP=1 -q -v name="$1" <<'SQL'
\getenv password ROLE_PASSWORD
SELECT format('CREATE ROLE %I', :'name') WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'name') \gexec
ALTER ROLE :"name" LOGIN PASSWORD :'password';
SQL
}

database() {
  role "$1" "$2"
  psql -v ON_ERROR_STOP=1 -q -v name="$1" <<'SQL'
SELECT format('CREATE DATABASE %I OWNER %I', :'name', :'name')
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = :'name') \gexec
REVOKE ALL ON DATABASE :"name" FROM PUBLIC;
ALTER ROLE :"name" CONNECTION LIMIT 30;
SQL
}

role debezium "$DEBEZIUM_DB_PASSWORD"
psql -v ON_ERROR_STOP=1 -q -c 'ALTER ROLE debezium REPLICATION'

database identity "$IDENTITY_DB_PASSWORD"
database catalog "$CATALOG_DB_PASSWORD"
database orders "$ORDERS_DB_PASSWORD"
database search "$SEARCH_DB_PASSWORD"

psql -v ON_ERROR_STOP=1 -q -c 'REVOKE ALL ON DATABASE postgres, template1 FROM PUBLIC'

# A migration de cada serviço dá SELECT só na tabela de outbox, mas REPLICATION permite ler todas as mudanças
# destes dois bancos pelo WAL. A senha do Debezium vale como leitura completa deles.
psql -v ON_ERROR_STOP=1 -q -c 'GRANT CONNECT ON DATABASE catalog, orders TO debezium'
echo 'Bancos e usuários prontos.'
