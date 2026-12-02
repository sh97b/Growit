package com.growit.notification.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;

/**
 * 서버가 보내는 모든 푸시의 문구. iOS는 PWA 알림에 앱 이름("from Growit")을 알아서 붙이므로 제목에는 앱 이름을 넣지 않는다.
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

	public static final Payload TEST = new Payload("알림이 잘 와요", "이 기기로 알림이 오고 있어요.");
	public static final Payload DAILY_REMINDER = new Payload("오늘 한 줄만 남겨도 충분해요", "오늘 한 일을 한 줄로 가볍게 남겨 봐요.");
	public static final Payload COACH_ARRIVAL = new Payload("새 회고가 도착했어요", "기록을 바탕으로 정리한 회고를 열어 봐요.");

	private PushPayloads() {
	}
}
