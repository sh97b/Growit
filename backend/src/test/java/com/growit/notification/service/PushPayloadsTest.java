package com.growit.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class PushPayloadsTest {

	private static final List<PushPayloads.Payload> ALL =
			List.of(PushPayloads.TEST, PushPayloads.DAILY_REMINDER, PushPayloads.COACH_ARRIVAL);

	@Test
	void everyPayload_hasTitleAndBodyWithoutAppNameOrFrom() throws Exception {
		for (PushPayloads.Payload payload : ALL) {
			JsonNode json = new ObjectMapper().readTree(payload.json());
			String title = json.path("title").asText();
			String body = json.path("body").asText();

			assertThat(title).isNotBlank();
			assertThat(body).isNotBlank();
			assertThat(title).doesNotContain("Growit");
			assertThat(title + body).doesNotContainIgnoringCase("from");
		}
	}

	@Test
	void everyPayload_avoidsHurryingWords() {
		for (PushPayloads.Payload payload : ALL) {
			assertThat(payload.title() + payload.body()).doesNotContain("반드시", "오늘 안에", "연속");
		}
	}
}
