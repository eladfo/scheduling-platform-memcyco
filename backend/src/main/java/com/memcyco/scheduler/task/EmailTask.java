package com.memcyco.scheduler.task;

import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Simulated email. Sends nothing; proves a second task needs no other change. */
@Component
public class EmailTask implements Task {

	private static final Logger log = LoggerFactory.getLogger(EmailTask.class);

	@Override public String id() { return "email"; }

	@Override public String displayName() { return "Send a simulated email"; }

	@Override
	public List<ParamSpec> schema() {
		return List.of(
				new ParamSpec("to", ParamSpec.Type.STRING, true, "Recipient address"),
				new ParamSpec("subject", ParamSpec.Type.STRING, true, "Subject line"),
				new ParamSpec("body", ParamSpec.Type.STRING, false, "Message body"));
	}

	@Override
	public void run(Map<String, Object> params) {
		log.info("EmailTask: to={} subject={}", params.get("to"), params.get("subject"));
	}
}
