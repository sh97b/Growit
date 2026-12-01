package com.growit.stats.dto;

import java.time.LocalDate;
import java.util.List;

/** 성장 흐름 탭용 주별 추이·마커·최근 4주 대 이전 4주 신호. AI 호출 없이 기록에서만 계산한다. */
public record GrowthTrendResponse(List<Week> weeks, List<Marker> markers, Signals signals) {

	/** good·neutral·hard·none은 기록 수 기준 감정 방향별 개수, achievements는 성취형 기록 수다. */
	public record Week(LocalDate start, int days, long minutes, long records, long good, long neutral, long hard,
			long none, long achievements) {
	}

	/** type은 COACH(회고 생성일), ACHIEVEMENT(성취형 기록), STEP_DONE(단계의 모든 항목을 체크한 날). */
	public record Marker(LocalDate date, String type, String label, Long refId) {
	}

	/** enoughData가 false면 비교 값을 믿을 수 없으니 화면은 합계 안내만 보여 준다. */
	public record Signals(Period recent4, Period prev4, boolean enoughData) {
	}

	/** goodRatio는 감정을 남긴 기록이 없으면 null. roadmapDone은 그 기간에 체크한 항목 수, roadmapTotal은 진행 중 로드맵의 전체 항목 수다. */
	public record Period(int days, long minutes, Double goodRatio, long achievements, long triedCount,
			long roadmapDone, long roadmapTotal) {
	}
}
