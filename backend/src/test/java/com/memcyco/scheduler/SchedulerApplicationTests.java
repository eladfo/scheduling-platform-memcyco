package com.memcyco.scheduler;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Disabled("Needs Docker; see MigrationTest for the toolchain issue.")
class SchedulerApplicationTests {

	@Test
	void contextLoads() {
	}

}
