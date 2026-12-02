package com.growit.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.growit.ai.config.AiProperties;
import com.growit.ai.dto.AiCoachAutoResponse;
import com.growit.ai.dto.AiCoachListResponse;
import com.growit.ai.dto.AiCoachResponse;
import com.growit.ai.dto.CoachActionResponse;
import com.growit.ai.dto.CoachDirectionResponse;
import com.growit.ai.dto.CoachEvidence;
import com.growit.ai.dto.CoachFeelingCount;
import com.growit.ai.dto.CoachStatsResponse;
import com.growit.ai.dto.CoachRequest;
import com.growit.ai.dto.CoachTextItemResponse;
import com.growit.ai.entity.AiResult;
import com.growit.ai.entity.AiResultType;
import com.growit.ai.repository.AiResultRepository;
import com.growit.common.exception.ApiException;
import com.growit.common.exception.ErrorCode;
import com.growit.common.text.InputWords;
import com.growit.hobby.entity.Hobby;
import com.growit.hobby.repository.HobbyRepository;
import com.growit.notification.service.NotificationSchedulerService;
import com.growit.record.entity.ActivityRecord;
import com.growit.record.service.RecordTraits;
import com.growit.record.repository.ActivityRecordRepository;
import com.growit.user.repository.UserRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CoachService {

	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(CoachService.class);
	private static final ZoneId SERVER_ZONE = ZoneId.of("Asia/Seoul");
	private static final int REQUIRED_RECORD_COUNT = 5;
	private static final int MAX_INPUT_RECORDS = 30;
	private static final int CONTENT_MAX = 300;
	private static final int DIFFICULTY_MAX = 200;
	private static final int COMEBACK_THRESHOLD_DAYS = 7;
	private static final int PERIOD_SUMMARY_MAX = 200;
	private static final int TEXT_ITEM_MAX = 200;
	private static final int FLOW_MAX_COUNT = 5;
	private static final int FLOW_TEXT_MAX = 100;
	private static final int RESOLVED_MAX_COUNT = 2;
	private static final int QUESTION_MAX_COUNT = 2;
	private static final int QUESTION_TEXT_MAX = 100;
	private static final int DIRECTION_MAX_COUNT = 3;
	private static final int DIRECTION_TEXT_MAX = 80;
	private static final int DIRECTION_EVIDENCE_MAX = 2;
	private static final int STEP_MAX_COUNT = 3;
	private static final int STEP_TEXT_MAX = 40;
	/** 시작 제안에는 기한 표현을 쓰지 않는다("먼저 → 그다음" 순서만). */
	private static final List<String> DEADLINE_WORDS = List.of("이번 주", "이번주", "이번 달", "오늘", "내일", "주 안에",
			"일 안에", "까지");
	private static final int ACTION_TITLE_MAX = 40;
	private static final int ACTION_REASON_MAX = 200;
	private static final String PROMPT_RESOURCE_NAME = "ai-coach-system.txt";
	/** prompts/ai-coach-system.txt를 바꿀 때마다 올린다. */
	static final int PROMPT_VERSION = 5;
	private static final List<String> FORBIDDEN_WORDS =
			List.of("실력", "늘었", "향상", "잘했", "훌륭", "대단", "점수", "순위", "반드시", "오늘 안에");
	/** 질문·방향 후보에는 재촉하는 말도 막는다(다음 행동은 기록 직후의 "다음에 해 볼 일"이 맡는다). */
	private static final List<String> URGENCY_WORDS = List.of("꼭", "해야", "빨리");
	private static final String SIMPLIFY_PROMPT_RESOURCE_NAME = "ai-simplify-system.txt";
	/** prompts/ai-simplify-system.txt를 바꿀 때마다 올린다. */
	static final int SIMPLIFY_PROMPT_VERSION = 1;
	private static final int MAX_SIMPLIFY_EVIDENCE = 5;
	private static final int SIMPLIFY_MIN_MINUTES = 1;
	private static final int SIMPLIFY_MAX_MINUTES = 3;

	PromptResourceLoader simplifyPromptLoader = new PromptResourceLoader(SIMPLIFY_PROMPT_RESOURCE_NAME);

	/** O1(E): 새 기록들이 걸친 날짜 범위를 이 사이로 맞춘다. */
	private static final int AUTO_PERIOD_MIN_DAYS = 7;
	private static final int AUTO_PERIOD_MAX_DAYS = 30;

	private final ActivityRecordRepository activityRecordRepository;
	private final HobbyRepository hobbyRepository;
	private final AiResultRepository aiResultRepository;
	private final AiCallService aiCallService;
	private final AiResponseValidator aiResponseValidator;
	private final ObjectMapper objectMapper;
	private final UserRepository userRepository;
	private final NotificationSchedulerService notificationSchedulerService;
	private final AiProperties aiProperties;

	PromptResourceLoader promptLoader = new PromptResourceLoader(PROMPT_RESOURCE_NAME);

	public CoachService(ActivityRecordRepository activityRecordRepository, HobbyRepository hobbyRepository,
			AiResultRepository aiResultRepository, AiCallService aiCallService,
			AiResponseValidator aiResponseValidator, ObjectMapper objectMapper, UserRepository userRepository,
			NotificationSchedulerService notificationSchedulerService, AiProperties aiProperties) {
		this.activityRecordRepository = activityRecordRepository;
		this.hobbyRepository = hobbyRepository;
		this.aiResultRepository = aiResultRepository;
		this.aiCallService = aiCallService;
		this.aiResponseValidator = aiResponseValidator;
		this.objectMapper = objectMapper;
		this.userRepository = userRepository;
		this.notificationSchedulerService = notificationSchedulerService;
		this.aiProperties = aiProperties;
	}

	@Transactional
	public AiCoachResponse coach(Long userId, CoachRequest request) {
		Hobby hobby = null;
		if (request.hobbyId() != null) {
			hobby = hobbyRepository.findByIdAndUserId(request.hobbyId(), userId)
					.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "활동 분야를 찾을 수 없어요"));
		}

		LocalDate today = LocalDate.now(SERVER_ZONE);
		LocalDate start = periodStart(request.period(), today);

		List<ActivityRecord> periodRecords = hobby != null
				? activityRecordRepository.findByUserIdAndHobbyIdAndRecordDateBetween(userId, hobby.getId(), start, today)
				: activityRecordRepository.findByUserIdAndRecordDateBetween(userId, start, today);

		if (periodRecords.size() < REQUIRED_RECORD_COUNT) {
			return AiCoachResponse.locked(REQUIRED_RECORD_COUNT, periodRecords.size());
		}

		List<ActivityRecord> inputRecords = periodRecords.stream()
				.sorted(Comparator.comparing(ActivityRecord::getRecordDate).reversed()
						.thenComparing(Comparator.comparing(ActivityRecord::getId).reversed()))
				.limit(MAX_INPUT_RECORDS)
				.toList();

		LocalDate lastRecordDate = hobby != null
				? activityRecordRepository.findMaxRecordDateByUserIdAndHobbyId(userId, hobby.getId())
				: activityRecordRepository.findMaxRecordDateByUserId(userId);
		long daysSinceLastRecord = ChronoUnit.DAYS.between(lastRecordDate, today);
		String mode = daysSinceLastRecord >= COMEBACK_THRESHOLD_DAYS ? "COMEBACK" : "NORMAL";

		Map<Long, ActivityRecord> inputById = new LinkedHashMap<>();
		inputRecords.forEach(r -> inputById.put(r.getId(), r));

		String cacheKey = CacheKeys.sha256(PROMPT_VERSION + "|COACH|" + (hobby == null ? "ALL" : hobby.getId())
				+ "|" + start + "|" + today + "|"
				+ inputRecords.stream().sorted(Comparator.comparing(ActivityRecord::getId))
						.map(CacheKeys::recordStamp).reduce("", (a, b) -> a + "," + b));

		AiResult existing = aiResultRepository.findByUserIdAndCacheKey(userId, cacheKey).orElse(null);
		if (existing != null) {
			return toResponse(existing, true, userId);
		}

		String systemPrompt;
		try {
			systemPrompt = promptLoader.load();
		} catch (java.io.IOException e) {
			throw new ApiException(ErrorCode.AI_FAILED, "지금은 AI를 쓸 수 없어요. 기록은 안전하게 저장돼 있어요.");
		}

		List<ComparePayloadHobby> hobbies = hobby != null
				? List.of(new ComparePayloadHobby(hobby.getName(), hobby.getGoal()))
				: distinctHobbies(userId, inputRecords);

		List<ComparePayloadRecord> payloadRecords = inputRecords.stream()
				.map(r -> new ComparePayloadRecord(r.getId(), r.getRecordDate().toString(),
						truncate(r.getContent(), CONTENT_MAX), truncate(r.getDifficulty(), DIFFICULTY_MAX),
						RecordTraits.improvementOf(r) == null ? null : truncate(RecordTraits.improvementOf(r), DIFFICULTY_MAX)))
				.toList();

		CoachPayload payload = new CoachPayload(mode, hobbies, (int) daysSinceLastRecord, payloadRecords);

		AiCallResult result = aiCallService.call(userId, AiResultType.COACH, systemPrompt, payload);
		StoredCoachResult stored = validate(result.content(), mode, inputById.keySet(), inputRecords);

		AiResult saved = new AiResult(userId, hobby == null ? null : hobby.getId(), AiResultType.COACH.name(), start,
				today, toJson(stored), toJson(inputRecords.stream().map(ActivityRecord::getId).toList()), cacheKey,
				PROMPT_VERSION, result.model());
		aiResultRepository.save(saved);

		return toResponse(saved, false, userId, stored, inputById);
	}

	/**
	 * O1(E): "이번 주에 COACH가 없을 때" 규칙을 대체한다 — (1) COACH 결과가 하나도 없고 전체 기록이 5개
	 * 이상이거나 (2) 마지막 COACH(수동·자동 모두) 이후 저장된 새 기록이 5개 이상일 때만 생성한다. 기간은
	 * 그 기록들이 걸친 날짜 범위(처음이면 전체 기록 범위)를 7~30일로 맞춘다. AI 꺼짐·한도 소진·조건 미달은
	 * 모두 오류가 아니라 "지금은 만들 게 없다"는 뜻이라 status로만 구분해 조용히 돌려준다.
	 */
	@Transactional
	public AiCoachAutoResponse generateAuto(Long userId) {
		var user = userRepository.findById(userId).orElse(null);
		if (user == null || !user.isAiEnabled() || !aiProperties.isEnabled()) {
			return AiCoachAutoResponse.disabled(REQUIRED_RECORD_COUNT);
		}

		List<AiResult> lastCoachResults = aiResultRepository.findByUserIdAndResultTypeOrderByCreatedAtDesc(userId,
				AiResultType.COACH.name(), org.springframework.data.domain.PageRequest.of(0, 1));
		AiResult lastCoach = lastCoachResults.isEmpty() ? null : lastCoachResults.get(0);
		boolean hasAnyCoach = lastCoach != null;

		LocalDate start;
		LocalDate end;
		if (!hasAnyCoach) {
			long totalCount = activityRecordRepository.countByUserId(userId);
			if (totalCount < REQUIRED_RECORD_COUNT) {
				return AiCoachAutoResponse.notEligible((int) totalCount, REQUIRED_RECORD_COUNT, false);
			}
			LocalDate minDate = activityRecordRepository.findMinRecordDateByUserId(userId);
			LocalDate maxDate = activityRecordRepository.findMaxRecordDateByUserId(userId);
			LocalDate[] range = clampAutoPeriod(minDate, maxDate);
			start = range[0];
			end = range[1];
		} else {
			List<ActivityRecord> newRecords = activityRecordRepository
					.findByUserIdAndCreatedAtGreaterThan(userId, lastCoach.getCreatedAt());
			if (newRecords.size() < REQUIRED_RECORD_COUNT) {
				return AiCoachAutoResponse.notEligible(newRecords.size(), REQUIRED_RECORD_COUNT, true);
			}
			LocalDate minDate = newRecords.stream().map(ActivityRecord::getRecordDate)
					.min(Comparator.naturalOrder()).orElseThrow();
			LocalDate maxDate = newRecords.stream().map(ActivityRecord::getRecordDate)
					.max(Comparator.naturalOrder()).orElseThrow();
			LocalDate[] range = clampAutoPeriod(minDate, maxDate);
			start = range[0];
			end = range[1];
		}

		List<ActivityRecord> periodRecords = activityRecordRepository.findByUserIdAndRecordDateBetween(userId, start,
				end);
		int eligibleCount = periodRecords.size();

		List<ActivityRecord> inputRecords = periodRecords.stream()
				.sorted(Comparator.comparing(ActivityRecord::getRecordDate).reversed()
						.thenComparing(Comparator.comparing(ActivityRecord::getId).reversed()))
				.limit(MAX_INPUT_RECORDS)
				.toList();

		LocalDate today = LocalDate.now(SERVER_ZONE);
		LocalDate lastRecordDate = activityRecordRepository.findMaxRecordDateByUserId(userId);
		long daysSinceLastRecord = ChronoUnit.DAYS.between(lastRecordDate, today);
		String mode = daysSinceLastRecord >= COMEBACK_THRESHOLD_DAYS ? "COMEBACK" : "NORMAL";

		Map<Long, ActivityRecord> inputById = new LinkedHashMap<>();
		inputRecords.forEach(r -> inputById.put(r.getId(), r));

		String cacheKey = CacheKeys.sha256(PROMPT_VERSION + "|AUTO_COACH|ALL|" + start + "|" + end + "|"
				+ inputRecords.stream().sorted(Comparator.comparing(ActivityRecord::getId))
						.map(CacheKeys::recordStamp).reduce("", (a, b) -> a + "," + b));

		AiResult existingCache = aiResultRepository.findByUserIdAndCacheKey(userId, cacheKey).orElse(null);
		if (existingCache != null) {
			return AiCoachAutoResponse.exists(toResponse(existingCache, true, userId), eligibleCount, hasAnyCoach);
		}

		try {
			String systemPrompt = promptLoader.load();
			List<ComparePayloadHobby> hobbies = distinctHobbies(userId, inputRecords);
			List<ComparePayloadRecord> payloadRecords = inputRecords.stream()
					.map(r -> new ComparePayloadRecord(r.getId(), r.getRecordDate().toString(),
							truncate(r.getContent(), CONTENT_MAX), truncate(r.getDifficulty(), DIFFICULTY_MAX),
						RecordTraits.improvementOf(r) == null ? null : truncate(RecordTraits.improvementOf(r), DIFFICULTY_MAX)))
					.toList();
			CoachPayload payload = new CoachPayload(mode, hobbies, (int) daysSinceLastRecord, payloadRecords);

			AiCallResult result = aiCallService.call(userId, AiResultType.AUTO_COACH, systemPrompt, payload);
			StoredCoachResult stored = validate(result.content(), mode, inputById.keySet(), inputRecords);

			AiResult saved = new AiResult(userId, null, AiResultType.COACH.name(), start, end, toJson(stored),
					toJson(inputRecords.stream().map(ActivityRecord::getId).toList()), cacheKey, PROMPT_VERSION,
					result.model());
			saved.markAuto();
			aiResultRepository.save(saved);
			notificationSchedulerService.notifyCoachArrival(userId);

			return AiCoachAutoResponse.generated(toResponse(saved, false, userId, stored, inputById), eligibleCount,
					hasAnyCoach);
		} catch (ApiException e) {
			if (e.getCode() == ErrorCode.AI_LIMIT_EXCEEDED) {
				return AiCoachAutoResponse.limit(REQUIRED_RECORD_COUNT, hasAnyCoach);
			}
			// 동시 호출 제한·일시적 호출 실패·검증 실패는 사용자에게 오류로 보이지 않아야 한다(홈·회고 탭
			// 진입을 막지 않음) — 조건은 채웠지만 지금은 못 만들었다는 뜻으로 NOT_ELIGIBLE과 같은 모양을 쓴다.
			return AiCoachAutoResponse.notEligible(eligibleCount, REQUIRED_RECORD_COUNT, hasAnyCoach);
		} catch (java.io.IOException e) {
			return AiCoachAutoResponse.notEligible(eligibleCount, REQUIRED_RECORD_COUNT, hasAnyCoach);
		}
	}

	/** 새 기록들이 걸친 날짜 범위를 7~30일로 맞춘다. 가장 최근 날짜(end)는 고정하고 부족한 만큼 start를 당긴다. */
	private LocalDate[] clampAutoPeriod(LocalDate minDate, LocalDate maxDate) {
		long spanDays = ChronoUnit.DAYS.between(minDate, maxDate) + 1;
		if (spanDays < AUTO_PERIOD_MIN_DAYS) {
			return new LocalDate[] { maxDate.minusDays(AUTO_PERIOD_MIN_DAYS - 1L), maxDate };
		}
		if (spanDays > AUTO_PERIOD_MAX_DAYS) {
			return new LocalDate[] { maxDate.minusDays(AUTO_PERIOD_MAX_DAYS - 1L), maxDate };
		}
		return new LocalDate[] { minDate, maxDate };
	}

	private List<ComparePayloadHobby> distinctHobbies(Long userId, List<ActivityRecord> records) {
		Set<Long> hobbyIds = new java.util.LinkedHashSet<>();
		records.forEach(r -> hobbyIds.add(r.getHobbyId()));
		List<ComparePayloadHobby> hobbies = new ArrayList<>();
		for (Long hobbyId : hobbyIds) {
			hobbyRepository.findByIdAndUserId(hobbyId, userId)
					.ifPresent(h -> hobbies.add(new ComparePayloadHobby(h.getName(), h.getGoal())));
		}
		return hobbies;
	}

	private LocalDate periodStart(String period, LocalDate today) {
		return switch (period) {
			case "THIS_WEEK" -> today.minusDays(today.getDayOfWeek().getValue() - 1L);
			case "2W" -> today.minusDays(13);
			case "1M" -> today.minusDays(29);
			default -> throw new ApiException(ErrorCode.VALIDATION_ERROR, "period 값이 올바르지 않아요");
		};
	}

	private StoredCoachResult validate(String rawJson, String mode, Set<Long> allowedIds,
			List<ActivityRecord> inputRecords) {
		JsonNode node = aiResponseValidator.parse(rawJson);
		aiResponseValidator.requireFields(node, "periodSummary", "changes", "repeatedDifficulties", "flow",
				"questions", "directions");

		JsonNode summaryNode = node.path("periodSummary");
		if (!summaryNode.isTextual()) {
			throw new ApiException(ErrorCode.AI_FAILED, "지금은 AI를 쓸 수 없어요. 기록은 안전하게 저장돼 있어요.");
		}
		String periodSummary = summaryNode.asText().trim();
		if (periodSummary.isEmpty() || periodSummary.length() > PERIOD_SUMMARY_MAX
				|| containsForbiddenWord(periodSummary)) {
			throw new ApiException(ErrorCode.AI_FAILED, "지금은 AI를 쓸 수 없어요. 기록은 안전하게 저장돼 있어요.");
		}

		// 다음 행동은 이 결과에 담지 않는다. 근거 id가 없거나 금지·재촉 표현이 든 항목은 그 항목만 버린다.
		Map<String, Integer> drops = new LinkedHashMap<>();
		List<StoredCoachTextItem> flow = sanitizeSectionItems(node.path("flow"), allowedIds, FLOW_MAX_COUNT,
				FLOW_TEXT_MAX);
		List<StoredCoachTextItem> changes = sanitizeSectionItems(node.path("changes"), allowedIds, 2, TEXT_ITEM_MAX);
		List<StoredCoachTextItem> repeatedDifficulties = sanitizeSectionItems(node.path("repeatedDifficulties"),
				allowedIds, 2, TEXT_ITEM_MAX);
		List<StoredCoachTextItem> resolvedDifficulties = sanitizeSectionItems(node.path("resolvedDifficulties"),
				allowedIds, RESOLVED_MAX_COUNT, TEXT_ITEM_MAX);
		List<StoredCoachTextItem> questions = sanitizeSectionItems(node.path("questions"), allowedIds,
				QUESTION_MAX_COUNT, QUESTION_TEXT_MAX);
		List<StoredCoachDirection> directionPlans = sanitizeDirections(node.path("directions"), allowedIds,
				corpusOf(inputRecords), drops);
		List<StoredCoachTextItem> directions = directionPlans.stream()
				.map(plan -> new StoredCoachTextItem(plan.direction(), plan.recordIds())).toList();
		logDrops(drops, flow, questions, directionPlans);

		return new StoredCoachResult(mode, periodSummary, changes, repeatedDifficulties, null, null,
				inputRecords.size(), null, flow, resolvedDifficulties, questions, directions,
				computeStats(inputRecords), directionPlans);
	}

	/** 기록한 날·시간·감정 분포는 AI가 아니라 서버가 센다. */
	private StoredCoachStats computeStats(List<ActivityRecord> records) {
		int recordedDays = (int) records.stream().map(ActivityRecord::getRecordDate).distinct().count();
		int totalMinutes = records.stream().mapToInt(r -> r.getMinutes() == null ? 0 : r.getMinutes()).sum();
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (ActivityRecord record : records) {
			String label = feelingLabelOf(record);
			if (label != null) {
				counts.merge(label, 1, Integer::sum);
			}
		}
		List<StoredCoachStats.StoredFeelingCount> feelings = counts.entrySet().stream()
				.sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
						.thenComparing(Map.Entry.comparingByKey()))
				.map(e -> new StoredCoachStats.StoredFeelingCount(e.getKey(), e.getValue()))
				.toList();
		return new StoredCoachStats(records.size(), recordedDays, totalMinutes, feelings);
	}

	private String feelingLabelOf(ActivityRecord record) {
		if (record.getFeeling() == null) {
			return record.getFeelingLabel();
		}
		return switch (record.getFeeling()) {
			case PROUD -> "뿌듯함";
			case STUCK -> "답답함";
			case RELIEVED -> "개운함";
			case NEUTRAL -> "잘 모르겠음";
		};
	}

	/**
	 * 방향 후보: direction 한 문장, 근거 기록 1~2개, steps 1~3개. 근거가 없거나 시작 제안이 하나도 못 남은 후보만
	 * 버리고 나머지는 살린다. 왜 얼마나 버렸는지는 원인 추적을 위해 로그로 남긴다(사용자 글은 남기지 않는다).
	 */
	private List<StoredCoachDirection> sanitizeDirections(JsonNode arrayNode, Set<Long> allowedIds, String corpus,
			Map<String, Integer> drops) {
		List<StoredCoachDirection> result = new ArrayList<>();
		if (!arrayNode.isArray()) {
			drops.merge("directions:not-array", 1, Integer::sum);
			return result;
		}
		for (JsonNode itemNode : arrayNode) {
			JsonNode directionNode = itemNode.path("direction");
			if (!directionNode.isTextual()) {
				drops.merge("directions:no-direction-text", 1, Integer::sum);
				continue;
			}
			String direction = directionNode.asText().trim();
			if (direction.isEmpty() || direction.length() > DIRECTION_TEXT_MAX) {
				drops.merge("directions:bad-length", 1, Integer::sum);
				continue;
			}
			if (containsForbiddenWord(direction) || URGENCY_WORDS.stream().anyMatch(direction::contains)) {
				drops.merge("directions:forbidden-word", 1, Integer::sum);
				continue;
			}
			List<Long> ids = sanitizeIds(itemNode.path("recordIds"), allowedIds);
			if (ids.isEmpty()) {
				drops.merge("directions:no-valid-evidence", 1, Integer::sum);
				continue;
			}
			List<String> steps = sanitizeSteps(itemNode.path("steps"), corpus, drops);
			if (steps.isEmpty()) {
				drops.merge("directions:no-valid-steps", 1, Integer::sum);
				continue;
			}
			result.add(new StoredCoachDirection(direction, ids.stream().limit(DIRECTION_EVIDENCE_MAX).toList(), steps));
			if (result.size() == DIRECTION_MAX_COUNT) {
				break;
			}
		}
		return result;
	}

	private List<String> sanitizeSteps(JsonNode stepsNode, String corpus, Map<String, Integer> drops) {
		List<String> steps = new ArrayList<>();
		if (!stepsNode.isArray()) {
			return steps;
		}
		for (JsonNode stepNode : stepsNode) {
			if (!stepNode.isTextual()) {
				continue;
			}
			String step = stepNode.asText().trim();
			if (step.isEmpty() || step.length() > STEP_TEXT_MAX || containsForbiddenWord(step)
					|| URGENCY_WORDS.stream().anyMatch(step::contains)) {
				drops.merge("steps:bad-or-forbidden", 1, Integer::sum);
				continue;
			}
			if (DEADLINE_WORDS.stream().anyMatch(step::contains)) {
				drops.merge("steps:deadline-word", 1, Integer::sum);
				continue;
			}
			if (!InputWords.mentions(step, corpus)) {
				drops.merge("steps:no-input-word", 1, Integer::sum);
				continue;
			}
			steps.add(step);
			if (steps.size() == STEP_MAX_COUNT) {
				break;
			}
		}
		return steps;
	}

	private String corpusOf(List<ActivityRecord> records) {
		StringBuilder corpus = new StringBuilder();
		for (ActivityRecord record : records) {
			corpus.append(record.getContent()).append(' ');
			if (record.getDifficulty() != null) {
				corpus.append(record.getDifficulty()).append(' ');
			}
			if (record.getImprovement() != null) {
				corpus.append(record.getImprovement()).append(' ');
			}
		}
		return corpus.toString();
	}

	private void logDrops(Map<String, Integer> drops, List<StoredCoachTextItem> flow,
			List<StoredCoachTextItem> questions, List<StoredCoachDirection> plans) {
		if (drops.isEmpty() && !plans.isEmpty()) {
			return;
		}
		log.info("회고 항목 정리: 남은 흐름={}, 질문={}, 방향={}, 버린 이유={}", flow.size(), questions.size(), plans.size(),
				drops);
	}

	private List<StoredCoachTextItem> sanitizeSectionItems(JsonNode arrayNode, Set<Long> allowedIds, int maxCount,
			int maxLength) {
		List<StoredCoachTextItem> result = new ArrayList<>();
		if (!arrayNode.isArray()) {
			return result;
		}
		for (JsonNode itemNode : arrayNode) {
			JsonNode textNode = itemNode.path("text");
			if (!textNode.isTextual()) {
				continue;
			}
			String text = textNode.asText().trim();
			if (text.isEmpty() || text.length() > maxLength || containsForbiddenWord(text)
					|| URGENCY_WORDS.stream().anyMatch(text::contains)) {
				continue;
			}
			List<Long> ids = sanitizeIds(itemNode.path("recordIds"), allowedIds);
			if (ids.isEmpty()) {
				continue;
			}
			result.add(new StoredCoachTextItem(text, ids));
			if (result.size() == maxCount) {
				break;
			}
		}
		return result;
	}

	private List<Long> sanitizeIds(JsonNode idsNode, Set<Long> allowedIds) {
		List<Long> result = new ArrayList<>();
		if (!idsNode.isArray()) {
			return result;
		}
		for (JsonNode idNode : idsNode) {
			if (!idNode.canConvertToLong()) {
				continue;
			}
			long id = idNode.asLong();
			if (allowedIds.contains(id) && !result.contains(id)) {
				result.add(id);
			}
		}
		return result;
	}

	private boolean containsForbiddenWord(String text) {
		return FORBIDDEN_WORDS.stream().anyMatch(text::contains);
	}

	private String truncate(String text, int maxLength) {
		if (text == null) {
			return null;
		}
		return text.length() > maxLength ? text.substring(0, maxLength) : text;
	}

	private String toJson(Object value) {
		try {
			return objectMapper.writeValueAsString(value);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("COACH 결과를 JSON으로 바꾸지 못함", e);
		}
	}

	private StoredCoachResult readJson(String json) {
		try {
			return objectMapper.readValue(json, StoredCoachResult.class);
		} catch (JsonProcessingException e) {
			throw new ApiException(ErrorCode.NOT_FOUND, "저장된 결과를 읽지 못했어요");
		}
	}

	@Transactional(readOnly = true)
	public AiCoachResponse getById(Long userId, Long id) {
		AiResult result = aiResultRepository.findByIdAndUserId(id, userId)
				.filter(r -> r.getResultType().equals(AiResultType.COACH.name()))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "결과를 찾을 수 없어요"));
		return toResponse(result, true, userId);
	}

	@Transactional
	public AiCoachResponse submitFeedback(Long userId, Long id, String value) {
		AiResult result = aiResultRepository.findByIdAndUserId(id, userId)
				.filter(r -> r.getResultType().equals(AiResultType.COACH.name()))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "결과를 찾을 수 없어요"));
		result.setFeedback(value);
		return toResponse(result, true, userId);
	}

	/** 자동 회고를 처음 열어본 시각을 기록한다(멱등: 이미 봤으면 그대로 둔다). 내 결과에만. */
	@Transactional
	public AiCoachResponse markViewed(Long userId, Long id) {
		AiResult result = aiResultRepository.findByIdAndUserId(id, userId)
				.filter(r -> r.getResultType().equals(AiResultType.COACH.name()))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "결과를 찾을 수 없어요"));
		result.markViewed(java.time.LocalDateTime.now(SERVER_ZONE));
		return toResponse(result, true, userId);
	}

	/** nextAction의 "해봤어요·오늘은 쉴게요·너무 어려워요" 반응. 내 결과에만, 값은 그대로 저장한다. */
	@Transactional
	public AiCoachResponse submitReaction(Long userId, Long id, String value) {
		AiResult result = aiResultRepository.findByIdAndUserId(id, userId)
				.filter(r -> r.getResultType().equals(AiResultType.COACH.name()))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "결과를 찾을 수 없어요"));
		result.setReaction(value, java.time.LocalDateTime.now(SERVER_ZONE));
		return toResponse(result, true, userId);
	}

	/** 검색 대상으로 한 번에 불러오는 COACH 결과 상한. 사용자 한 명이 이 수를 넘기면(수년치) 더 오래된 결과는 검색에서 빠진다. */
	private static final int SEARCH_SCAN_LIMIT = 500;

	/**
	 * q(검색어)·from~to(생성일 범위)·hobbyId로 COACH 결과를 거르고 최신순 페이지네이션한다. DB의 JSON 함수에
	 * 기대지 않고(H2 테스트·MySQL 8.0/8.4 모두 동작) 최근 {@value #SEARCH_SCAN_LIMIT}개를 불러와 서비스에서
	 * 직접 문자열 포함 비교로 거른다(LIKE 와일드카드 주입 없음). 이 상한을 넘는 과거 결과는 검색되지 않는다.
	 */
	@Transactional(readOnly = true)
	public AiCoachListResponse search(Long userId, Long hobbyId, String q, LocalDate from, LocalDate to, int page,
			int size) {
		var scanPageable = org.springframework.data.domain.PageRequest.of(0, SEARCH_SCAN_LIMIT);
		List<AiResult> scanned = hobbyId != null
				? aiResultRepository.findByUserIdAndResultTypeAndHobbyIdOrderByCreatedAtDesc(userId,
						AiResultType.COACH.name(), hobbyId, scanPageable)
				: aiResultRepository.findByUserIdAndResultTypeOrderByCreatedAtDesc(userId, AiResultType.COACH.name(),
						scanPageable);

		String needle = q == null ? null : q.trim().toLowerCase();
		List<AiResult> filtered = scanned.stream()
				.filter(r -> from == null || !r.getCreatedAt().toLocalDate().isBefore(from))
				.filter(r -> to == null || !r.getCreatedAt().toLocalDate().isAfter(to))
				.filter(r -> needle == null || needle.isBlank() || matchesQuery(readJson(r.getResult()), needle))
				.toList();

		long totalCount = filtered.size();
		List<AiResult> pageItems = filtered.stream().skip((long) page * size).limit(size).toList();

		Map<Long, String> hobbyNames = hobbyRepository.findByUserIdOrderByIdAsc(userId).stream()
				.collect(java.util.stream.Collectors.toMap(Hobby::getId, Hobby::getName));

		List<com.growit.ai.dto.AiCoachListItemResponse> items = pageItems.stream()
				.map(r -> toListItem(r, userId, hobbyNames)).toList();
		return new AiCoachListResponse(items, totalCount);
	}

	private boolean matchesQuery(StoredCoachResult stored, String needle) {
		List<String> haystack = new ArrayList<>();
		haystack.add(stored.periodSummary());
		stored.changes().forEach(item -> haystack.add(item.text()));
		stored.repeatedDifficulties().forEach(item -> haystack.add(item.text()));
		for (List<StoredCoachTextItem> section : java.util.Arrays.asList(stored.flow(), stored.resolvedDifficulties(),
				stored.questions(), stored.directions())) {
			if (section != null) {
				section.forEach(item -> haystack.add(item.text()));
			}
		}
		if (stored.directionPlans() != null) {
			stored.directionPlans().forEach(plan -> haystack.addAll(plan.steps()));
		}
		addActionText(haystack, stored.nextAction());
		addActionText(haystack, stored.comebackAction());
		addActionText(haystack, stored.simplifiedAction());
		return haystack.stream().filter(java.util.Objects::nonNull)
				.anyMatch(text -> text.toLowerCase().contains(needle));
	}

	private void addActionText(List<String> haystack, StoredCoachAction action) {
		if (action == null) {
			return;
		}
		haystack.add(action.title());
		haystack.add(action.reason());
	}

	private com.growit.ai.dto.AiCoachListItemResponse toListItem(AiResult result, Long userId,
			Map<Long, String> hobbyNames) {
		StoredCoachResult stored = readJson(result.getResult());
		boolean nextIsActive = stored.nextAction() != null;
		StoredCoachAction currentAction = nextIsActive
				? (stored.simplifiedAction() != null ? stored.simplifiedAction() : stored.nextAction())
				: (stored.simplifiedAction() != null ? stored.simplifiedAction() : stored.comebackAction());
		String summary = stored.periodSummary() == null ? null
				: stored.periodSummary().substring(0, Math.min(100, stored.periodSummary().length()));
		// O1(C.6): hobbyId가 있어도 그 분야가 이미 삭제됐으면(기록을 모두 지운 뒤 분야 삭제) hobbyNames에
		// 없어 getOrDefault가 자리표시자로 떨어진다 — "분야"라는 글자 자체를 보여주는 대신 "전체"와
		// 구분되는 "삭제된 분야"로 표시해 진짜 전체 대상 회고와 섞이지 않게 한다.
		String hobbyName = result.getHobbyId() == null ? "전체"
				: hobbyNames.getOrDefault(result.getHobbyId(), "삭제된 분야");
		return new com.growit.ai.dto.AiCoachListItemResponse(
				result.getId(),
				result.getCreatedAt(),
				result.getStartDate(),
				result.getEndDate(),
				result.getHobbyId(),
				hobbyName,
				summary,
				currentAction == null ? null : currentAction.title(),
				result.isAuto(),
				result.isAuto() && result.getViewedAt() == null,
				result.getFeedback(),
				result.getReaction());
	}

	/**
	 * "너무 어려워요"를 실제로 반영한다. 결과당 1회만 되고(이미 줄였으면 409),
	 * 근거는 원래 행동의 recordIds 중 최대 5개로 좁혀 모델에 넘긴다(새 근거를 만들지 않는다).
	 */
	@Transactional
	public AiCoachResponse simplify(Long userId, Long id) {
		AiResult result = aiResultRepository.findByIdAndUserId(id, userId)
				.filter(r -> r.getResultType().equals(AiResultType.COACH.name()))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "결과를 찾을 수 없어요"));

		StoredCoachResult stored = readJson(result.getResult());
		if (stored.simplifiedAction() != null) {
			throw new ApiException(ErrorCode.AI_ALREADY_SIMPLIFIED, "이미 더 작게 바꿨어요. 지금은 쉬어도 괜찮아요.");
		}
		StoredCoachAction original = stored.nextAction() != null ? stored.nextAction() : stored.comebackAction();
		if (original == null) {
			throw new ApiException(ErrorCode.NOT_FOUND, "더 작게 바꿀 행동이 없어요");
		}

		List<Long> evidenceIds = original.recordIds().stream().limit(MAX_SIMPLIFY_EVIDENCE).toList();
		List<ActivityRecord> evidenceRecords = evidenceIds.stream()
				.map(evidenceId -> activityRecordRepository.findByIdAndUserId(evidenceId, userId).orElse(null))
				.filter(java.util.Objects::nonNull)
				.toList();

		String systemPrompt;
		try {
			systemPrompt = simplifyPromptLoader.load();
		} catch (java.io.IOException e) {
			throw new ApiException(ErrorCode.AI_FAILED, "지금은 AI를 쓸 수 없어요. 기록은 안전하게 저장돼 있어요.");
		}

		List<ComparePayloadRecord> payloadRecords = evidenceRecords.stream()
				.map(r -> new ComparePayloadRecord(r.getId(), r.getRecordDate().toString(),
						truncate(r.getContent(), CONTENT_MAX), truncate(r.getDifficulty(), DIFFICULTY_MAX),
						RecordTraits.improvementOf(r) == null ? null : truncate(RecordTraits.improvementOf(r), DIFFICULTY_MAX)))
				.toList();
		SimplifyPayload payload = new SimplifyPayload(original.title(), original.minutes(), original.reason(),
				payloadRecords);

		AiCallResult callResult = aiCallService.call(userId, AiResultType.SIMPLIFY, systemPrompt, payload);
		Set<Long> allowedIds = new java.util.HashSet<>(evidenceIds);
		StoredCoachAction simplified = validateSimplifiedAction(callResult.content(), allowedIds, evidenceIds);

		StoredCoachResult updated = new StoredCoachResult(stored.mode(), stored.periodSummary(), stored.changes(),
				stored.repeatedDifficulties(), stored.nextAction(), stored.comebackAction(), stored.recordsRead(),
				simplified);
		result.setResult(toJson(updated));
		result.setReaction(null, null);
		return toResponse(result, true, userId);
	}

	private StoredCoachAction validateSimplifiedAction(String rawJson, Set<Long> allowedIds,
			List<Long> fallbackIds) {
		JsonNode node = aiResponseValidator.parse(rawJson);
		aiResponseValidator.requireFields(node, "title", "minutes", "reason");

		JsonNode titleNode = node.path("title");
		JsonNode reasonNode = node.path("reason");
		if (!titleNode.isTextual()) {
			throw new ApiException(ErrorCode.AI_FAILED, "지금은 AI를 쓸 수 없어요. 기록은 안전하게 저장돼 있어요.");
		}
		String title = titleNode.asText().trim();
		String reason = reasonNode.isTextual() ? reasonNode.asText().trim() : "";
		if (title.isEmpty() || title.length() > ACTION_TITLE_MAX || containsForbiddenWord(title)
				|| reason.length() > ACTION_REASON_MAX || containsForbiddenWord(reason)) {
			throw new ApiException(ErrorCode.AI_FAILED, "지금은 AI를 쓸 수 없어요. 기록은 안전하게 저장돼 있어요.");
		}
		int minutesRaw = node.path("minutes").asInt(SIMPLIFY_MIN_MINUTES);
		int minutes = Math.min(Math.max(minutesRaw, SIMPLIFY_MIN_MINUTES), SIMPLIFY_MAX_MINUTES);
		List<Long> ids = sanitizeIds(node.path("recordIds"), allowedIds);
		if (ids.isEmpty()) {
			ids = fallbackIds;
		}
		return new StoredCoachAction(title, minutes, reason, ids);
	}

	@Transactional(readOnly = true)
	public AiCoachResponse latest(Long userId) {
		List<AiResult> results = aiResultRepository.findByUserIdAndResultTypeOrderByCreatedAtDesc(userId,
				AiResultType.COACH.name(), org.springframework.data.domain.PageRequest.of(0, 1));
		return results.isEmpty() ? null : toResponse(results.get(0), true, userId);
	}

	private AiCoachResponse toResponse(AiResult result, boolean reused, Long userId) {
		StoredCoachResult stored = readJson(result.getResult());
		return toResponse(result, reused, userId, stored, null);
	}

	private AiCoachResponse toResponse(AiResult result, boolean reused, Long userId, StoredCoachResult stored,
			Map<Long, ActivityRecord> preloaded) {
		// simplifiedAction이 있으면 그 자리(nextAction 또는 comebackAction, 원래 둘 중 하나만 채워져 있다)를
		// 현재 행동으로 보여준다. 원래 행동은 stored JSON에는 그대로 남아 있지만 응답에는 내보내지 않는다.
		boolean nextIsActive = stored.nextAction() != null;
		StoredCoachAction currentNextAction = nextIsActive && stored.simplifiedAction() != null
				? stored.simplifiedAction() : stored.nextAction();
		StoredCoachAction currentComebackAction = !nextIsActive && stored.simplifiedAction() != null
				? stored.simplifiedAction() : stored.comebackAction();
		return new AiCoachResponse(
				false, null, null,
				result.getId(),
				stored.mode(),
				result.getStartDate(),
				result.getEndDate(),
				result.getCreatedAt(),
				reused,
				stored.periodSummary(),
				stored.changes().stream().map(item -> toTextItemResponse(item, userId, preloaded)).toList(),
				stored.repeatedDifficulties().stream().map(item -> toTextItemResponse(item, userId, preloaded)).toList(),
				toActionResponse(currentNextAction, userId, preloaded),
				toActionResponse(currentComebackAction, userId, preloaded),
				stored.recordsRead(),
				result.getFeedback(),
				result.getReaction(),
				computeCardState(result, stored.simplifiedAction() != null),
				result.isAuto() && result.getViewedAt() == null,
				stored.isReflection() ? 2 : null,
				toTextItems(stored.flow(), userId, preloaded),
				toTextItems(stored.resolvedDifficulties(), userId, preloaded),
				toTextItems(stored.questions(), userId, preloaded),
				toTextItems(stored.directions(), userId, preloaded),
				toStatsResponse(stored.stats()),
				toDirectionPlans(stored.directionPlans(), userId, preloaded));
	}

	private List<CoachDirectionResponse> toDirectionPlans(List<StoredCoachDirection> plans, Long userId,
			Map<Long, ActivityRecord> preloaded) {
		return plans == null ? null
				: plans.stream().map(plan -> new CoachDirectionResponse(plan.direction(),
						toEvidence(plan.recordIds(), userId, preloaded), plan.steps())).toList();
	}

	private List<CoachTextItemResponse> toTextItems(List<StoredCoachTextItem> items, Long userId,
			Map<Long, ActivityRecord> preloaded) {
		return items == null ? null
				: items.stream().map(item -> toTextItemResponse(item, userId, preloaded)).toList();
	}

	private CoachStatsResponse toStatsResponse(StoredCoachStats stats) {
		if (stats == null) {
			return null;
		}
		return new CoachStatsResponse(stats.recordCount(), stats.recordedDays(), stats.totalMinutes(),
				stats.feelings().stream().map(f -> new CoachFeelingCount(f.label(), f.count())).toList());
	}

	/**
	 * 홈에서 카드를 어떻게 보여줄지 서버 시간대(Asia/Seoul) 기준으로 정한다. 생성 후 7일이 지났거나
	 * "해봤어요" 반응이 어제 이전이면 EXPIRED가 다른 상태보다 먼저다. "오늘은 쉴게요"는 그날 하루만
	 * 카드를 접어 두고 다음 날엔 다시 ACTIVE로 돌아온다. 이미 한 번 줄였는데 또 "너무 어려워요"가
	 * 오면 더 줄이는 루프를 만들지 않고 RESTING으로 끝맺는다.
	 */
	private String computeCardState(AiResult result, boolean alreadySimplified) {
		LocalDate today = LocalDate.now(SERVER_ZONE);
		LocalDate createdDate = result.getCreatedAt().toLocalDate();
		if (ChronoUnit.DAYS.between(createdDate, today) > 7) {
			return "EXPIRED";
		}
		String reaction = result.getReaction();
		LocalDate reactedDate = result.getReactedAt() == null ? null : result.getReactedAt().toLocalDate();
		if ("TRIED".equals(reaction)) {
			return today.equals(reactedDate) ? "CELEBRATE" : "EXPIRED";
		}
		if ("REST_TODAY".equals(reaction)) {
			return today.equals(reactedDate) ? "RESTING" : "ACTIVE";
		}
		if ("TOO_HARD".equals(reaction) && alreadySimplified) {
			return "RESTING";
		}
		return "ACTIVE";
	}

	private CoachTextItemResponse toTextItemResponse(StoredCoachTextItem item, Long userId,
			Map<Long, ActivityRecord> preloaded) {
		return new CoachTextItemResponse(item.text(), toEvidence(item.recordIds(), userId, preloaded));
	}

	private CoachActionResponse toActionResponse(StoredCoachAction action, Long userId,
			Map<Long, ActivityRecord> preloaded) {
		if (action == null) {
			return null;
		}
		return new CoachActionResponse(action.title(), action.minutes(), action.reason(),
				toEvidence(action.recordIds(), userId, preloaded));
	}

	private List<CoachEvidence> toEvidence(List<Long> ids, Long userId, Map<Long, ActivityRecord> preloaded) {
		List<CoachEvidence> evidence = new ArrayList<>();
		for (Long id : ids) {
			ActivityRecord record = preloaded != null && preloaded.containsKey(id)
					? preloaded.get(id)
					: activityRecordRepository.findByIdAndUserId(id, userId).orElse(null);
			if (record != null) {
				evidence.add(new CoachEvidence(record.getId(), record.getRecordDate(), record.getContent()));
			}
		}
		return evidence;
	}
}
