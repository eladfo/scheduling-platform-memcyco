package com.memcyco.scheduler.task;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Discovers every Task on the classpath. Adding a task requires no edit here. */
@Component
public class TaskRegistry {

	private final Map<String, Task> byId;

	public TaskRegistry(List<Task> tasks) {
		this.byId = tasks.stream().collect(Collectors.toMap(Task::id, Function.identity()));
	}

	public Optional<Task> find(String id) { return Optional.ofNullable(byId.get(id)); }

	public List<Task> all() { return List.copyOf(byId.values()); }
}
