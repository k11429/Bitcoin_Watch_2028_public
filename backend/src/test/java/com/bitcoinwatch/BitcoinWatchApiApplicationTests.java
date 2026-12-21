package com.bitcoinwatch;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = "app.market-data.enabled=false")
class BitcoinWatchApiApplicationTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void contextLoads() {
	}

	@Test
	void appliesTheFoundationMigration() {
		String schemaVersion = jdbcTemplate.queryForObject(
				"SELECT metadata_value FROM system_metadata WHERE metadata_key = 'schema_version'",
				String.class
		);

		assertThat(schemaVersion).isEqualTo("foundation-v1");
	}

}
