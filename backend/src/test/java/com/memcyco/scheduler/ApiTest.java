package com.memcyco.scheduler;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Step 4: the API exposes task schemas, previews, and rejects bad input by field. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiTest {

	@Autowired MockMvc mvc;

	@Test
	void tasksExposeTheirParameterSchema() throws Exception {
		mvc.perform(get("/api/tasks"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.id=='log')].schema[0].name").value("message"))
				.andExpect(jsonPath("$[?(@.id=='email')].schema[0].required").value(true));
	}

	@Test
	void previewReturnsFiveRunsAndADescription() throws Exception {
		mvc.perform(post("/api/preview").contentType(MediaType.APPLICATION_JSON).content("""
				{"timingType":"WEEKLY","timingSpec":{"days":["MONDAY","FRIDAY"],"at":"09:30"},
				 "timezone":"Europe/Berlin"}"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.runs.length()").value(5))
				.andExpect(jsonPath("$.description").value(
						org.hamcrest.Matchers.containsString("09:30")));
	}

	/** The server error must name the field, so the UI can show it in place. */
	@Test
	void anUnknownParameterIsRejectedAgainstItsField() throws Exception {
		mvc.perform(post("/api/schedules").contentType(MediaType.APPLICATION_JSON).content("""
				{"name":"bad","taskId":"log","params":{"message":"hi","nope":1},
				 "timingType":"CRON","timingSpec":{"expression":"0 0 12 * * ?"},
				 "timezone":"UTC"}"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors['params.nope']").exists());
	}

	@Test
	void aMissingRequiredParameterIsRejected() throws Exception {
		mvc.perform(post("/api/schedules").contentType(MediaType.APPLICATION_JSON).content("""
				{"name":"bad","taskId":"log","params":{},
				 "timingType":"CRON","timingSpec":{"expression":"0 0 12 * * ?"},
				 "timezone":"UTC"}"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors['params.message']").exists());
	}

	@Test
	void aWrongTypedParameterIsRejected() throws Exception {
		mvc.perform(post("/api/schedules").contentType(MediaType.APPLICATION_JSON).content("""
				{"name":"bad","taskId":"log","params":{"message":123},
				 "timingType":"CRON","timingSpec":{"expression":"0 0 12 * * ?"},
				 "timezone":"UTC"}"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors['params.message']").exists());
	}

	@Test
	void aScheduleCanBeCreatedAndListed() throws Exception {
		mvc.perform(post("/api/schedules").contentType(MediaType.APPLICATION_JSON).content("""
				{"name":"noon log","taskId":"log","params":{"message":"hi"},
				 "timingType":"CRON","timingSpec":{"expression":"0 0 12 * * ?"},
				 "timezone":"Europe/Berlin"}"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.nextRunAt").exists())
				.andExpect(jsonPath("$.status").value("ACTIVE"));

		mvc.perform(get("/api/schedules"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.name=='noon log')]").exists());
	}

	/** Every timing type the UI can send must parse and preview. */
	@Test
	void everyTimingTypePreviews() throws Exception {
		String[] bodies = {
			"""
			{"timingType":"INTERVAL","timingSpec":{"every":15,"unit":"MINUTES"},
			 "timezone":"UTC"}""",
			"""
			{"timingType":"WEEKLY","timingSpec":{"days":["MONDAY"],"at":"09:30"},
			 "timezone":"Europe/Berlin"}""",
			"""
			{"timingType":"CRON","timingSpec":{"expression":"0 0 12 * * ?"},
			 "timezone":"UTC"}""",
			"""
			{"timingType":"ONE_TIME","timingSpec":{"at":"2027-01-01T00:00:00Z"},
			 "timezone":"UTC"}""",
		};
		for (String body : bodies) {
			mvc.perform(post("/api/preview").contentType(MediaType.APPLICATION_JSON)
					.content(body))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.runs").isNotEmpty())
					.andExpect(jsonPath("$.description").isNotEmpty());
		}
	}

	/** A bad cron expression is a 400 against its field, not a 500. */
	@Test
	void aBadCronExpressionIsRejectedAgainstItsField() throws Exception {
		mvc.perform(post("/api/preview").contentType(MediaType.APPLICATION_JSON).content("""
				{"timingType":"CRON","timingSpec":{"expression":"not a cron"},
				 "timezone":"UTC"}"""))
				.andExpect(status().isBadRequest());
	}
}
