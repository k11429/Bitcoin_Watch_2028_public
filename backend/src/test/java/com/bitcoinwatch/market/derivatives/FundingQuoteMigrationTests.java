package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class FundingQuoteMigrationTests {
    @Test void versionThirteenPreservesVersionTwelveDataWithoutInferringPastExecutions() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:quote-migration-" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V12__create_funding_quote_history.sql")).execute(ds);
        var jdbc = new JdbcTemplate(ds);
        jdbc.update("UPDATE funding_quote_collection SET attempted_at=TIMESTAMP WITH TIME ZONE '2026-09-09 00:00:00+00',status='SOURCE_ERROR' WHERE provider='BYBIT'");
        jdbc.update("INSERT INTO funding_quote VALUES ('BYBIT',TIMESTAMP WITH TIME ZONE '2026-09-09 00:00:00+00',TIMESTAMP WITH TIME ZONE '2026-09-09 00:00:01+00','fixture','0.0001',TIMESTAMP WITH TIME ZONE '2026-09-09 08:00:00+00',480)");
        var before = jdbc.queryForList("SELECT * FROM funding_quote");
        var states = jdbc.queryForList("SELECT * FROM funding_quote_collection ORDER BY provider");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V13__create_funding_quote_run.sql")).execute(ds);
        assertThat(jdbc.queryForList("SELECT * FROM funding_quote")).isEqualTo(before);
        assertThat(jdbc.queryForList("SELECT * FROM funding_quote_collection ORDER BY provider")).isEqualTo(states);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM funding_quote_run", Integer.class)).isZero();
    }
}
