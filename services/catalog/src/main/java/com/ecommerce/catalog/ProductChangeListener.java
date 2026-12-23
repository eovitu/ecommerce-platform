package com.ecommerce.catalog;

import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.ConsumerSeekAware;
import org.springframework.stereotype.Component;

/** Cada instância escreve no banco, mas só o evento garante que o cache fique sabendo, mesmo depois de uma queda. */
@Component
class ProductChangeListener implements ConsumerSeekAware {

    private final CatalogCache cache;

    ProductChangeListener(CatalogCache cache) {
        this.cache = cache;
    }

    /** Sem posição salva, começa do fim: reler o histórico atrasaria as mudanças novas por minutos. */
    @KafkaListener(topics = "catalog.product.v1", properties = "auto.offset.reset=latest")
    void on(ConsumerRecord<String, String> record) {
        if (record.key() != null) {
            cache.invalidate(record.key());
        }
    }

    /** O que mudou antes de chegar aqui pode não ter sido lido por ninguém. */
    @Override
    public void onPartitionsAssigned(Map<TopicPartition, Long> partitions, ConsumerSeekCallback callback) {
        cache.invalidateAll();
    }
}
