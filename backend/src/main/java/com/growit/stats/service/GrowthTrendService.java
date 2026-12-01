package com.growit.stats.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.growit.ai.entity.AiResult;
import com.growit.ai.repository.AiResultRepository;
import com.growit.common.exception.ApiException;
import com.growit.common.exception.ErrorCode;
import com.growit.hobby.repository.HobbyRepository;
import com.growit.record.entity.ActivityRecord;
import com.growit.record.repository.ActivityRecordRepository;
import com.growit.record.service.RecordTraits;
import com.growit.roadmap.entity.Roadmap;
import com.growit.roadmap.entity.RoadmapItem;
import com.growit.roadmap.entity.RoadmapState;
import com.growit.roadmap.entity.RoadmapStep;
import com.growit.roadmap.repository.RoadmapItemRepository;
import com.growit.roadmap.repository.RoadmapRepository;
import com.growit.roadmap.repository.RoadmapStepRepository;
import com.growit.stats.dto.GrowthTrendResponse;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 성장 흐름 탭의 주별 추이·마커·변화 신호. 기록·회고·로드맵을 각각 한 번씩만 읽어 메모리에서 묶는다(N+1 없음).
 * 주는 월요일 시작, 날짜는 Asia/Seoul 기준이고 현재 주를 마지막 주로 본다.
 */
@Service
@Transactional(readOnly = true)
public class GrowthTrendService {

	private static final ZoneId SERVER_ZONE = ZoneId.of("Asia/Seoul");
	public static final int MIN_WEEKS = 4;
	public static final int MAX_WEEKS = 26;
	public static final int DEFAULT_WEEKS = 12;
	private static final int SIGNAL_WEEKS = 4;
	private static final int MIN_RECORDS_FOR_SIGNALS = 8;
	private static final int LABEL_MAX = 30;
	private static final String COACH_TYPE = "COACH";

	private final ActivityRecordRepository activityRecordRepository;
	private final HobbyRepository hobbyRepository;
	private final AiResultRepository aiResultRepository;
	private final RoadmapRepository roadmapRepository;
	private final RoadmapStepRepository roadmapStepRepository;
	private final RoadmapItemRepository roadmapItemRepository;
	private final ObjectMapper objectMapper;

	public GrowthTrendService(ActivityRecordRepository activityRecordRepository, HobbyRepository hobbyRepository,
			AiResultRepository aiResultRepository, RoadmapRepository roadmapRepository,
			RoadmapStepRepository roadmapStepRepository, RoadmapItemRepository roadmapItemRepository,
			ObjectMapper objectMapper) {
		this.activityRecordRepository = activityRecordRepository;
		this.hobbyRepository = hobbyRepository;
		this.aiResultRepository = aiResultRepository;
		this.roadmapRepository = roadmapRepository;
		this.roadmapStepRepository = roadmapStepRepository;
		this.roadmapItemRepository = roadmapItemRepository;
		this.objectMapper = objectMapper;
	}

	public GrowthTrendResponse trend(Long userId, Long hobbyId, Integer weeksParam) {
		int weeks = weeksParam == null ? DEFAULT_WEEKS : weeksParam;
		if (weeks < MIN_WEEKS || weeks > MAX_WEEKS) {
			throw new ApiException(ErrorCode.VALIDATION_ERROR, "weeks는 4~26 사이여야 해요");
		}
		if (hobbyId != null) {
			hobbyRepository.findByIdAndUserId(hobbyId, userId)
					.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "활동 분야를 찾을 수 없어요"));
		}

		LocalDate currentWeek = weekStartOf(LocalDate.now(SERVER_ZONE));
		// 신호는 8주(최근 4주+이전 4주)를 비교하므로 화면 기간이 짧아도 최소 8주는 읽는다.
		int loadWeeks = Math.max(weeks, SIGNAL_WEEKS * 2);
		LocalDate loadStart = currentWeek.minusWeeks(loadWeeks - 1L);
		LocalDate end = currentWeek.plusDays(6);

		List<ActivityRecord> records = hobbyId == null
				? activityRecordRepository.findByUserIdAndRecordDateBetween(userId, loadStart, end)
				: activityRecordRepository.findByUserIdAndHobbyIdAndRecordDateBetween(userId, hobbyId, loadStart, end);
		long totalRecords = hobbyId == null ? activityRecordRepository.countByUserId(userId)
				: activityRecordRepository.countByUserIdAndHobbyId(userId, hobbyId);

		Map<LocalDate, List<ActivityRecord>> byWeek = records.stream()
				.collect(Collectors.groupingBy(r -> weekStartOf(r.getRecordDate())));
		List<GrowthTrendResponse.Week> weekList = new ArrayList<>();
		for (int i = loadWeeks - weeks; i < loadWeeks; i++) {
			LocalDate start = loadStart.plusWeeks(i);
			weekList.add(summarizeWeek(start, byWeek.getOrDefault(start, List.of())));
		}

		LocalDate displayStart = currentWeek.minusWeeks(weeks - 1L);
		List<RoadmapData> roadmapData = loadRoadmaps(userId, hobbyId);

		List<GrowthTrendResponse.Marker> markers = new ArrayList<>();
		for (ActivityRecord record : records) {
			if (!record.getRecordDate().isBefore(displayStart) && RecordTraits.isAchievement(record)) {
				markers.add(new GrowthTrendResponse.Marker(record.getRecordDate(), "ACHIEVEMENT",
						truncate(record.getContent()), record.getId()));
			}
		}
		for (AiResult result : coachResults(userId, hobbyId, displayStart.atStartOfDay())) {
			markers.add(new GrowthTrendResponse.Marker(result.getCreatedAt().toLocalDate(), "COACH", "회고 받음",
					result.getId()));
		}
		for (RoadmapData data : roadmapData) {
			Map<Long, List<RoadmapItem>> itemsByStep = data.items.stream()
					.collect(Collectors.groupingBy(RoadmapItem::getStepId));
			for (RoadmapStep step : data.steps) {
				LocalDate doneDate = stepDoneDate(itemsByStep.getOrDefault(step.getId(), List.of()));
				if (doneDate != null && !doneDate.isBefore(displayStart) && !doneDate.isAfter(end)) {
					markers.add(new GrowthTrendResponse.Marker(doneDate, "STEP_DONE", truncate(step.getTitle()),
							step.getId()));
				}
			}
		}
		markers.sort(Comparator.comparing(GrowthTrendResponse.Marker::date)
				.thenComparing(GrowthTrendResponse.Marker::type).thenComparing(GrowthTrendResponse.Marker::refId));

		LocalDate recentStart = currentWeek.minusWeeks(SIGNAL_WEEKS - 1L);
		LocalDate prevStart = recentStart.minusWeeks(SIGNAL_WEEKS);
		List<RoadmapItem> allItems = roadmapData.stream().flatMap(d -> d.items.stream()).toList();
		long roadmapTotal = roadmapData.stream().filter(d -> d.roadmap.getState() == RoadmapState.ACTIVE)
				.mapToLong(d -> d.items.size()).sum();
		GrowthTrendResponse.Period recent = period(records, allItems, recentStart, end, roadmapTotal);
		GrowthTrendResponse.Period prev = period(records, allItems, prevStart, recentStart.minusDays(1), roadmapTotal);
		boolean enough = totalRecords >= MIN_RECORDS_FOR_SIGNALS && hasRecords(records, recentStart, end)
				&& hasRecords(records, prevStart, recentStart.minusDays(1));

		return new GrowthTrendResponse(weekList, markers, new GrowthTrendResponse.Signals(recent, prev, enough));
	}

	private GrowthTrendResponse.Week summarizeWeek(LocalDate start, List<ActivityRecord> list) {
		long[] feeling = feelingCounts(list);
		return new GrowthTrendResponse.Week(start, distinctDays(list), minutesOf(list), list.size(), feeling[0],
				feeling[1], feeling[2], feeling[3], list.stream().filter(RecordTraits::isAchievement).count());
	}

	private GrowthTrendResponse.Period period(List<ActivityRecord> records, List<RoadmapItem> items, LocalDate from,
			LocalDate to, long roadmapTotal) {
		List<ActivityRecord> list = records.stream()
				.filter(r -> !r.getRecordDate().isBefore(from) && !r.getRecordDate().isAfter(to)).toList();
		long[] feeling = feelingCounts(list);
		long withFeeling = feeling[0] + feeling[1] + feeling[2];
		Double goodRatio = withFeeling == 0 ? null : (double) feeling[0] / withFeeling;
		LocalDateTime fromTime = from.atStartOfDay();
		LocalDateTime toTime = to.plusDays(1).atStartOfDay();
		long done = items.stream().filter(i -> i.isDone() && i.getDoneAt() != null
				&& !i.getDoneAt().isBefore(fromTime) && i.getDoneAt().isBefore(toTime)).count();
		return new GrowthTrendResponse.Period(distinctDays(list), minutesOf(list), goodRatio,
				list.stream().filter(RecordTraits::isAchievement).count(),
				list.stream().filter(r -> RecordTraits.isNextActionTried(r, objectMapper)).count(), done,
				roadmapTotal);
	}

	private static boolean hasRecords(List<ActivityRecord> records, LocalDate from, LocalDate to) {
		return records.stream().anyMatch(r -> !r.getRecordDate().isBefore(from) && !r.getRecordDate().isAfter(to));
	}

	/** [good, neutral, hard, none]. 방향은 기본 감정의 고정 매핑 또는 직접 추가한 감정에 복사된 값이다. */
	private static long[] feelingCounts(List<ActivityRecord> list) {
		long[] counts = new long[4];
		for (ActivityRecord record : list) {
			String direction = RecordTraits.feelingDirection(record);
			if (direction == null) {
				counts[3]++;
			} else {
				switch (direction) {
					case "GOOD" -> counts[0]++;
					case "NEUTRAL" -> counts[1]++;
					default -> counts[2]++;
				}
			}
		}
		return counts;
	}

	private List<AiResult> coachResults(Long userId, Long hobbyId, LocalDateTime from) {
		return hobbyId == null
				? aiResultRepository.findByUserIdAndResultTypeAndCreatedAtGreaterThanEqual(userId, COACH_TYPE, from)
				: aiResultRepository.findByUserIdAndResultTypeAndHobbyIdAndCreatedAtGreaterThanEqual(userId,
						COACH_TYPE, hobbyId, from);
	}

	private record RoadmapData(Roadmap roadmap, List<RoadmapStep> steps, List<RoadmapItem> items) {
	}

	private List<RoadmapData> loadRoadmaps(Long userId, Long hobbyId) {
		List<Roadmap> roadmaps = hobbyId == null ? roadmapRepository.findByUserId(userId)
				: roadmapRepository.findByUserIdAndHobbyId(userId, hobbyId);
		if (roadmaps.isEmpty()) {
			return List.of();
		}
		List<RoadmapStep> steps = roadmapStepRepository
				.findByRoadmapIdIn(roadmaps.stream().map(Roadmap::getId).toList());
		List<RoadmapItem> items = steps.isEmpty() ? List.of()
				: roadmapItemRepository
						.findByStepIdInOrderBySortOrderAscIdAsc(steps.stream().map(RoadmapStep::getId).toList());
		Map<Long, List<RoadmapStep>> stepsByRoadmap = steps.stream()
				.collect(Collectors.groupingBy(RoadmapStep::getRoadmapId));
		Map<Long, List<RoadmapItem>> itemsByStep = items.stream()
				.collect(Collectors.groupingBy(RoadmapItem::getStepId));
		List<RoadmapData> result = new ArrayList<>();
		for (Roadmap roadmap : roadmaps) {
			List<RoadmapStep> own = stepsByRoadmap.getOrDefault(roadmap.getId(), List.of());
			List<RoadmapItem> ownItems = own.stream()
					.flatMap(s -> itemsByStep.getOrDefault(s.getId(), List.of()).stream()).toList();
			result.add(new RoadmapData(roadmap, own, ownItems));
		}
		return result;
	}

	/** 단계의 항목이 하나 이상이고 전부 체크됐으면 마지막으로 체크한 날. 체크 시각이 없는 항목이 있으면 날짜를 알 수 없어 null. */
	private static LocalDate stepDoneDate(List<RoadmapItem> items) {
		if (items.isEmpty() || items.stream().anyMatch(i -> !i.isDone() || i.getDoneAt() == null)) {
			return null;
		}
		return items.stream().map(i -> i.getDoneAt().toLocalDate()).max(LocalDate::compareTo).orElse(null);
	}

	private static int distinctDays(List<ActivityRecord> list) {
		return (int) list.stream().map(ActivityRecord::getRecordDate).distinct().count();
	}

	private static long minutesOf(List<ActivityRecord> list) {
		return list.stream().mapToLong(r -> r.getMinutes() == null ? 0 : r.getMinutes()).sum();
	}

	private static String truncate(String text) {
		String flat = text == null ? "" : text.replaceAll("\\s+", " ").trim();
		return flat.length() > LABEL_MAX ? flat.substring(0, LABEL_MAX) : flat;
	}

	private static LocalDate weekStartOf(LocalDate date) {
		return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
	}
}
