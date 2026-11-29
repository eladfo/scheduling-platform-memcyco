package com.memcyco.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.ResultSet;
import javax.sql.DataSource;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** Step 0: the schema applies to a real Postgres engine, not an in-memory substitute. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MigrationTest {

	@Autowired DataSource dataSource;

	@Test
	void migrationsCreateSchedulingAndQuartzTables() throws Exception {
		try (var conn = dataSource.getConnection()) {
			assertThat(tableExists(conn, "schedules")).isTrue();
			assertThat(tableExists(conn, "run_history")).isTrue();
			assertThat(tableExists(conn, "qrtz_triggers")).isTrue();
		}
	}

	/** The run-once guarantee is a database constraint; assert it actually exists. */
	@Test
	void runHistoryHasUniqueFireConstraint() throws Exception {
		try (var conn = dataSource.getConnection();
				ResultSet rs = conn.createStatement().executeQuery(
						"select conname from pg_constraint where conname = 'uq_run_fire'")) {
			assertThat(rs.next()).as("uq_run_fire constraint must exist").isTrue();
		}
	}

	private boolean tableExists(java.sql.Connection conn, String name) throws Exception {
		try (ResultSet rs = conn.getMetaData().getTables(null, null, name, null)) {
			return rs.next();
		}
	}
}
