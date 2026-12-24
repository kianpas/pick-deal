package com.pickdeal.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = "pickdeal.collector.scheduling.enabled=false")
@ActiveProfiles("compose")
class ComposeMigrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        // PostgreSQL 검증 시에는 반드시 새로 만든 일회용 테스트 DB만 지정한다.
        String url = System.getenv("MIGRATION_TEST_DB_URL");
        boolean postgres = url != null;
        registry.add("spring.datasource.url", () -> postgres ? url
                : "jdbc:h2:mem:migration;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        registry.add("spring.datasource.driver-class-name", () -> postgres ? "org.postgresql.Driver" : "org.h2.Driver");
        registry.add("spring.datasource.username", () -> postgres ? "migration_test" : "sa");
        registry.add("spring.datasource.password", () -> "");
    }

    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationContext context;
    @Autowired javax.sql.DataSource dataSource;

    @Test
    void upgradesV1WithoutChangingKrwAndPersistsUsdCents() {
        String schema = "decimal_upgrade";
        Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration").target("1").load().migrate();
        jdbc.update("insert into " + schema + ".source (name, base_url, code) values ('test', 'https://example.com', 'test')");
        Long sourceId = jdbc.queryForObject("select id from " + schema + ".source", Long.class);
        jdbc.update("insert into " + schema + ".deal (source_id, external_id, title, original_url, posted_at, price)"
                + " values (?, 'legacy', 'test', 'https://example.com', current_timestamp, 89000)", sourceId);
        jdbc.update("insert into " + schema + ".deal (source_id, external_id, title, original_url, posted_at, product_url)"
                + " values (?, 'with-url', 'test', 'https://example.com', current_timestamp, 'https://shop.example')", sourceId);
        var upgrade = Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration").load();
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from " + schema + ".deal where last_seen_at = updated_at and detail_attempts = 0", Long.class))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("select external_id from " + schema + ".deal where detail_checked_at is null", String.class))
                .isEqualTo("legacy");
        jdbc.update("delete from " + schema + ".deal where external_id='with-url'");
        assertThat(jdbc.queryForObject("select price from " + schema + ".deal", java.math.BigDecimal.class))
                .isEqualByComparingTo("89000");
        jdbc.update("update " + schema + ".deal set price=?, currency='USD'", new java.math.BigDecimal("382.76"));
        assertThat(jdbc.queryForObject("select price from " + schema + ".deal", java.math.BigDecimal.class))
                .isEqualByComparingTo("382.76");
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
    }

    @Test
    void migratesEmptyDatabaseValidatesEntitiesAndPreservesDataOnNextMigration() throws Exception {
        // 컨텍스트 기동 자체가 compose 프로필의 Hibernate validate 통과를 검증한다.
        assertThat(context.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(context.getBeansOfType(SeedDataInitializer.class)).isEmpty();
        assertThat(flyway.info().current().getVersion().toString()).isEqualTo("4");
        assertThat(dealIndexNames()).contains("idx_deal_product_url", "idx_deal_price");
        for (String table : new String[]{"source", "deal", "deal_group", "keyword", "source_visibility"}) {
            assertThat(jdbc.queryForObject("select count(*) from " + table, Long.class)).isZero();
        }
        jdbc.update("insert into source (name, base_url, code) values ('test', 'https://example.com', 'test')");
        Long sourceId = jdbc.queryForObject("select id from source where code='test'", Long.class);
        String insertDeal = "insert into deal (source_id, external_id, title, original_url, posted_at) values (?, ?, 'test', 'https://example.com/1', current_timestamp)";
        jdbc.update(insertDeal, sourceId, "one");
        jdbc.update(insertDeal, sourceId, "two"); // null group_id는 여러 행 허용
        assertThatThrownBy(() -> jdbc.update(insertDeal, sourceId, "one"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insertDeal, -1L, "missing-source"))
                .isInstanceOf(DataIntegrityViolationException.class);
        Long dealId = jdbc.queryForObject("select id from deal where external_id='one'", Long.class);
        jdbc.update("insert into deal_group (representative_deal_id, canonical_title) values (?, 'test')", dealId);
        Long groupId = jdbc.queryForObject("select id from deal_group", Long.class);
        jdbc.update("update deal set group_id=? where id=?", groupId, dealId);
        assertThatThrownBy(() -> jdbc.update("update deal set group_id=? where external_id='two'", groupId))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(jdbc.queryForObject("select count(*) from deal", Long.class)).isEqualTo(2L);
        assertThat(flyway.info().applied()).hasSize(4);
    }

    private java.util.Set<String> dealIndexNames() throws java.sql.SQLException {
        java.util.Set<String> names = new java.util.HashSet<>();
        try (var connection = dataSource.getConnection();
             var indexes = connection.getMetaData().getIndexInfo(null, null, "deal", false, false)) {
            while (indexes.next()) {
                String name = indexes.getString("INDEX_NAME");
                if (name != null) names.add(name.toLowerCase(java.util.Locale.ROOT));
            }
        }
        return names;
    }
}
