package com.memcyco.scheduler.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.memcyco.scheduler.run.RunRepository;
import com.memcyco.scheduler.schedule.Schedule;
import com.memcyco.scheduler.schedule.ScheduleRepository;
import com.memcyco.scheduler.schedule.ScheduleService;
import com.memcyco.scheduler.task.ParamValidator;
import com.memcyco.scheduler.task.Task;
import com.memcyco.scheduler.task.TaskRegistry;
import com.memcyco.scheduler.timing.TimingSpec;
import com.memcyco.scheduler.timing.TimingSpecs;
import com.memcyco.scheduler.timing.TriggerFactory;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ScheduleController {

	private final ScheduleService service;
	private final ScheduleRepository schedules;
	private final RunRepository runs;
	private final TaskRegistry tasks;
	private final ParamValidator validator;
	private final TriggerFactory triggers;
	private final ObjectMapper mapper;

	public ScheduleController(ScheduleService service, ScheduleRepository schedules,
			RunRepository runs, TaskRegistry tasks, ParamValidator validator,
			TriggerFactory triggers, ObjectMapper mapper) {
		this.service = service;
		this.schedules = schedules;
		this.runs = runs;
		this.tasks = tasks;
		this.validator = validator;
		this.triggers = triggers;
		this.mapper = mapper;
	}

	@GetMapping("/tasks")
	public List<Dtos.TaskView> tasks() {
		return tasks.all().stream()
				.map(t -> new Dtos.TaskView(t.id(), t.displayName(), t.schema().stream()
						.map(p -> new Dtos.ParamView(p.name(), p.type().name().toLowerCase(),
								p.required(), p.description()))
						.toList()))
				.toList();
	}

	@GetMapping("/schedules")
	public List<Dtos.ScheduleView> list() {
		return schedules.findAll().stream().map(this::view).toList();
	}

	@GetMapping("/schedules/{id}/runs")
	public List<Dtos.RunView> runs(@PathVariable UUID id) {
		return runs.findByScheduleIdOrderByFireTimeDesc(id).stream()
				.map(Dtos.RunView::of).toList();
	}

	/** The 5-run preview, from the same trigger that will fire. */
	@PostMapping("/preview")
	public Dtos.PreviewResponse preview(@RequestBody Dtos.PreviewRequest request) {
		ZoneId zone = ZoneId.of(request.timezone());
		TimingSpec spec = TimingSpecs.parse(request.timingType(), request.timingSpec());
		return new Dtos.PreviewResponse(TimingSpecs.describe(spec, zone),
				triggers.preview(spec, zone, 5));
	}

	@PostMapping("/schedules")
	public ResponseEntity<?> create(@RequestBody Dtos.ScheduleRequest request) throws Exception {
		var error = validate(request);
		if (error != null) {
			return ResponseEntity.badRequest().body(error);
		}
		ZoneId zone = ZoneId.of(request.timezone());
		TimingSpec spec = TimingSpecs.parse(request.timingType(), request.timingSpec());
		var schedule = new Schedule(UUID.randomUUID(), request.name(), request.taskId(),
				mapper.writeValueAsString(request.params()), request.timingType(),
				mapper.writeValueAsString(request.timingSpec()), zone);
		schedule.setRecoverOnCrash(Boolean.TRUE.equals(request.recoverOnCrash()));
		return ResponseEntity.ok(view(service.create(schedule, spec)));
	}

	@PutMapping("/schedules/{id}")
	public ResponseEntity<?> update(@PathVariable UUID id,
			@RequestBody Dtos.ScheduleRequest request) throws Exception {
		var error = validate(request);
		if (error != null) {
			return ResponseEntity.badRequest().body(error);
		}
		var existing = schedules.findById(id).orElse(null);
		if (existing == null) {
			return ResponseEntity.notFound().build();
		}
		ZoneId zone = ZoneId.of(request.timezone());
		TimingSpec spec = TimingSpecs.parse(request.timingType(), request.timingSpec());
		var updated = new Schedule(id, request.name(), request.taskId(),
				mapper.writeValueAsString(request.params()), request.timingType(),
				mapper.writeValueAsString(request.timingSpec()), zone);
		updated.setRecoverOnCrash(Boolean.TRUE.equals(request.recoverOnCrash()));
		return ResponseEntity.ok(view(service.update(updated, spec)));
	}

	@PostMapping("/schedules/{id}/pause")
	public void pause(@PathVariable UUID id) throws Exception { service.pause(id); }

	@PostMapping("/schedules/{id}/resume")
	public void resume(@PathVariable UUID id) throws Exception { service.resume(id); }

	@DeleteMapping("/schedules/{id}")
	public void delete(@PathVariable UUID id) throws Exception { service.delete(id); }

	/** Rejects unknown tasks, unknown parameters and wrong types, by field. */
	private Dtos.ErrorResponse validate(Dtos.ScheduleRequest request) {
		Task task = tasks.find(request.taskId()).orElse(null);
		if (task == null) {
			return new Dtos.ErrorResponse("Unknown task",
					Map.of("taskId", "No such task: " + request.taskId()));
		}
		var violations = validator.validate(task,
				request.params() == null ? Map.of() : request.params());
		if (violations.isEmpty()) {
			return null;
		}
		return new Dtos.ErrorResponse("Invalid parameters", violations.stream()
				.collect(Collectors.toMap(v -> "params." + v.field(),
						ParamValidator.Violation::message, (a, b) -> a)));
	}

	private Dtos.ScheduleView view(Schedule s) {
		String description;
		try {
			var spec = TimingSpecs.parse(s.getTimingType(),
					mapper.readValue(s.getTimingSpec(), Map.class));
			description = TimingSpecs.describe(spec, s.getZone());
		}
		catch (Exception e) {
			description = s.getTimingType();
		}
		String lastRun = runs.findByScheduleIdOrderByFireTimeDesc(s.getId()).stream()
				.findFirst().map(r -> r.getStatus().name()).orElse(null);
		return Dtos.ScheduleView.of(s, description, lastRun);
	}
}
