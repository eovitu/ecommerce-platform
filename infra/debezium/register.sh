#!/bin/bash
# Cria ou atualiza um conector por banco. PUT com a mesma configuração não muda nada.
set -euo pipefail

CONNECT=http://connect:8083/connectors

register() {
  local name=$1 database=$2
  curl -fsS -o /dev/null -X PUT -H 'Content-Type: application/json' "$CONNECT/$name/config" -d @- <<JSON
{
  "connector.class": "io.debezium.connector.postgresql.PostgresConnector",
  "tasks.max": "1",
  "database.hostname": "postgres",
  "database.port": "5432",
  "database.user": "debezium",
  "database.password": "\${env:DEBEZIUM_DB_PASSWORD}",
  "database.dbname": "$database",
  "topic.prefix": "$name",
  "plugin.name": "pgoutput",
  "slot.name": "${database}_outbox",
  "publication.name": "outbox",
  "publication.autocreate.mode": "disabled",
  "table.include.list": "public.outbox_event",
  "snapshot.mode": "when_needed",
  "poll.interval.ms": "100",
  "tombstones.on.delete": "false",
  "heartbeat.interval.ms": "10000",
  "heartbeat.action.query": "SELECT pg_logical_emit_message(false, 'heartbeat', now()::text)",
  "message.prefix.exclude.list": "heartbeat",
  "topic.creation.default.replication.factor": "1",
  "topic.creation.default.partitions": "1",
  "transforms": "outbox",
  "transforms.outbox.type": "io.debezium.transforms.outbox.EventRouter",
  "transforms.outbox.route.topic.replacement": "\${routedByValue}.v1",
  "transforms.outbox.table.fields.additional.placement": "type:header:eventType,traceparent:header:traceparent,correlation_id:header:correlationId",
  "key.converter": "org.apache.kafka.connect.storage.StringConverter",
  "value.converter": "org.apache.kafka.connect.storage.StringConverter"
}
JSON
}

if [ $# -eq 0 ]; then
  set -- catalog=catalog order=orders
fi
for pair in "$@"; do
  register "${pair%%=*}" "${pair##*=}"
done

for pair in "$@"; do
  name=${pair%%=*}
  for attempt in $(seq 1 60); do
    status=$(curl -fsS "$CONNECT/$name/status" 2>/dev/null || true)
    # Conector e tarefa precisam estar RUNNING.
    if [ "$(grep -o '"state":"RUNNING"' <<<"$status" | wc -l)" -ge 2 ]; then
      echo "Conector $name pronto."
      continue 2
    fi
    sleep 1
  done
  echo "O conector $name não ficou pronto: $status" >&2
  exit 1
done
