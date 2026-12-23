package com.ecommerce.platform.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.support.SQLExceptionSubclassTranslator;
import org.springframework.jdbc.UncategorizedSQLException;

class EventErrorsTest {

    @ParameterizedTest
    @CsvSource({
            "25006, true", "55P03, true", "40001, true", "40P01, true", "57014, true", "57P01, true", "08006, true",
            "23505, false", "23514, false", "22P02, false", "42P01, false"})
    void separatesTheDatabaseBeingAwayFromBadData(String state, boolean dependency) {
        SQLException cause = new SQLException("falha", state);
        DataAccessException translated = new SQLExceptionSubclassTranslator().translate("evento", "sql", cause);
        if (translated == null) {
            translated = new UncategorizedSQLException("evento", "sql", cause);
        }

        assertThat(EventErrors.dependencyFailure(new RuntimeException(translated))).isEqualTo(dependency);
    }
}
