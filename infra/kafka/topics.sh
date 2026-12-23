#!/bin/bash
# O broker não cria tópico sozinho. O Connect cria os de heartbeat, e criaria também um com nome errado no outbox;
# quem pega esse erro é o teste de contrato de cada evento.
set -euo pipefail

create() {
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --create --if-not-exists \
    --topic "$1" --partitions 3 --replication-factor 1 --config retention.ms="$2" --config segment.ms=$DAY >/dev/null
}

# Estes eventos levam o estado inteiro do produto. Guardar sempre o último permite refazer a cópia a qualquer momento.
compact() {
  /opt/kafka/bin/kafka-configs.sh --bootstrap-server kafka:9092 --alter --entity-type topics \
    --entity-name "$1" --add-config cleanup.policy=compact,segment.ms=$DAY >/dev/null
}

DAY=86400000
WEEK=604800000
MONTH=2592000000

join() { for job in $(jobs -p); do wait "$job"; done; }

# Poucos por vez: cada comando é uma JVM, e todas juntas passam da memória do contêiner.
create catalog.product.v1 $WEEK &
create order.order.v1 $WEEK &
create order.stock.v1 $WEEK &
join
create catalog.product.v1.order.dlt $MONTH &
create order.stock.v1.catalog.dlt $MONTH &
create catalog.product.v1.search.dlt $MONTH &
join
create order.stock.v1.search.dlt $MONTH &
create order.order.v1.search.dlt $MONTH &
join
compact catalog.product.v1 &
compact order.stock.v1 &
join
echo 'Tópicos prontos.'
