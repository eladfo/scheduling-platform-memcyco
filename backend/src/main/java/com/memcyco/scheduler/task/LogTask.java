package com.memcyco.scheduler.task;

import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class LogTask implements Task {

	private static final Logger log = LoggerFactory.getLogger(LogTask.class);

	@Override public String id() { return "log"; }

	@Override public String displayName() { return "Write a log line"; }

	@Override
	public List<ParamSpec> schema() {
		return List.of(new ParamSpec("message", ParamSpec.Type.STRING, true,
				"The text to write to the application log"));
	}

	@Override
	public void run(Map<String, Object> params) {
		log.info("LogTask: {}", params.get("message"));
	}
}
