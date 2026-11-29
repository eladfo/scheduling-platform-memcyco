package com.memcyco.scheduler.api;

import com.memcyco.scheduler.nl.SchedulePlanner;
import com.memcyco.scheduler.task.ParamValidator;
import com.memcyco.scheduler.task.Task;
import com.memcyco.scheduler.task.TaskRegistry;
import com.memcyco.scheduler.timing.TimingSpec;
import com.memcyco.scheduler.timing.TimingSpecs;
import com.memcyco.scheduler.timing.TriggerFactory;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Proposes a schedule from plain language. Nothing is saved here: the response
 * is a proposal the user confirms by POSTing it to /api/schedules, which
 * validates it again.
 */
@RestController
@RequestMapping("/api/plan")
public class PlannerController {

	public record PlanRequest(String text) {}

	public record PlanResponse(String outcome, String message,
			Dtos.ScheduleRequest proposal, String restatement, List<java.time.Instant> runs,
			boolean modelConfigured) {}

	/** GET so the UI can tell the user before they type, not after. */
	@org.springframework.web.bind.annotation.GetMapping("/status")
	public java.util.Map<String, Object> status() {
		return java.util.Map.of("modelConfigured", modelConfigured,
				"message", modelConfigured
						? "Natural-language scheduling is using the configured model."
						: "Natural-language scheduling is disabled: no model key is "
								+ "configured. Set SCHEDULER_LLM_API_KEY to enable it. "
								+ "You can still create schedules with the form below.");
	}

	private final SchedulePlanner planner;
	private final TaskRegistry tasks;
	private final ParamValidator validator;
	private final TriggerFactory triggers;
	private final boolean modelConfigured;

	public PlannerController(SchedulePlanner planner, TaskRegistry tasks,
			ParamValidator validator, TriggerFactory triggers) {
		this.planner = planner;
		this.tasks = tasks;
		this.validator = validator;
		this.triggers = triggers;
		// The fake is only installed when no key is set, so its presence is the
		// signal that the feature is running without a model.
		this.modelConfigured =
				!(planner instanceof com.memcyco.scheduler.nl.FakeSchedulePlanner);
	}

	@PostMapping
	public ResponseEntity<PlanResponse> plan(@RequestBody PlanRequest request) {
		var proposal = planner.plan(request.text());

		return switch (proposal) {
			case SchedulePlanner.Proposal.Clarify c -> ResponseEntity.ok(
					new PlanResponse("clarify", c.question(), null, null, null, modelConfigured));

			case SchedulePlanner.Proposal.Refuse r -> ResponseEntity.ok(
					new PlanResponse("refuse", r.reason(), null, null, null, modelConfigured));

			case SchedulePlanner.Proposal.Proposed p -> {
				// The model's output is untrusted: same task lookup, same validator
				// and same timing parser as a hand-filled form.
				Task task = tasks.find(p.taskId()).orElse(null);
				if (task == null) {
					yield ResponseEntity.ok(new PlanResponse("refuse",
							"The model proposed an unknown task.", null, null, null, modelConfigured));
				}
				var violations = validator.validate(task,
						p.params() == null ? Map.of() : p.params());
				if (!violations.isEmpty()) {
					yield ResponseEntity.ok(new PlanResponse("refuse",
							"The model proposed invalid parameters.", null, null, null, modelConfigured));
				}
				try {
					ZoneId zone = ZoneId.of(p.timezone());
					TimingSpec spec = TimingSpecs.parse(p.timingType(), p.timingSpec());
					var runs = triggers.preview(spec, zone, 5);
					var dto = new Dtos.ScheduleRequest(p.name(), p.taskId(), p.params(),
							p.timingType(), p.timingSpec(), p.timezone(), false);
					yield ResponseEntity.ok(new PlanResponse("proposed", null, dto,
							p.restatement(), runs, modelConfigured));
				}
				catch (Exception e) {
					yield ResponseEntity.ok(new PlanResponse("refuse",
							"The model proposed a schedule this platform cannot express.",
							null, null, null, modelConfigured));
				}
			}
		};
	}
}
