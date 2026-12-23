#!/bin/sh
# Um usuário por serviço, cada um preso ao seu prefixo de chave. Sem senha só se responde PING.
set -eu
umask 077
cat > /tmp/users.acl <<ACL
user default on nopass resetkeys resetchannels -@all +ping
user gateway on >$GATEWAY_REDIS_PASSWORD ~rate:* resetchannels -@all +client|setinfo +client|setname +eval +evalsha +time +hget +hmget +hset +pexpire
user catalog on >$CATALOG_REDIS_PASSWORD ~catalog:* resetchannels -@all +client|setinfo +client|setname +eval +evalsha +hget +hset +hsetnx +hdel +hpexpire +pexpire +unlink +scan
user order on >$ORDER_REDIS_PASSWORD ~lock:* resetchannels -@all +client|setinfo +client|setname +eval +evalsha +set +get +del
ACL
unset GATEWAY_REDIS_PASSWORD CATALOG_REDIS_PASSWORD ORDER_REDIS_PASSWORD
# Só chaves com TTL são descartadas quando a memória acaba.
exec redis-server --aclfile /tmp/users.acl --dir /data --appendonly yes --appendfsync everysec --save '' \
  --maxmemory 64mb --maxmemory-policy volatile-lru
