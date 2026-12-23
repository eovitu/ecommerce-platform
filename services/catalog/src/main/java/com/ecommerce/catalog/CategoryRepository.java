package com.ecommerce.catalog;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class CategoryRepository {

    private final JdbcClient jdbc;

    CategoryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Category> findAll() {
        return jdbc.sql("SELECT id, name FROM category ORDER BY lower(name), id").query(Category.class).list();
    }

    void insert(Category category) {
        jdbc.sql("INSERT INTO category (id, name) VALUES (:id, :name)")
                .param("id", category.id()).param("name", category.name()).update();
    }

    boolean rename(Category category) {
        return jdbc.sql("UPDATE category SET name = :name WHERE id = :id")
                .param("id", category.id()).param("name", category.name()).update() == 1;
    }

    boolean delete(UUID id) {
        return jdbc.sql("DELETE FROM category WHERE id = :id").param("id", id).update() == 1;
    }

    /**
     * O lock segura a categoria até o produto ser gravado: ela não pode ser apagada nem renomeada, e o
     * evento do produto nunca sai com um nome que já ficou para trás.
     */
    int lockExisting(Collection<UUID> ids) {
        return jdbc.sql("SELECT id FROM category WHERE id IN (:ids) ORDER BY id FOR SHARE")
                .param("ids", ids).query(UUID.class).list().size();
    }

    void lockOfProduct(UUID productId) {
        jdbc.sql("SELECT c.id FROM category c JOIN product_category pc ON pc.category_id = c.id "
                        + "WHERE pc.product_id = :id ORDER BY c.id FOR SHARE OF c")
                .param("id", productId).query(UUID.class).list();
    }
}
