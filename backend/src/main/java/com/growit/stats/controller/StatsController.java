package com.growit.stats.controller;

import com.growit.auth.security.CurrentUserProvider;
import com.growit.common.exception.ErrorResponse;
import com.growit.stats.dto.ActivityMapEntry;
import com.growit.stats.dto.GrowthResponse;
import com.growit.stats.dto.GrowthTrendResponse;
import com.growit.stats.service.GrowthTrendService;
import com.growit.stats.dto.StatsSummaryResponse;
import com.growit.stats.dto.WeekDetailResponse;
import com.growit.stats.dto.WeekSummaryResponse;
import com.growit.stats.service.StatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "통계", description = "활동 요약과 활동 지도 집계")
@RestController
@RequestMapping("/api/stats")
public class StatsController {

	private final StatsService statsService;
	private final GrowthTrendService growthTrendService;
	private final CurrentUserProvider currentUserProvider;

	public StatsController(StatsService statsService, GrowthTrendService growthTrendService,
			CurrentUserProvider currentUserProvider) {
		this.statsService = statsService;
		this.growthTrendService = growthTrendService;
		this.currentUserProvider = currentUserProvider;
	}

	@Operation(summary = "활동 요약 (기록한 날 수, 누적 시간, 분야 수, 마지막 기록, 쉰 일수, 오늘 기록 여부)")
	@GetMapping("/summary")
	public StatsSummaryResponse summary() {
		return statsService.summary(currentUserProvider.getCurrentUserId());
	}

	/** from이 to보다 늦거나 범위가 400일을 넘으면 VALIDATION_ERROR(400), hobbyId가 내 분야가 아니면 NOT_FOUND(404). */
	@Operation(summary = "활동 지도 (날짜·분야별 기록 집계, 기록 있는 날만)")
	@ApiResponse(responseCode = "400", description = "날짜 범위 오류",
			content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
	@ApiResponse(responseCode = "404", description = "내 활동 분야가 아님",
			content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
	@GetMapping("/activity-map")
	public List<ActivityMapEntry> activityMap(
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Long hobbyId) {
		return statsService.activityMap(currentUserProvider.getCurrentUserId(), from, to, hobbyId);
	}

	/** from이 to보다 늦거나 범위가 400일을 넘으면 VALIDATION_ERROR(400), hobbyId가 내 분야가 아니면 NOT_FOUND(404). */
	@Operation(summary = "주별 집계 (월요일 시작, 기록 없는 주도 0으로 채워 반환)")
	@ApiResponse(responseCode = "400", description = "날짜 범위 오류",
			content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
	@ApiResponse(responseCode = "404", description = "내 활동 분야가 아님",
			content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
	@GetMapping("/weeks")
	public List<WeekSummaryResponse> weeks(
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Long hobbyId) {
		return statsService.weeks(currentUserProvider.getCurrentUserId(), from, to, hobbyId);
	}

	/** from 없으면 to(기본 오늘)의 400일 전부터. 범위가 400일을 넘으면 400, hobbyId가 내 분야가 아니면 404. */
	@Operation(summary = "성장 화면 집계 (요약·주별·분야별·요일·감정·주제·의미 있는 날, AI 호출 없음)")
	@ApiResponse(responseCode = "400", description = "날짜 범위 오류",
			content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
	@ApiResponse(responseCode = "404", description = "내 활동 분야가 아님",
			content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
	@GetMapping("/growth")
	public GrowthResponse growth(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Long hobbyId) {
		return statsService.growth(currentUserProvider.getCurrentUserId(), from, to, hobbyId);
	}

	/** weeks가 4~26 밖이면 400, hobbyId가 내 분야가 아니면 404. */
	@Operation(summary = "성장 흐름 (주별 추이·마커·최근 4주 대 이전 4주 신호, AI 호출 없음)")
	@ApiResponse(responseCode = "400", description = "weeks 범위 오류",
			content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
	@ApiResponse(responseCode = "404", description = "내 활동 분야가 아님",
			content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
	@GetMapping("/growth/trend")
	public GrowthTrendResponse growthTrend(@RequestParam(required = false) Long hobbyId,
			@RequestParam(required = false) Integer weeks) {
		return growthTrendService.trend(currentUserProvider.getCurrentUserId(), hobbyId, weeks);
	}

	/** weekStart가 월요일이 아니면 VALIDATION_ERROR(400), hobbyId가 내 분야가 아니면 NOT_FOUND(404). */
	@Operation(summary = "주 상세 (요일별 기록, 이전·다음 주 이동)")
	@ApiResponse(responseCode = "400", description = "weekStart가 월요일이 아님",
			content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
	@ApiResponse(responseCode = "404", description = "내 활동 분야가 아님",
			content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
	@GetMapping("/weeks/{weekStart}")
	public WeekDetailResponse weekDetail(
			@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
			@RequestParam(required = false) Long hobbyId) {
		return statsService.weekDetail(currentUserProvider.getCurrentUserId(), weekStart, hobbyId);
	}
}
