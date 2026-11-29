package com.memcyco.scheduler.task;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * The only validator. Manual form input and model-proposed input both pass
 * through here, so there is no laxer path for AI output.
 */
@Component
public class ParamValidator {

	/** One message per offending field, keyed by field name for the UI. */
	public record Violation(String field, String message) {}

	public List<Violation> validate(Task task, Map<String, Object> params) {
		List<Violation> violations = new ArrayList<>();
		Set<String> declared = task.schema().stream()
				.map(Task.ParamSpec::name).collect(Collectors.toSet());

		for (String name : params.keySet()) {
			if (!declared.contains(name)) {
				violations.add(new Violation(name, "Unknown parameter '" + name + "'"));
			}
		}

		for (Task.ParamSpec spec : task.schema()) {
			Object value = params.get(spec.name());
			if (value == null) {
				if (spec.required()) {
					violations.add(new Violation(spec.name(), spec.name() + " is required"));
				}
				continue;
			}
			if (!matches(spec.type(), value)) {
				violations.add(new Violation(spec.name(),
						spec.name() + " must be " + spec.type().name().toLowerCase()));
			}
		}
		return violations;
	}

	private boolean matches(Task.ParamSpec.Type type, Object value) {
		return switch (type) {
			case STRING -> value instanceof String;
			case INTEGER -> value instanceof Integer || value instanceof Long;
			case BOOLEAN -> value instanceof Boolean;
		};
	}
}
