package com.growit.ai.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import com.growit.record.entity.ActivityRecord;
import java.util.HexFormat;
import java.util.Objects;

/** COMPARE·COACH의 재사용 열쇠(cache_key)를 만드는 공통 규칙. 입력이 하나라도 바뀌면 열쇠가 달라진다. */
final class CacheKeys {

	private CacheKeys() {
	}

	/** 기록 한 건의 열쇠 조각: id·수정 시각에 막힌 점·나아진 점·두 칸 여부를 더해, 메모만 바뀌어도 열쇠가 달라지게 한다. */
	static String recordStamp(ActivityRecord record) {
		return record.getId() + ":" + record.getUpdatedAt() + ":"
				+ Objects.hash(record.getDifficulty(), record.getImprovement(), record.isNotesSplit());
	}

	static String sha256(String input) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256을 쓸 수 없음", e);
		}
	}
}
