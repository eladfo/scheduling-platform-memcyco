package com.memcyco.scheduler.task;

import java.util.List;
import java.util.Map;
import org.springframework.boot.test.context.TestComponent;

/** Test-scope only: proves the retry limit is bounded. */
@TestComponent
public class AlwaysFailsTask implements Task {

	@Override public String id() { return "always-fails"; }

	@Override public String displayName() { return "Always fails"; }

	@Override public List<ParamSpec> schema() { return List.of(); }

	@Override
	public void run(Map<String, Object> params) {
		throw new IllegalStateException("deliberate failure");
	}
}
