package com.growit.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.growit.record.entity.ActivityRecord;
import com.growit.record.entity.Feeling;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class CacheKeysTest {

	private ActivityRecord record(String difficulty, String improvement, boolean split) {
		ActivityRecord record = new ActivityRecord(1L, 1L, LocalDate.of(2026, 10, 10), "연습", 10, difficulty, Feeling.NEUTRAL, false);
		record.setImprovement(improvement);
		record.setNotesSplit(split);
		return record;
	}

	@Test
	void recordStamp_changesWhenDifficultyImprovementOrSplitChanges() {
		String base = CacheKeys.recordStamp(record("막힘", "진전", true));

		assertThat(CacheKeys.recordStamp(record("다른 막힘", "진전", true))).isNotEqualTo(base);
		assertThat(CacheKeys.recordStamp(record("막힘", "다른 진전", true))).isNotEqualTo(base);
		assertThat(CacheKeys.recordStamp(record("막힘", "진전", false))).isNotEqualTo(base);
		assertThat(CacheKeys.recordStamp(record("막힘", "진전", true))).isEqualTo(base);
	}

	@Test
	void payloadRecords_serializeImprovementOnlyWhenPresent() throws Exception {
		com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();

		String withImprovement = mapper.writeValueAsString(new ComparePayloadRecord(1L, "2026-10-10", "연습", "막힘", "진전"));
		String legacy = mapper.writeValueAsString(new ComparePayloadRecord(1L, "2026-10-10", "연습", "예전 메모"));

		assertThat(withImprovement).contains("\"improvement\":\"진전\"").contains("\"difficulty\":\"막힘\"");
		assertThat(legacy).doesNotContain("improvement");
	}
}
