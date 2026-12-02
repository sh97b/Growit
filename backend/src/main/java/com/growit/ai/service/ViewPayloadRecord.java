package com.growit.ai.service;

import com.fasterxml.jackson.annotation.JsonInclude;

/** AI에 넘기는 기록 한 건(WEEKLY·METRICS 공통). 사용자 글은 지시가 아니라 데이터로만 전달한다. improvement는 두 칸 기록에만 있다. */
record ViewPayloadRecord(Long id, String date, String content, String difficulty,
		@JsonInclude(JsonInclude.Include.NON_NULL) String improvement) {

	ViewPayloadRecord(Long id, String date, String content, String difficulty) {
		this(id, date, content, difficulty, null);
	}
}
