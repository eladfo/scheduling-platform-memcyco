package com.memcyco.scheduler.api;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns bad timing input into a field-keyed 400 rather than a 500. */
@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler({ IllegalArgumentException.class, java.time.DateTimeException.class })
	public ResponseEntity<Dtos.ErrorResponse> badInput(Exception e) {
		return ResponseEntity.badRequest().body(
				new Dtos.ErrorResponse(e.getMessage(), Map.of("timingSpec", e.getMessage())));
	}

	@ExceptionHandler(RuntimeException.class)
	public ResponseEntity<Dtos.ErrorResponse> cronOrTrigger(RuntimeException e) {
		String message = e.getMessage() == null ? "Invalid schedule" : e.getMessage();
		if (message.contains("CronExpression") || message.contains("cron")) {
			return ResponseEntity.badRequest().body(new Dtos.ErrorResponse(message,
					Map.of("timingSpec.expression", "Not a valid Quartz cron expression")));
		}
		throw e;
	}
}
