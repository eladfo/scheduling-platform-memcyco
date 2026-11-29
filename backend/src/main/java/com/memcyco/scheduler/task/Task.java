package com.memcyco.scheduler.task;

import java.util.List;
import java.util.Map;

/**
 * A predefined, read-only unit of work. Adding one means adding a @Component
 * that implements this interface; nothing in scheduling, the API or the UI
 * changes.
 */
public interface Task {

	String id();

	String displayName();

	/** Typed parameter schema, exposed by the API and used to build the UI form. */
	List<ParamSpec> schema();

	void run(Map<String, Object> params);

	record ParamSpec(String name, Type type, boolean required, String description) {
		public enum Type { STRING, INTEGER, BOOLEAN }
	}
}
