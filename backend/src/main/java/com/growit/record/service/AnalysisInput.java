package com.growit.record.service;

import java.util.List;
import java.util.Set;

/**
 * recordId·corpus는 nextAction 검증용(근거 id 허용 범위, 입력에 나온 낱말 모음)이다.
 * recentCardPhrases는 같은 사용자의 최근 AI 카드마다 뽑은 4어절 구절(같은 구절 반복 검사용)이다.
 */
record AnalysisInput(AnalysisPayload payload, Set<Long> allowedHistoryIds, Long recordId, String corpus,
		Set<Long> roadmapItemIds, List<Set<String>> recentCardPhrases) {

	AnalysisInput(AnalysisPayload payload, Set<Long> allowedHistoryIds, Long recordId, String corpus,
			Set<Long> roadmapItemIds) {
		this(payload, allowedHistoryIds, recordId, corpus, roadmapItemIds, List.of());
	}
}
