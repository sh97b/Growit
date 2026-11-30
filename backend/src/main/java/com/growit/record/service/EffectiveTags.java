package com.growit.record.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.growit.record.entity.ActivityRecord;
import com.growit.record.entity.AiStatus;
import java.util.ArrayList;
import java.util.List;

/**
 * 기록의 유효 태그: 사용자가 편집한 태그(user_tags)가 있으면 그것, 없으면 DONE 분석의 AI 태그.
 * 집계·비교·목록이 같은 규칙을 쓰도록 한 곳에 둔다.
 */
public final class EffectiveTags {

	public static final String SOURCE_USER = "USER";
	public static final String SOURCE_AI = "AI";

	private EffectiveTags() {
	}

	public static List<String> of(ActivityRecord record, ObjectMapper objectMapper) {
		if (record.getUserTags() != null) {
			return read(record.getUserTags(), objectMapper);
		}
		if (record.getAiStatus() != AiStatus.DONE) {
			return List.of();
		}
		return readAnalysisTags(record.getAiAnalysis(), objectMapper);
	}

	/** USER(직접 편집), AI(AI 태그), 태그가 없으면 null. */
	public static String sourceOf(ActivityRecord record, ObjectMapper objectMapper) {
		if (record.getUserTags() != null) {
			return SOURCE_USER;
		}
		return of(record, objectMapper).isEmpty() ? null : SOURCE_AI;
	}

	private static List<String> readAnalysisTags(String aiAnalysisJson, ObjectMapper objectMapper) {
		if (aiAnalysisJson == null) {
			return List.of();
		}
		try {
			return textsOf(objectMapper.readTree(aiAnalysisJson).path("tags"));
		} catch (Exception e) {
			return List.of();
		}
	}

	private static List<String> read(String json, ObjectMapper objectMapper) {
		try {
			return textsOf(objectMapper.readTree(json));
		} catch (Exception e) {
			return List.of();
		}
	}

	private static List<String> textsOf(JsonNode node) {
		if (node == null || !node.isArray()) {
			return List.of();
		}
		List<String> tags = new ArrayList<>();
		node.forEach(tagNode -> {
			if (tagNode.isTextual()) {
				tags.add(tagNode.asText());
			}
		});
		return tags;
	}
}
