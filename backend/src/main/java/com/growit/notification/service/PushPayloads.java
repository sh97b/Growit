package com.growit.notification.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;

/**
 * 서버가 보내는 모든 푸시의 문구. 제목은 앱 이름이고 안내 문장은 본문에 둔다.
 * 해요체로 쓰고 재촉·연속 일수 표현은 쓰지 않는다.
 */
public final class PushPayloads {

	public record Payload(String title, String body) {

		/** 서비스 워커가 읽는 JSON({"title":…,"body":…}). */
		public String json() {
			try {
				return MAPPER.writeValueAsString(Map.of("title", title, "body", body));
			} catch (JsonProcessingException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** 제목은 앱 이름으로 통일한다(iOS의 "from" 줄은 기기가 붙이는 것이라 코드로 지울 수 없다). */
	private static final String APP_TITLE = "Growit";

	public static final Payload TEST = new Payload(APP_TITLE, "이 기기로 알림이 오고 있어요.");
	public static final Payload DAILY_REMINDER = new Payload(APP_TITLE, "오늘 한 일을 한 줄로 가볍게 남겨 봐요.");
	public static final Payload COACH_ARRIVAL = new Payload(APP_TITLE, "기록을 바탕으로 정리한 회고가 도착했어요.");

	private PushPayloads() {
	}
}
