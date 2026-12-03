package com.growit.record.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * roadmap은 분야에 진행 중인 로드맵이 있을 때만 값이 있고, 없으면 JSON에서 빠진다(기존 입력 그대로).
 * avoidPhrases는 이 사용자의 최근 AI 카드에 이미 나온 어구로, 같은 말을 반복하지 않게 모델에 보여 준다(없으면 빠진다).
 */
record AnalysisPayload(AnalysisHobbyInput hobby, AnalysisRecordInput record, List<AnalysisHistoryItem> history,
		AnalysisContext context, @JsonInclude(JsonInclude.Include.NON_NULL) AnalysisRoadmapInput roadmap,
		@JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> avoidPhrases) {

	/** 맥락·로드맵 없이 쓰는 호출(품질 평가 하네스)용. */
	AnalysisPayload(AnalysisHobbyInput hobby, AnalysisRecordInput record, List<AnalysisHistoryItem> history) {
		this(hobby, record, history, null, null, List.of());
	}

	AnalysisPayload(AnalysisHobbyInput hobby, AnalysisRecordInput record, List<AnalysisHistoryItem> history,
			AnalysisContext context) {
		this(hobby, record, history, context, null, List.of());
	}

	AnalysisPayload(AnalysisHobbyInput hobby, AnalysisRecordInput record, List<AnalysisHistoryItem> history,
			AnalysisContext context, AnalysisRoadmapInput roadmap) {
		this(hobby, record, history, context, roadmap, List.of());
	}
}
