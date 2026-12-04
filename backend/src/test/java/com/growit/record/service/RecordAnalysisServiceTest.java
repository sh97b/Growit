package com.growit.record.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.growit.ai.client.AiChatClient;
import com.growit.ai.client.AiChatResponse;
import com.growit.ai.config.AiProperties;
import com.growit.ai.entity.AiLogState;
import com.growit.ai.entity.AiResultType;
import com.growit.ai.repository.AiLogRepository;
import com.growit.ai.service.AiCallService;
import com.growit.ai.service.AiResponseValidator;
import com.growit.ai.service.AiUsageService;
import com.growit.hobby.entity.Hobby;
import com.growit.hobby.repository.HobbyRepository;
import com.growit.record.entity.ActivityRecord;
import com.growit.record.entity.AiStatus;
import com.growit.record.entity.Feeling;
import com.growit.record.repository.ActivityRecordRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.transaction.PlatformTransactionManager;

@DataJpaTest
class RecordAnalysisServiceTest {

	@Autowired
	private ActivityRecordRepository activityRecordRepository;

	@Autowired
	private HobbyRepository hobbyRepository;

	@Autowired
	private AiLogRepository aiLogRepository;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private final AiChatClient aiChatClient = mock(AiChatClient.class);
	private final ObjectMapper objectMapper = new ObjectMapper();

	private AiProperties enabledProperties() {
		AiProperties properties = new AiProperties();
		properties.setApiKey("key");
		properties.setModel("model");
		properties.setMaxConcurrency(2);
		return properties;
	}

	private RecordAnalysisService service(AiProperties properties) {
		AiUsageService usageService = new AiUsageService(aiLogRepository, properties);
		AiCallService callService = new AiCallService(properties, aiChatClient, aiLogRepository, usageService,
				objectMapper);
		AiResponseValidator validator = new AiResponseValidator(objectMapper);
		return new RecordAnalysisService(activityRecordRepository, hobbyRepository, callService, validator,
				aiLogRepository, objectMapper, transactionManager);
	}

	private Long createHobby(Long userId) {
		return hobbyRepository.save(new Hobby(userId, "기타", "코드 전환 매끄럽게")).getId();
	}

	private ActivityRecord createPendingRecord(Long userId, Long hobbyId, LocalDate date, String content) {
		ActivityRecord record = new ActivityRecord(userId, hobbyId, date, content, 20, "코드 전환이 느렸다", Feeling.NEUTRAL,
				false);
		record.markAnalysisPending(LocalDateTime.now());
		return activityRecordRepository.save(record);
	}

	private void stubAiResponse(String json) {
		given(aiChatClient.complete(anyString(), anyString())).willReturn(new AiChatResponse(json, 10, "model"));
	}

	@Test
	void analyze_success_savesTitleTagsRelatedAndChange() {
		Long hobbyId = createHobby(1L);
		ActivityRecord previous = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 1), "이전 연습");
		previous.markAnalysisDone(null);
		activityRecordRepository.save(previous);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "코드 전환 연습");

		stubAiResponse(("{\"title\":\"코드 전환 연습\",\"tags\":[\"코드전환\"],\"relatedRecordIds\":[%d],"
				+ "\"change\":{\"text\":\"기록상 코드 전환이 매끄러워졌어요\",\"evidenceRecordId\":%d}}")
				.formatted(previous.getId(), previous.getId()));

		service(enabledProperties()).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).contains("코드 전환 연습").contains("코드전환")
				.contains(String.valueOf(previous.getId()));
	}

	@Test
	void analyze_noHistory_leavesRelatedAndChangeEmpty() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "첫 연습");

		stubAiResponse("{\"title\":\"첫 연습\",\"tags\":[\"시작\"],\"relatedRecordIds\":[999],"
				+ "\"change\":{\"text\":\"기록상 달라졌어요\",\"evidenceRecordId\":999}}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).contains("\"relatedRecordIds\":[]").contains("\"change\":null");
	}

	@Test
	void analyze_invalidJson_marksFailed() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.now(), "연습");
		stubAiResponse("이것은 JSON이 아니다");

		service(enabledProperties()).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.FAILED);
	}

	@Test
	void analyze_promptFileMissing_marksFailedAndLogsFailWithoutCallingProvider() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.now(), "연습");
		RecordAnalysisService service = service(enabledProperties());
		service.promptLoader = new SystemPromptLoader("does-not-exist.txt");

		service.analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.FAILED);
		verifyNoInteractions(aiChatClient);
		assertThat(aiLogRepository.findAll()).anyMatch(
				log -> log.getResultType().equals(AiResultType.ANALYSIS.name())
						&& log.getState().equals(AiLogState.FAIL.name()));
	}

	@Test
	void analyze_evidenceIdNotInHistory_dropsChangeOnly() {
		Long hobbyId = createHobby(1L);
		ActivityRecord previous = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 1), "이전 연습");
		previous.markAnalysisDone(null);
		activityRecordRepository.save(previous);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "연습");

		stubAiResponse("{\"title\":\"연습 제목\",\"tags\":[\"연습\"],\"relatedRecordIds\":[],"
				+ "\"change\":{\"text\":\"기록상 달라졌어요\",\"evidenceRecordId\":99999}}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).contains("연습 제목").contains("\"change\":null");
	}

	@Test
	void analyze_forbiddenWordInTitle_dropsTitleOnly() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.now(), "연습");
		stubAiResponse("{\"title\":\"실력이 늘었어요\",\"tags\":[\"연습\"],\"relatedRecordIds\":[],\"change\":null}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).contains("\"title\":null").contains("연습");
	}

	@Test
	void analyze_forbiddenWordInTag_dropsThatTagOnly() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.now(), "연습");
		stubAiResponse("{\"title\":\"오늘의 연습\",\"tags\":[\"점수관리\",\"코드전환\"],\"relatedRecordIds\":[],\"change\":null}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiAnalysis()).contains("코드전환").doesNotContain("점수관리");
	}

	@Test
	void analyze_analysisUserLimitExceeded_marksFailedAndLogsLimitWithoutCallingProvider() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.now(), "연습");
		AiProperties properties = enabledProperties();
		properties.setAnalysisUserDailyLimit(0);

		service(properties).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.FAILED);
		verifyNoInteractions(aiChatClient);
		assertThat(aiLogRepository.findAll()).anyMatch(
				log -> log.getResultType().equals(AiResultType.ANALYSIS.name())
						&& log.getState().equals(AiLogState.LIMIT.name()));
	}

	@Test
	void analyze_recordAlreadyDone_skipsQuietlyWithoutCallingProvider() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.now(), "연습");
		current.markAnalysisDone("{\"title\":\"기존 결과\"}");
		activityRecordRepository.save(current);

		service(enabledProperties()).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiAnalysis()).contains("기존 결과");
		verifyNoInteractions(aiChatClient);
	}

	@Test
	void analyze_recordDeleted_doesNotThrow() {
		service(enabledProperties()).analyze(99999L, 1L);
		verifyNoInteractions(aiChatClient);
	}

	@Test
	void analyze_separatesDataBetweenAccounts() {
		Long hobbyA = createHobby(1L);
		Long hobbyB = createHobby(2L);
		ActivityRecord recordA = createPendingRecord(1L, hobbyA, LocalDate.now(), "A의 연습");
		createPendingRecord(2L, hobbyB, LocalDate.now(), "B의 연습");

		// A의 recordId로 사용자 B를 지정하면 소유자가 달라 분석 대상이 아니다.
		service(enabledProperties()).analyze(recordA.getId(), 2L);

		ActivityRecord resultA = activityRecordRepository.findById(recordA.getId()).orElseThrow();
		assertThat(resultA.getAiStatus()).isEqualTo(AiStatus.PENDING);
		verifyNoInteractions(aiChatClient);
	}

	@Test
	void analyze_success_storesPromptVersionAndModel() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.now(), "연습");
		stubAiResponse("{\"title\":\"연습\",\"tags\":[],\"relatedRecordIds\":[],\"change\":null}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiAnalysis()).contains("\"promptVersion\":32").contains("\"model\":\"model\"");
	}

	@Test
	void readJson_missingPromptVersionAndModel_deserializesWithNulls() {
		RecordAnalysisService service = service(enabledProperties());
		StoredAnalysis stored = service.readJson("{\"title\":\"예전 결과\",\"tags\":[],\"relatedRecordIds\":[],"
				+ "\"change\":null,\"tagsFeedback\":null,\"changeFeedback\":null}");

		assertThat(stored.title()).isEqualTo("예전 결과");
		assertThat(stored.promptVersion()).isNull();
		assertThat(stored.model()).isNull();
	}

	@Test
	void markQueueRejected_pendingRecord_marksFailed() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.now(), "연습");

		service(enabledProperties()).markQueueRejected(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.FAILED);
	}

	/** 카드 규칙을 보는 테스트가 nextAction 누락 재호출(T15)에 걸리지 않게 하는 기본 제안. */
	private static final String FILLER_ACTION = "\"nextAction\":{\"text\":\"코드 전환을 천천히 쳐 봐요\",\"minutes\":5,\"reason\":\"전환이 느렸어요\"}";
	private static final String BASE = "{\"title\":\"연습\",\"tags\":[],\"relatedRecordIds\":[],\"change\":null,";

	/** %ID%는 분석할 기록의 id로 바뀐다(근거 id가 입력으로 준 기록이어야 해서). */
	private static String actionJson(String text, String minutes, String reason, String evidenceId) {
		return "{\"text\":\"" + text + "\",\"minutes\":" + minutes + ",\"reason\":\"" + reason
				+ "\",\"evidenceRecordId\":" + evidenceId + "}";
	}

	private static String goodAction() {
		return actionJson("코드 전환을 두 박자씩 나눠 천천히 쳐 봐요", "7", "코드 전환이 느렸다고 적었어요", "%ID%");
	}

	private ActivityRecord analyzeWithNextAction(String nextActionJson) {
		return analyzeWithNextAction(nextActionJson, false);
	}

	private ActivityRecord analyzeWithNextAction(String nextActionJson, boolean strict) {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "연습");
		stubAiResponse(BASE + "\"nextAction\":" + nextActionJson.replace("%ID%", String.valueOf(current.getId())) + "}");
		RecordAnalysisService service = service(enabledProperties());
		service.strictSpecificity = strict;
		service.analyze(current.getId(), 1L);
		return activityRecordRepository.findById(current.getId()).orElseThrow();
	}

	@Test
	void analyze_nextAction_savedWithReasonEvidenceAndWithoutState() {
		ActivityRecord result = analyzeWithNextAction(goodAction());

		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).contains("코드 전환을 두 박자씩 나눠 천천히 쳐 봐요").contains("\"minutes\":7")
				.contains("\"state\":null").contains("코드 전환이 느렸다고 적었어요")
				.contains("\"evidenceRecordId\":" + result.getId());
	}

	@Test
	void analyze_nextActionNull_keepsRestOfResult() {
		ActivityRecord result = analyzeWithNextAction("null");

		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).contains("\"nextAction\":null").contains("\"title\":\"연습\"");
	}

	@Test
	void analyze_urgentOrForbiddenWordsInNextAction_dropsNextActionOnly() {
		for (String text : new String[] {"꼭 코드 전환을 쳐 봐요", "반드시 코드 전환을 쳐 봐요", "코드 전환을 지금 해야 해요",
				"코드 전환을 빨리 쳐 봐요", "코드 전환 실력이 늘었는지 봐요"}) {
			ActivityRecord result = analyzeWithNextAction(actionJson(text, "5", "코드 전환이 느렸어요", "%ID%"));

			assertThat(result.getAiStatus()).as(text).isEqualTo(AiStatus.DONE);
			assertThat(result.getAiAnalysis()).as(text).contains("\"nextAction\":null").contains("\"title\":\"연습\"");
		}
	}

	@Test
	void analyze_nextActionMinutesOutOfRangeOrTooLong_dropsNextActionOnly() {
		String longText = "코드 전환" + "가".repeat(80);
		for (String json : new String[] {actionJson("코드 전환을 쳐 봐요", "4", "코드 전환이 느렸어요", "%ID%"),
				actionJson("코드 전환을 쳐 봐요", "11", "코드 전환이 느렸어요", "%ID%"),
				actionJson("코드 전환을 쳐 봐요", "\"7\"", "코드 전환이 느렸어요", "%ID%"),
				actionJson("코드 전환을 쳐 봐요", "7.5", "코드 전환이 느렸어요", "%ID%"),
				actionJson(longText, "7", "코드 전환이 느렸어요", "%ID%"),
				actionJson(" ", "7", "코드 전환이 느렸어요", "%ID%")}) {
			ActivityRecord result = analyzeWithNextAction(json);

			assertThat(result.getAiStatus()).as(json).isEqualTo(AiStatus.DONE);
			assertThat(result.getAiAnalysis()).as(json).contains("\"nextAction\":null");
		}
	}

	/** reason은 없거나 비어 있어도 카드를 살린다(reason 없이 저장). 나머지 하드 검사는 그대로 nextAction만 버린다. */
	@Test
	void analyze_nextActionWithoutOrEmptyReason_keepsCardWithoutReason() {
		String missing = "{\"text\":\"코드 전환을 천천히 쳐 봐요\",\"minutes\":7,\"evidenceRecordId\":%ID%}";
		String nullReason = "{\"text\":\"코드 전환을 천천히 쳐 봐요\",\"minutes\":7,\"reason\":null,\"evidenceRecordId\":%ID%}";
		String empty = actionJson("코드 전환을 천천히 쳐 봐요", "7", "", "%ID%");
		String blank = actionJson("코드 전환을 천천히 쳐 봐요", "7", "   ", "%ID%");
		for (String json : new String[] {missing, nullReason, empty, blank}) {
			ActivityRecord result = analyzeWithNextAction(json);

			assertThat(result.getAiStatus()).as(json).isEqualTo(AiStatus.DONE);
			assertThat(result.getAiAnalysis()).as(json).contains("코드 전환을 천천히 쳐 봐요").doesNotContain("\"nextAction\":null");
			assertThat(result.getAiAnalysis()).as(json).contains("\"reason\":null");
		}
	}

	@Test
	void analyze_nextActionWithoutReason_stillDroppedByOtherHardChecks() {
		for (String json : new String[] {
				"{\"text\":\"코드 전환을 천천히 쳐 봐요\",\"minutes\":11,\"evidenceRecordId\":%ID%}",
				"{\"text\":\"" + "가".repeat(81) + "\",\"minutes\":7,\"evidenceRecordId\":%ID%}",
				"{\"text\":\"반드시 코드 전환을 쳐 봐요\",\"minutes\":7,\"evidenceRecordId\":%ID%}",
				"{\"text\":\"코드 전환을 쳐 봐요\",\"minutes\":7,\"reason\":5,\"evidenceRecordId\":%ID%}"}) {
			assertThat(analyzeWithNextAction(json).getAiAnalysis()).as(json).contains("\"nextAction\":null");
		}
	}

	@Test
	void analyze_nextActionEvidenceMissing_isReplacedByThisRecord() {
		String noEvidence = "{\"text\":\"코드 전환을 천천히 쳐 봐요\",\"minutes\":7,\"reason\":\"코드 전환이 느렸어요\"}";

		ActivityRecord result = analyzeWithNextAction(noEvidence);

		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).contains("\"evidenceRecordId\":" + result.getId());
	}

	@Test
	void analyze_nextActionEvidenceNotInInput_isReplacedByThisRecord() {
		ActivityRecord result = analyzeWithNextAction(actionJson("코드 전환을 천천히 쳐 봐요", "7", "코드 전환이 느렸어요", "99999"));

		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).contains("\"evidenceRecordId\":" + result.getId());
	}

	@Test
	void analyze_nextActionEvidenceIsOtherUsersRecord_dropsNextActionOnly() {
		Long otherHobby = createHobby(2L);
		ActivityRecord others = createPendingRecord(2L, otherHobby, LocalDate.of(2026, 10, 9), "남의 기록");
		ActivityRecord result = analyzeWithNextAction(
				actionJson("코드 전환을 천천히 쳐 봐요", "7", "코드 전환이 느렸어요", String.valueOf(others.getId())));

		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).contains("\"nextAction\":null");
	}

	@Test
	void analyze_nextActionEvidenceFromHistory_isAccepted() {
		Long hobbyId = createHobby(1L);
		ActivityRecord previous = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 1), "이전 연습");
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "연습");
		stubAiResponse(BASE + "\"nextAction\":"
				+ actionJson("코드 전환을 천천히 쳐 봐요", "7", "지난번에도 코드 전환이 느렸어요", String.valueOf(previous.getId())) + "}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiAnalysis()).contains("\"evidenceRecordId\":" + previous.getId());
	}

	/** 구체성 검사(일반 표현·입력 낱말)는 기본이 완화라 통과하고 로그만 남긴다. */
	@Test
	void analyze_genericOrVagueNextAction_passesInRelaxedModeWithSoftLog() {
		java.util.List<String> logs = captureLogs();
		String generic = actionJson("코드 전환을 다시 연습해 봐요", "7", "코드 전환이 느렸어요", "%ID%");
		String vague = actionJson("조용한 곳에서 물을 마시며 쉬어 봐요", "5", "코드 전환이 느렸어요", "%ID%");

		assertThat(analyzeWithNextAction(generic).getAiAnalysis()).doesNotContain("\"nextAction\":null");
		assertThat(analyzeWithNextAction(vague).getAiAnalysis()).doesNotContain("\"nextAction\":null");

		assertThat(logs).anyMatch(line -> line.contains("NEXT_ACTION_SOFT") && line.contains("reason=GENERIC"));
		assertThat(logs).anyMatch(line -> line.contains("NEXT_ACTION_SOFT") && line.contains("reason=NO_INPUT_WORD"));
	}

	@Test
	void analyze_genericOrVagueNextAction_isDroppedInStrictMode() {
		java.util.List<String> logs = captureLogs();
		String[] generics = {"코드 전환을 다시 연습해 봐요", "자신 있는 곳을 한 번 더 쳐 봐요", "기타를 꾸준히 쳐 봐요", "코드 전환을 복습해 봐요"};
		for (String generic : generics) {
			ActivityRecord result = analyzeWithNextAction(actionJson(generic, "7", "코드 전환이 느렸어요", "%ID%"), true);

			assertThat(result.getAiAnalysis()).as(generic).contains("\"nextAction\":null");
		}
		ActivityRecord vague = analyzeWithNextAction(actionJson("조용한 곳에서 물을 마시며 쉬어 봐요", "5", "코드 전환이 느렸어요", "%ID%"), true);
		assertThat(vague.getAiAnalysis()).contains("\"nextAction\":null");
		ActivityRecord concrete = analyzeWithNextAction(
				actionJson("넘어가는 코드 전환만 박자 없이 열 번 바꿔 봐요", "7", "코드 전환이 느렸다고 적었어요", "%ID%"), true);
		assertThat(concrete.getAiAnalysis()).doesNotContain("\"nextAction\":null");

		assertThat(logs).anyMatch(line -> line.contains("NEXT_ACTION_DROPPED") && line.contains("reason=GENERIC"));
		assertThat(logs).anyMatch(line -> line.contains("NEXT_ACTION_DROPPED") && line.contains("reason=NO_INPUT_WORD"));
	}

	@Test
	void analyze_nextActionDropLogs_carryReasonAndRecordId() {
		java.util.List<String> logs = captureLogs();

		ActivityRecord missing = analyzeWithNextAction("null");
		analyzeWithNextAction(actionJson("코드 전환을 쳐 봐요", "11", "코드 전환이 느렸어요", "%ID%"));
		analyzeWithNextAction("\"문자열\"");
		analyzeWithNextAction("{\"text\":\"코드 전환을 쳐 봐요\"}");
		analyzeWithNextAction(actionJson("꼭 코드 전환을 쳐 봐요", "7", "코드 전환이 느렸어요", "%ID%"));
		analyzeWithNextAction(actionJson(" ", "7", "코드 전환이 느렸어요", "%ID%"));

		assertThat(logs).anyMatch(line -> line.contains("NEXT_ACTION_DROPPED") && line.contains("reason=MISSING")
				&& line.contains("recordId=" + missing.getId()));
		for (String reason : new String[] {"RANGE", "PARSE", "FIELD", "FORBIDDEN", "LENGTH"}) {
			assertThat(logs).as(reason).anyMatch(line -> line.contains("NEXT_ACTION_DROPPED") && line.contains("reason=" + reason));
		}
	}

	@Test
	void analyze_nextActionAbsentFromResponse_logsMissingAndHasNoCard() {
		java.util.List<String> logs = captureLogs();
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "연습");
		stubAiResponse("{\"title\":\"연습\",\"tags\":[],\"relatedRecordIds\":[],\"change\":null}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).contains("\"nextAction\":null");
		assertThat(logs).anyMatch(line -> line.contains("NEXT_ACTION_DROPPED") && line.contains("reason=MISSING"));
	}

	@Test
	void analyze_sendsThisRecordIdToAi() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "연습");
		stubAiResponse(BASE + FILLER_ACTION + "}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		assertThat(capturedUserPrompt()).contains("\"id\":" + current.getId());
	}

	private java.util.List<String> captureLogs() {
		ch.qos.logback.classic.Logger logger =
				(ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(RecordAnalysisService.class);
		ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
				new ch.qos.logback.core.read.ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		return new java.util.AbstractList<>() {
			@Override
			public String get(int index) {
				return appender.list.get(index).getFormattedMessage();
			}

			@Override
			public int size() {
				return appender.list.size();
			}
		};
	}

	private String capturedUserPrompt() {
		org.mockito.ArgumentCaptor<String> captor = org.mockito.ArgumentCaptor.forClass(String.class);
		org.mockito.Mockito.verify(aiChatClient).complete(anyString(), captor.capture());
		return captor.getValue();
	}

	@Test
	void analyze_firstRecord_sendsFirstRecordContextWithoutElapsedDays() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "첫 연습");
		stubAiResponse(BASE + FILLER_ACTION + "}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		assertThat(capturedUserPrompt()).contains("\"isFirstRecord\":true").contains("\"daysSincePreviousRecord\":null");
	}

	@Test
	void analyze_afterLongBreak_sendsElapsedDaysAcrossHobbies() {
		Long hobbyA = createHobby(1L);
		Long hobbyB = createHobby(1L);
		createPendingRecord(1L, hobbyA, LocalDate.of(2026, 10, 1), "이전 연습");
		ActivityRecord current = createPendingRecord(1L, hobbyB, LocalDate.of(2026, 10, 10), "다른 분야 연습");
		stubAiResponse(BASE + FILLER_ACTION + "}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		assertThat(capturedUserPrompt()).contains("\"isFirstRecord\":false").contains("\"daysSincePreviousRecord\":9");
	}

	@Test
	void analyze_elapsedDays_ignoresOtherUsersRecords() {
		Long hobbyId = createHobby(1L);
		Long otherHobby = createHobby(2L);
		createPendingRecord(2L, otherHobby, LocalDate.of(2026, 10, 9), "남의 기록");
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "내 첫 기록");
		stubAiResponse(BASE + FILLER_ACTION + "}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		assertThat(capturedUserPrompt()).contains("\"isFirstRecord\":true");
	}

	@Test
	void readJson_oldResultWithoutNextAction_deserializesWithNull() {
		StoredAnalysis stored = service(enabledProperties()).readJson("{\"title\":\"예전\",\"tags\":[],"
				+ "\"relatedRecordIds\":[],\"change\":null,\"promptVersion\":2,\"model\":\"m\"}");

		assertThat(stored.nextAction()).isNull();
	}

	/** 영어 문장·따옴표·물음표·알파벳이 든 기록에서도 nextAction이 버려지지 않는다(낱말 비교는 대소문자를 가리지 않는다). */
	@Test
	void analyze_englishContentWithQuotesAndQuestionMarks_keepsNextActionEvenInStrictMode() {
		Long hobbyId = hobbyRepository.save(new Hobby(1L, "영어 회화", "여행 영어 말하기")).getId();
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10),
				"여행 영어 문장 읽기: \"Where is the Station?\" / It's \"too far\", right?");
		stubAiResponse(BASE + "\"nextAction\":" + actionJson("station 문장을 천천히 소리 내어 두 번 읽어 봐요", "6",
				"Where is the Station 문장을 읽었다고 적었어요", String.valueOf(current.getId())) + "}");
		RecordAnalysisService service = service(enabledProperties());
		service.strictSpecificity = true;

		service.analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).doesNotContain("\"nextAction\":null").contains("station 문장을");
	}

	@Test
	void analyze_englishTextWithQuotesInNextAction_isParsedAndKept() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "연습");
		stubAiResponse(BASE + "\"nextAction\":{\"text\":\"\\\"Where is the station?\\\" 문장을 코드 전환처럼 천천히 읽어 봐요\","
				+ "\"minutes\":5,\"reason\":\"코드 전환이 느렸다고 적었어요\",\"evidenceRecordId\":" + current.getId() + "}}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiAnalysis()).doesNotContain("\"nextAction\":null");
	}

	private static String changeJson(String changeText, String support, long evidence) {
		String textPart = changeText == null ? "\"text\":null," : "\"text\":\"" + changeText + "\",";
		String supportPart = support == null ? "" : "\"support\":\"" + support + "\",";
		return "{\"title\":\"연습\",\"tags\":[],\"relatedRecordIds\":[],\"change\":{" + textPart + supportPart
				+ "\"evidenceRecordId\":" + evidence + "}," + FILLER_ACTION + "}";
	}

	private ActivityRecord analyzeWithChange(String changeText, String support, boolean withPrevious) {
		Long hobbyId = createHobby(1L);
		Long evidenceId = null;
		if (withPrevious) {
			ActivityRecord previous = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 1), "이전 연습");
			evidenceId = previous.getId();
		}
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "코드 전환 연습");
		long evidence = evidenceId != null ? evidenceId : current.getId();
		stubAiResponse(changeJson(changeText, support, evidence));
		service(enabledProperties()).analyze(current.getId(), 1L);
		return activityRecordRepository.findById(current.getId()).orElseThrow();
	}

	private StoredChange storedChangeOf(ActivityRecord record) {
		return service(enabledProperties()).readJson(record.getAiAnalysis()).change();
	}

	private RoadmapContextSource sourceWith(RoadmapContextSource.RoadmapContext context) {
		return new RoadmapContextSource() {
			@Override
			public RoadmapContext currentContext(Long userId, Long hobbyId) {
				return context;
			}

			@Override
			public RoadmapItemRef findPendingItem(Long userId, Long itemId) {
				return null;
			}
		};
	}

	private ActivityRecord analyzeWithRoadmap(RoadmapContextSource.RoadmapContext context, String suggestionJson) {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "Am 코드를 짚어 봤다");
		stubAiResponse("{\"title\":\"연습\",\"tags\":[],\"relatedRecordIds\":[],\"change\":null,"
				+ FILLER_ACTION + (suggestionJson == null ? "" : ",\"roadmapSuggestion\":" + suggestionJson) + "}");
		RecordAnalysisService service = service(enabledProperties());
		service.setRoadmapContextSource(sourceWith(context));
		service.analyze(current.getId(), 1L);
		return activityRecordRepository.findById(current.getId()).orElseThrow();
	}

	private static RoadmapContextSource.RoadmapContext twoItems() {
		return new RoadmapContextSource.RoadmapContext("Am 익히기", java.util.List.of(
				new RoadmapContextSource.RoadmapItemRef(11L, "Am 코드를 짚고 소리 확인하기", "Am 익히기"),
				new RoadmapContextSource.RoadmapItemRef(12L, "C에서 Am으로 열 번 바꿔 보기", "Am 익히기")));
	}

	@Test
	void roadmap_present_sendsCurrentStepAndPendingItems_andKeepsValidSuggestion() {
		ActivityRecord result = analyzeWithRoadmap(twoItems(), "{\"itemId\":11}");

		assertThat(capturedUserPrompt()).contains("\"roadmap\":{\"currentStep\":\"Am 익히기\"")
				.contains("\"id\":11").contains("\"id\":12");
		StoredAnalysis stored = service(enabledProperties()).readJson(result.getAiAnalysis());
		assertThat(stored.roadmapSuggestion().itemId()).isEqualTo(11L);
		assertThat(stored.roadmapSuggestion().answer()).isNull();
		// 항목 문장은 저장하지 않는다(보여 줄 때 로드맵에서 읽는다).
		assertThat(result.getAiAnalysis()).doesNotContain("Am 코드를 짚고 소리 확인하기");
	}

	@Test
	void roadmap_suggestionWithUnknownOrCheckedOrOtherUsersId_isDropped() {
		java.util.List<String> logs = captureLogs();

		// 입력으로 주지 않은 id(남의 항목·이미 체크한 항목·지어낸 id)는 모두 입력 목록에 없다.
		for (String suggestion : new String[] {"{\"itemId\":999}", "{\"itemId\":13}", "{\"itemId\":\"11\"}", "{}"}) {
			ActivityRecord result = analyzeWithRoadmap(twoItems(), suggestion);
			assertThat(service(enabledProperties()).readJson(result.getAiAnalysis()).roadmapSuggestion())
					.as(suggestion).isNull();
		}
		assertThat(logs).anyMatch(l -> l.contains("ROADMAP_SUGGESTION_DROPPED"));
	}

	@Test
	void roadmap_absent_keepsOldBehavior_andIgnoresSuggestion() {
		ActivityRecord result = analyzeWithRoadmap(null, "{\"itemId\":11}");

		assertThat(capturedUserPrompt()).doesNotContain("\"roadmap\"");
		assertThat(service(enabledProperties()).readJson(result.getAiAnalysis()).roadmapSuggestion()).isNull();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
	}

	@Test
	void roadmap_suggestionNull_isFine() {
		ActivityRecord result = analyzeWithRoadmap(twoItems(), "null");

		assertThat(service(enabledProperties()).readJson(result.getAiAnalysis()).roadmapSuggestion()).isNull();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
	}

	@Test
	void change_nullTextWithWarmSupport_isStoredAsSupportOnly() {
		ActivityRecord result = analyzeWithChange(null, "전환을 꾸준히 이어 치셨다니 좋은 시작이에요.", false);

		StoredChange change = storedChangeOf(result);
		assertThat(change.text()).isNull();
		assertThat(change.support()).isEqualTo("전환을 꾸준히 이어 치셨다니 좋은 시작이에요.");
	}

	@Test
	void analyze_dailyLimitReached_marksFailedWithLimitReason_andOldFailedRowsHaveNone() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "첫 연습");
		AiProperties properties = enabledProperties();
		properties.setAnalysisUserDailyLimit(0);
		RecordAnalysisService service = service(properties);

		service.analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.FAILED);
		assertThat(service.failReasonOf(result.getAiAnalysis())).isEqualTo("LIMIT");
		// MySQL JSON 컬럼은 공백을 넣어 돌려주므로 그 모양도 읽혀야 하고, 예전 FAILED 행(null)은 이유가 없다.
		assertThat(service.failReasonOf("{\"failReason\": \"LIMIT\"}")).isEqualTo("LIMIT");
		assertThat(service.failReasonOf(null)).isNull();
		assertThat(service.failReasonOf("not json")).isNull();
	}

	@Test
	void analyze_providerDown_marksFailedWithProviderDownReason() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "첫 연습");
		given(aiChatClient.complete(anyString(), anyString())).willThrow(new com.growit.ai.client.AiClientException(
				com.growit.ai.client.AiClientException.Type.PROVIDER_DOWN, "x", "http_401"));
		RecordAnalysisService service = service(enabledProperties());

		service.analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.FAILED);
		assertThat(service.failReasonOf(result.getAiAnalysis())).isEqualTo("PROVIDER_DOWN");
	}

	@Test
	void analyze_otherFailure_hasNoLimitReason() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "첫 연습");
		stubAiResponse("not json");
		RecordAnalysisService service = service(enabledProperties());

		service.analyze(current.getId(), 1L);

		ActivityRecord result = activityRecordRepository.findById(current.getId()).orElseThrow();
		assertThat(result.getAiStatus()).isEqualTo(AiStatus.FAILED);
		assertThat(service.failReasonOf(result.getAiAnalysis())).isNull();
	}

	@Test
	void change_everyReportStylePhrase_isRejected() {
		for (String phrase : RecordAnalysisService.REPORT_STYLE_PHRASES) {
			StoredChange change = storedChangeOf(analyzeWithChange("전환을 이어 쳤어요. " + phrase, "전환 열번 멋져요", true));
			assertThat(change.text()).as(phrase).isNull();
		}
	}

	@Test
	void change_promptVersionIsThirtyAndOldSingleSentenceResultsStillRead() {
		ActivityRecord result = analyzeWithChange("전환을 이어 쳤어요.", "이어 간 게 멋져요.", true);
		assertThat(result.getAiAnalysis()).contains("\"promptVersion\":32");

		StoredAnalysis old = service(enabledProperties()).readJson("{\"title\":\"예전\",\"tags\":[],"
				+ "\"relatedRecordIds\":[],\"change\":{\"text\":\"지난번엔 끊겼는데 오늘은 이어 쳤어요\",\"evidenceRecordId\":1},"
				+ "\"promptVersion\":2,\"model\":\"m\"}");
		assertThat(old.change().text()).isEqualTo("지난번엔 끊겼는데 오늘은 이어 쳤어요");
		assertThat(old.change().support()).isNull();
	}

	@Test
	void analyze_sendsFeelingDirectionToAi() {
		Long hobbyId = createHobby(1L);
		ActivityRecord record = new ActivityRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "연습", 20, "손가락이 아팠다",
				Feeling.STUCK, false);
		record.markAnalysisPending(LocalDateTime.now());
		record = activityRecordRepository.save(record);
		stubAiResponse(BASE + FILLER_ACTION + "}");

		service(enabledProperties()).analyze(record.getId(), 1L);

		assertThat(capturedUserPrompt()).contains("\"feelingDirection\":\"HARD\"");
	}

	@Test
	void nextActionText_longEnglishQuoteAroundSixtyChars_isNowAccepted() {
		String text = "\\\"Excuse me, where is the nearest subway station?\\\" 문장을 코드 전환처럼 천천히 읽어 봐요";
		assertThat(text.length()).isBetween(55, 80);

		ActivityRecord result = analyzeWithNextAction(actionJson(text, "6", "코드 전환이 느렸다고 적었어요", "%ID%"));

		assertThat(result.getAiAnalysis()).doesNotContain("\"nextAction\":null");
	}

	@Test
	void nextActionText_overEightyChars_isDroppedAsLengthWithFieldAndLengthInLog() {
		java.util.List<String> logs = captureLogs();
		String text = "코드 전환" + "가".repeat(76);

		ActivityRecord result = analyzeWithNextAction(actionJson(text, "6", "코드 전환이 느렸어요", "%ID%"));

		assertThat(result.getAiAnalysis()).contains("\"nextAction\":null");
		assertThat(logs).anyMatch(line -> line.contains("reason=LENGTH") && line.contains("detail=text=81/80"));
	}

	@Test
	void nextActionText_exactlyEightyChars_isAccepted_andLongReasonLogsReasonField() {
		java.util.List<String> logs = captureLogs();
		String eighty = "코드 전환" + "가".repeat(75);
		assertThat(eighty.length()).isEqualTo(80);

		assertThat(analyzeWithNextAction(actionJson(eighty, "6", "코드 전환이 느렸어요", "%ID%")).getAiAnalysis())
				.doesNotContain("\"nextAction\":null");
		analyzeWithNextAction(actionJson("코드 전환을 쳐 봐요", "6", "코드 전환이 느렸어요" + "요".repeat(70), "%ID%"));

		assertThat(logs).anyMatch(line -> line.contains("NEXT_ACTION_TRIMMED") && line.contains("field=reason"));
	}

	// ---- T12: reason 한도 완화, change 누락 원인 로그 ----

	@Test
	void t12_reason41to70Chars_keepsNextActionAndReasonAsIs() {
		java.util.List<String> logs = captureLogs();
		String reason41 = "가".repeat(41);
		String reason70 = "나".repeat(70);

		ActivityRecord a = analyzeWithNextAction(actionJson("코드 전환을 쳐 봐요", "6", reason41, "%ID%"));
		ActivityRecord b = analyzeWithNextAction(actionJson("코드 전환을 쳐 봐요", "6", reason70, "%ID%"));

		assertThat(a.getAiAnalysis()).contains(reason41);
		assertThat(b.getAiAnalysis()).contains(reason70);
		assertThat(logs).noneMatch(l -> l.contains("NEXT_ACTION_DROPPED") || l.contains("field=reason"));
	}

	@Test
	void t12_reasonOver70Chars_trimsOnlyReasonAtBoundary() {
		java.util.List<String> logs = captureLogs();
		String reason = "코드 전환이 느렸다고 적어서 " + "다".repeat(70);

		ActivityRecord result = analyzeWithNextAction(actionJson("코드 전환을 쳐 봐요", "6", reason, "%ID%"));

		assertThat(result.getAiAnalysis()).contains("\"reason\":\"코드 전환이 느렸다고 적어서\"").doesNotContain("\"nextAction\":null");
		assertThat(logs).anyMatch(l -> l.contains("NEXT_ACTION_TRIMMED") && l.contains("field=reason"));
	}

	@Test
	void t12_reasonOver70CharsWithoutBoundary_emptiesReasonButKeepsCard() {
		ActivityRecord result = analyzeWithNextAction(actionJson("코드 전환을 쳐 봐요", "6", "가".repeat(71), "%ID%"));

		assertThat(result.getAiAnalysis()).contains("\"reason\":null").contains("코드 전환을 쳐 봐요");
	}

	@Test
	void t12_text81Chars_stillDropsWholeNextAction() {
		ActivityRecord result = analyzeWithNextAction(actionJson("코드 전환" + "가".repeat(76), "6", "코드 전환이 느렸어요", "%ID%"));

		assertThat(result.getAiAnalysis()).contains("\"nextAction\":null");
	}

	private static final String WARM_SUPPORT = "오늘도 한 줄 남기셨네요. 이어 가는 것만으로 충분해요.";

	private java.util.List<String> changeNullLogs(boolean withPrevious, String changeJson) {
		java.util.List<String> logs = captureLogs();
		Long hobbyId = createHobby(1L);
		if (withPrevious) {
			createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 5), "연습");
		}
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "연습");
		stubAiResponse("{\"title\":\"연습\",\"tags\":[],\"relatedRecordIds\":[],\"change\":"
				+ changeJson.replace("%ID%", String.valueOf(current.getId())) + "," + FILLER_ACTION + "}");
		service(enabledProperties()).analyze(current.getId(), 1L);
		return logs;
	}

	@Test
	void t12_changeNull_causeNoPreviousWhenFirstRecord() {
		assertThat(changeNullLogs(false, "null")).anyMatch(l -> l.startsWith("CHANGE_NULL recordId=") && l.contains("cause=NO_PREVIOUS"));
	}

	@Test
	void t12_changeNull_causeAiNullWhenPreviousExists() {
		assertThat(changeNullLogs(true, "null")).anyMatch(l -> l.startsWith("CHANGE_NULL recordId=") && l.contains("cause=AI_NULL"));
	}

	@Test
	void t12_changeNull_causeDroppedReasonWhenTextRejected() {
		String forbidden = "{\"text\":\"실력이 늘었어요\",\"support\":\"" + WARM_SUPPORT + "\",\"evidenceRecordId\":%ID%}";
		String badEvidence = "{\"text\":\"기록이 이어졌어요\",\"support\":\"" + WARM_SUPPORT + "\",\"evidenceRecordId\":999999}";

		assertThat(changeNullLogs(true, forbidden)).anyMatch(l -> l.startsWith("CHANGE_NULL recordId=") && l.contains("cause=DROPPED_FORBIDDEN"));
		assertThat(changeNullLogs(true, badEvidence)).anyMatch(l -> l.startsWith("CHANGE_NULL recordId=") && l.contains("cause=DROPPED_EVIDENCE"));
	}

	// ---- T7: 칭찬 강도(강함/부드러움), 강조어 금지, 과한 칭찬 재호출 ----

	/** 어려움이 없고 감정이 개운한 평범한 기록(이전 기록 없음)을 만들고, 주어진 응답을 차례로 돌려주게 한 뒤 분석한다. */
	private ActivityRecord analyzeOrdinary(String... supports) {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = new ActivityRecord(1L, hobbyId, LocalDate.of(2026, 10, 10),
				"아침에 20분 가볍게 뛰고 5분 걸었다. 숨이 편했고 어제보다 다리가 가벼웠다", 25, null, Feeling.RELIEVED, false);
		current.markAnalysisPending(LocalDateTime.now());
		current = activityRecordRepository.save(current);
		AiChatResponse[] responses = new AiChatResponse[supports.length];
		for (int i = 0; i < supports.length; i++) {
			responses[i] = new AiChatResponse(changeJson(null, supports[i], current.getId()), 10, "model");
		}
		org.mockito.BDDMockito.BDDMyOngoingStubbing<AiChatResponse> stub = given(aiChatClient.complete(anyString(), anyString()))
				.willReturn(responses[0]);
		for (int i = 1; i < responses.length; i++) {
			stub = stub.willReturn(responses[i]);
		}
		service(enabledProperties()).analyze(current.getId(), 1L);
		return activityRecordRepository.findById(current.getId()).orElseThrow();
	}

	@Test
	void t7_recordWithDifficulty_strongPraiseIsAccepted_withoutRetry() {
		java.util.List<String> logs = captureLogs();

		// 기본 테스트 기록에는 어려움("코드 전환이 느렸다")이 적혀 있어 강한 칭찬이 어울린다.
		ActivityRecord result = analyzeWithChange(null, "느렸던 전환을 이어 쳤다니 대단해요.", false);

		assertThat(storedChangeOf(result).support()).isEqualTo("느렸던 전환을 이어 쳤다니 대단해요.");
		assertThat(logs).noneMatch(l -> l.contains("SUPPORT_RETRY") || l.contains("SUPPORT_OVERPRAISE"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());
	}

	@Test
	void t7_hardFeelingWithoutDifficultyText_acceptsComfortSentence() {
		Long hobbyId = createHobby(1L);
		ActivityRecord current = new ActivityRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "스트레칭만 했다", 5, null,
				Feeling.STUCK, false);
		current.markAnalysisPending(LocalDateTime.now());
		current = activityRecordRepository.save(current);
		stubAiResponse(changeJson(null, "몸이 무거운 날에도 스트레칭을 하셨군요. 그 정도면 충분해요.", current.getId()));

		service(enabledProperties()).analyze(current.getId(), 1L);

		assertThat(storedChangeOf(activityRecordRepository.findById(current.getId()).orElseThrow()).support())
				.isEqualTo("몸이 무거운 날에도 스트레칭을 하셨군요. 그 정도면 충분해요.");
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());
	}

	private static String changeSupportCheck(String support) {
		return support;
	}

	@Test
	void t7_warmLists_areSplitAndUnioned() {
		assertThat(RecordAnalysisService.WARM_STRONG).containsExactly("멋져", "대단", "해내", "해냈", "자랑스러", "잘하셨", "잘했", "장해",
				"큰 걸음", "큰 진전", "박수");
		assertThat(RecordAnalysisService.WARM_SOFT).containsExactly("수고", "고생", "애쓰", "애썼", "괜찮", "충분", "응원", "다행", "좋았겠",
				"좋아 보", "편안했겠", "좋은 시작", "좋은 흐름", "이어 가");
		assertThat(RecordAnalysisService.WARM_PHRASES).containsAll(RecordAnalysisService.WARM_STRONG)
				.containsAll(RecordAnalysisService.WARM_SOFT).hasSize(RecordAnalysisService.WARM_STRONG.size()
						+ RecordAnalysisService.WARM_SOFT.size());
		assertThat(RecordAnalysisService.EMPHASIS_WORDS).containsExactly("정말", "너무", "진짜", "엄청", "굉장히");
	}

	// ---- T8: 성취형 판정·직접 인정 필수·기록에 없는 말 금지 ----

	private ActivityRecord pendingRecord(String content, String difficulty, Feeling feeling) {
		Long hobbyId = createHobby(1L);
		ActivityRecord record = new ActivityRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), content, 15, difficulty,
				feeling, false);
		record.markAnalysisPending(LocalDateTime.now());
		return activityRecordRepository.save(record);
	}

	/** 주어진 change JSON들을 차례로 돌려주게 하고 분석한다(마지막 응답은 반복). */
	private ActivityRecord analyzeRecord(ActivityRecord current, String... changeJsons) {
		AiChatResponse[] responses = new AiChatResponse[changeJsons.length];
		for (int i = 0; i < changeJsons.length; i++) {
			responses[i] = new AiChatResponse(changeJsons[i], 10, "model");
		}
		org.mockito.BDDMockito.BDDMyOngoingStubbing<AiChatResponse> stub = given(aiChatClient.complete(anyString(), anyString()))
				.willReturn(responses[0]);
		for (int i = 1; i < responses.length; i++) {
			stub = stub.willReturn(responses[i]);
		}
		service(enabledProperties()).analyze(current.getId(), 1L);
		return activityRecordRepository.findById(current.getId()).orElseThrow();
	}

	private ActivityRecord achievementRecord() {
		return pendingRecord("어제 막혔던 F 코드를 오늘은 10번 중 8번 깨끗하게 잡았다", "손가락이 아프다", Feeling.PROUD);
	}

	@Test
	void t8_achievementJudgement_difficultyWithGoodFeeling_orOvercomePhrase_butNeverWhenHard() {
		// (막힌 점이 있고 감정이 좋음)
		assertThat(RecordAnalysisService.isAchievement("F 코드를 쳤다", "손가락이 아프다", "GOOD")).isTrue();
		// 막힌 점만 있고 감정이 보통이면 성취형이 아니다.
		assertThat(RecordAnalysisService.isAchievement("F 코드를 쳤다", "손가락이 아프다", "NEUTRAL")).isFalse();
		assertThat(RecordAnalysisService.isAchievement("F 코드를 쳤다", null, "GOOD")).isFalse();
		assertThat(RecordAnalysisService.isAchievement("F 코드를 쳤다", "  ", "GOOD")).isFalse();
		// 본문의 극복 표현(감정 방향과 상관없이 힘듦만 아니면)
		for (String phrase : RecordAnalysisService.OVERCOME_PHRASES) {
			assertThat(RecordAnalysisService.isAchievement("오늘은 " + phrase + " F 코드를 잡았다", null, "NEUTRAL")).as(phrase).isTrue();
			// 감정 방향이 힘듦이면 극복 표현이 있어도, 막힌 점이 있어도 위로형을 유지한다.
			assertThat(RecordAnalysisService.isAchievement("오늘은 " + phrase + " F 코드를 잡았다", "손가락이 아프다", "HARD")).as(phrase)
					.isFalse();
		}
		assertThat(RecordAnalysisService.OVERCOME_PHRASES)
				.containsExactly("막혔던", "안 되던", "못 하던", "어렵던", "드디어", "처음으로", "마침내", "결국");
	}

	@Test
	void t8_achievementFlagIsSentToAi() {
		ActivityRecord record = achievementRecord();
		stubAiResponse(changeJson(null, "막혔던 부분을 잡아 해내셨군요.", record.getId()));
		service(enabledProperties()).analyze(record.getId(), 1L);
		assertThat(capturedUserPrompt()).contains("\"achievement\":true");
org.mockito.Mockito.clearInvocations(aiChatClient);

		ActivityRecord plain = pendingRecord("아침에 가볍게 뛰었다", null, Feeling.RELIEVED);
		stubAiResponse(changeJson(null, "다리가 가벼웠다니 다행이에요.", plain.getId()));
		service(enabledProperties()).analyze(plain.getId(), 1L);
		assertThat(capturedUserPrompt()).contains("\"achievement\":false");
	}

	@Test
	void t8_hardFeelingWithOvercomePhrase_staysComfortType_noRecognitionRequired() {
		ActivityRecord record = pendingRecord("드디어 마지막 곡까지 쳤지만 몸이 무거웠다", null, Feeling.STUCK);

		ActivityRecord result = analyzeRecord(record, changeJson(null, "몸이 무거운 날이었네요. 고생했어요.", record.getId()));

		assertThat(storedChangeOf(result).support()).isEqualTo("몸이 무거운 날이었네요. 고생했어요.");
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());
	}

	@Test
	void t8_overcomePhraseWithoutDifficulty_allowsStrongRecognition_notOverpraise() {
		java.util.List<String> logs = captureLogs();
		ActivityRecord record = pendingRecord("드디어 F 코드를 깨끗하게 잡았다", null, Feeling.NEUTRAL);

		ActivityRecord result = analyzeRecord(record, changeJson(null, "드디어 F 코드를 잡아 해내셨군요.", record.getId()));

		assertThat(storedChangeOf(result).support()).isEqualTo("드디어 F 코드를 잡아 해내셨군요.");
		assertThat(logs).noneMatch(l -> l.contains("SUPPORT_OVERPRAISE") || l.contains("SUPPORT_RETRY"));
	}

	// ---- T9: nextAction 부가 작업(메모·정리 등) 검사, 시점 접두 보정, 컨디션 소프트 로그 ----

	private static String metaAction(String text, int minutes) {
		return "{\"text\":\"" + text + "\",\"minutes\":" + minutes + ",\"reason\":\"기록에 적은 내용이에요\",\"evidenceRecordId\":%ID%}";
	}

	private static String metaBody(String supportJson, String actionJson) {
		return "{\"title\":\"연습\",\"tags\":[],\"relatedRecordIds\":[],\"change\":" + supportJson
				+ ",\"nextAction\":" + actionJson + "}";
	}

	/** 분야·기록을 직접 정하고, 주어진 응답 본문을 차례로 돌려주게 해 분석한다. %ID%는 기록 id로 바뀐다. */
	private ActivityRecord analyzeSequence(String hobbyName, String goal, String content, String difficulty,
			Feeling feeling, String... bodies) {
		Long hobbyId = hobbyRepository.save(new Hobby(1L, hobbyName, goal)).getId();
		ActivityRecord current = new ActivityRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), content, 20, difficulty, feeling,
				false);
		current.markAnalysisPending(LocalDateTime.now());
		current = activityRecordRepository.save(current);
		String id = String.valueOf(current.getId());
		org.mockito.BDDMockito.BDDMyOngoingStubbing<AiChatResponse> stub = given(aiChatClient.complete(anyString(), anyString()))
				.willReturn(new AiChatResponse(bodies[0].replace("%ID%", id), 10, "model"));
		for (int i = 1; i < bodies.length; i++) {
			stub = stub.willReturn(new AiChatResponse(bodies[i].replace("%ID%", id), 10, "model"));
		}
		service(enabledProperties()).analyze(current.getId(), 1L);
		return activityRecordRepository.findById(current.getId()).orElseThrow();
	}

	private static final String NO_CHANGE = "null";

	@Test
	void t9_metaNextAction_retriesOnce_andAcceptsCorrectedAction() {
		java.util.List<String> logs = captureLogs();

		ActivityRecord result = analyzeSequence("독서", "매일 읽기", "피곤해서 3쪽만 읽었다", "졸렸다", Feeling.STUCK,
				metaBody(NO_CHANGE, metaAction("그 3쪽 내용을 한 문장으로 메모해 봐요", 5)),
				metaBody(NO_CHANGE, metaAction("잠들기 전 5분만 책을 펼쳐 읽어 봐요", 5)));

		assertThat(result.getAiAnalysis()).contains("잠들기 전 5분만 책을 펼쳐 읽어 봐요").doesNotContain("메모");
		assertThat(logs).anyMatch(l -> l.contains("SUPPORT_RETRY") && l.contains("부가 작업 낱말: 메모"));
		assertThat(logs).noneMatch(l -> l.contains("NEXT_ACTION_DROPPED"));
		org.mockito.ArgumentCaptor<String> system = org.mockito.ArgumentCaptor.forClass(String.class);
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(system.capture(), anyString());
		assertThat(system.getAllValues().get(1)).contains("[교정 지시]", "nextAction", RecordAnalysisService.NEXT_ACTION_META_CORRECTION,
				"메모");
	}

	@Test
	void t9_metaNextActionAfterRetry_dropsOnlyNextAction_keepsChange_andLogsWithoutUserText() {
		java.util.List<String> logs = captureLogs();
		String change = "{\"text\":null,\"support\":\"피곤한 날에도 책을 펼쳤어요. 오늘은 이걸로 충분해요.\",\"evidenceRecordId\":%ID%}";

		ActivityRecord result = analyzeSequence("독서", "매일 읽기", "피곤해서 3쪽만 읽었다", "졸렸다", Feeling.STUCK,
				metaBody(change, metaAction("그 3쪽 내용을 한 문장으로 메모해 봐요", 5)),
				metaBody(change, metaAction("읽은 부분을 간단히 정리해 봐요", 5)));

		assertThat(result.getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(result.getAiAnalysis()).contains("\"nextAction\":null").contains("오늘은 이걸로 충분해요");
		assertThat(logs).anyMatch(l -> l.startsWith("NEXT_ACTION_DROPPED recordId=") && l.contains("reason=META")
				&& l.contains("matched=정리") && !l.contains("책"));
		assertThat(logs).noneMatch(l -> l.contains("SUPPORT_FALLBACK"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
	}

	@Test
	void t9_everyMetaWord_isRejected() {
		for (String word : RecordAnalysisService.NEXT_ACTION_META_WORDS) {
			ActivityRecord result = analyzeSequence("러닝", "5km 완주", "5km를 뛰었다", "숨이 찼다", Feeling.NEUTRAL,
					metaBody(NO_CHANGE, metaAction("5km를 뛰고 나서 " + word + " 해 봐요", 6)),
					metaBody(NO_CHANGE, metaAction("5km를 뛰고 나서 " + word + " 해 봐요", 6)));
			assertThat(result.getAiAnalysis()).as(word).contains("\"nextAction\":null");
		}
	}

	@Test
	void t9_metaWordAllowed_whenHobbyIsThatActivity_orRecordAlreadyHasIt() {
		// 분야 자체가 일기 쓰기
		ActivityRecord diary = analyzeSequence("일기 쓰기", "매일 한 줄", "오늘은 두 줄 썼다", "무슨 말을 쓸지 몰랐다", Feeling.NEUTRAL,
				metaBody(NO_CHANGE, metaAction("가장 쉬운 일기 한 줄만 써 봐요", 5)));
		assertThat(diary.getAiAnalysis()).contains("가장 쉬운 일기 한 줄만 써 봐요");
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());

		// 기록 본문에 이미 있는 행동
		ActivityRecord memo = analyzeSequence("영어", "회화", "단어를 메모해 두고 읽었다", "발음이 어려웠다", Feeling.NEUTRAL,
				metaBody(NO_CHANGE, metaAction("메모한 단어 세 개만 소리 내어 읽어 봐요", 5)));
		assertThat(memo.getAiAnalysis()).contains("메모한 단어 세 개만");
	}

	@Test
	void t9_degreeWordJeogeodo_isNotMeta() {
		ActivityRecord result = analyzeSequence("러닝", "5km 완주", "5km를 뛰었다", "숨이 찼다", Feeling.NEUTRAL,
				metaBody(NO_CHANGE, metaAction("적어도 5분은 5km 코스를 천천히 뛰어 봐요", 5)));
		assertThat(result.getAiAnalysis()).contains("5km 코스를 천천히");
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());
	}

	@Test
	void t9_timePrefix_isTrimmed_notDropped() {
		for (String prefix : new String[] {"내일은 ", "오늘은 ", "이번 주에는 ", "다음 주에는 ", "이번에는 "}) {
			java.util.List<String> logs = captureLogs();
			ActivityRecord result = analyzeSequence("러닝", "5km 완주", "5km를 뛰었다", "숨이 찼다", Feeling.NEUTRAL,
					metaBody(NO_CHANGE, metaAction(prefix + "5km 코스를 천천히 뛰어 봐요", 7)));
			assertThat(result.getAiAnalysis()).as(prefix).contains("\"text\":\"5km 코스를 천천히 뛰어 봐요\"");
			assertThat(logs).as(prefix).anyMatch(l -> l.startsWith("NEXT_ACTION_TRIMMED recordId="));
			assertThat(logs).as(prefix).noneMatch(l -> l.contains("5km"));
		}
		// 접두가 아닌 낱말("오늘의")은 그대로 둔다.
		ActivityRecord keep = analyzeSequence("러닝", "5km 완주", "5km를 뛰었다", "숨이 찼다", Feeling.NEUTRAL,
				metaBody(NO_CHANGE, metaAction("오늘의 5km 코스를 천천히 뛰어 봐요", 7)));
		assertThat(keep.getAiAnalysis()).contains("오늘의 5km 코스를");
	}

	@Test
	void t9_lowConditionWithLongMinutes_logsSoftLoad_butDoesNotRetry() {
		java.util.List<String> logs = captureLogs();

		ActivityRecord tired = analyzeSequence("독서", "매일 읽기", "3쪽 읽었다", "졸렸다", Feeling.NEUTRAL,
				metaBody(NO_CHANGE, metaAction("책 3쪽을 소리 내어 천천히 읽어 봐요", 8)));
		assertThat(tired.getAiAnalysis()).contains("책 3쪽을 소리 내어");
		assertThat(logs).anyMatch(l -> l.startsWith("NEXT_ACTION_SOFT recordId=") && l.contains("reason=LOAD"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());

		java.util.List<String> hardLogs = captureLogs();
		analyzeSequence("독서", "매일 읽기", "3쪽 읽었다", "분량이 많았다", Feeling.STUCK,
				metaBody(NO_CHANGE, metaAction("책 3쪽을 소리 내어 천천히 읽어 봐요", 10)));
		assertThat(hardLogs).anyMatch(l -> l.contains("reason=LOAD"));
	}

	@Test
	void t9_lowCondition_withFiveMinutes_orNormalCondition_logsNothing() {
		java.util.List<String> logs = captureLogs();

		analyzeSequence("독서", "매일 읽기", "3쪽 읽었다", "졸렸다", Feeling.NEUTRAL,
				metaBody(NO_CHANGE, metaAction("책 3쪽을 소리 내어 천천히 읽어 봐요", 5)));
		analyzeSequence("독서", "매일 읽기", "30쪽 읽었다", "집중이 흐려졌다", Feeling.NEUTRAL,
				metaBody(NO_CHANGE, metaAction("책 30쪽 중 첫 10쪽만 소리 내어 읽어 봐요", 9)));

		assertThat(logs).noneMatch(l -> l.contains("reason=LOAD"));
	}

	@Test
	void t9_metaAndTimeWordLists_arePinned() {
		assertThat(RecordAnalysisService.NEXT_ACTION_META_WORDS).containsExactly("메모", "정리", "요약", "복습", "기록해", "적어",
				"노트", "일기", "계획", "다짐", "사진", "녹음", "영상");
		assertThat(RecordAnalysisService.NEXT_ACTION_TIME_PREFIXES).containsExactly("내일", "오늘", "이번 주", "다음 주", "이번에는",
				"이번엔", "다음에는");
	}

	// ---- T10: 말투(네요 반복·구호체·숫자 반복) 검사, 어간 확장, 새 대체 문장 ----

	/** 성취형 기록(막힌 점 있음, 감정 뿌듯함)을 만들고 응답을 차례로 돌려주게 해 분석한다. */
	private ActivityRecord analyzeAchievementSeq(String... changeJsons) {
		ActivityRecord record = achievementRecord();
		String[] bodies = new String[changeJsons.length];
		for (int i = 0; i < changeJsons.length; i++) {
			bodies[i] = changeJsons[i].replace("%ID%", String.valueOf(record.getId()));
		}
		return analyzeRecord(record, bodies);
	}

	private static String cj(String text, String support) {
		return changeJson(text, support, 0L).replace("\"evidenceRecordId\":0", "\"evidenceRecordId\":%ID%");
	}

	@Test
	void t10_styleViolationRules_areDetected() {
		// NERYO: 네요로 끝나는 문장이 합쳐 2개 이상
		assertThat(RecordAnalysisService.styleViolation("오늘은 잡았네요.", "충분히 쉬었네요.")).isEqualTo("NERYO");
		assertThat(RecordAnalysisService.styleViolation(null, "연습했네요. 이어 가셨군요.")).isNull();
		// COMMA: 인정 단어 쉼표 나열, 인정 단어만 있는 짧은 단독 문장
		assertThat(RecordAnalysisService.styleViolation(null, "해냈네요, 멋져요.")).isEqualTo("COMMA");
		assertThat(RecordAnalysisService.styleViolation(null, "코드를 잡으셨어요. 멋져요.")).isEqualTo("COMMA");
		assertThat(RecordAnalysisService.styleViolation(null, "대단해요.")).isEqualTo("COMMA");
		assertThat(RecordAnalysisService.styleViolation(null, "17번이나 깨끗하게 해내셨군요.")).isNull();
		// REPEAT: change와 support에 같은 숫자(두 자리 이하·한글 수사)
		assertThat(RecordAnalysisService.styleViolation("17번 성공했어요.", "17번 깨끗하게 이어 가셨군요.")).isEqualTo("REPEAT");
		assertThat(RecordAnalysisService.styleViolation("열 번 쳤어요.", "열 번 이어 가셨군요.")).isEqualTo("REPEAT");
		assertThat(RecordAnalysisService.styleViolation("20번 중 17번 쳤어요.", "5분이 힘들었어도 이어 가셨군요.")).isNull();
		assertThat(RecordAnalysisService.styleViolation(null, "17번 성공했어요. 17번 깨끗했어요.")).isNull();
	}

	@Test
	void t10_stemExpansion_letsVariantEndingsPassTheRequiredChecks() {
		// 강한 인정 어간: 변형 어미도 성취형 필수 검사를 통과한다.
		for (String support : new String[] {"막혔던 코드를 해내셨군요.", "막혔던 코드를 잡으셨다니 대단해요.", "막혔던 코드를 잡으셨으니 박수를 보내요.",
				"막혔던 코드를 잡다니 멋져요.", "막혔던 코드를 잡으셨으니 잘하셨어요.", "막혔던 코드를 해냈어요."}) {
			ActivityRecord result = analyzeAchievementSeq(cj(null, support));
			assertThat(storedChangeOf(result).support()).as(support).isEqualTo(support);
		}
		// 부드러움 어간: "고생하셨어요", "애쓰셨어요" 등도 따뜻한 표현으로 본다.
		for (String soft : new String[] {"애쓰셨어요", "수고하셨어요", "응원해요", "다행이에요", "충분해요"}) {
			String support = "오늘도 가볍게 뛰셨군요. " + soft + ".";
			assertThat(storedChangeOf(analyzeOrdinary(support)).support()).as(soft).isEqualTo(support);
		}
		// 강조어 "참"은 독립한 낱말일 때만 막는다("참여"는 괜찮다).
		assertThat(storedChangeOf(analyzeOrdinary("아침에 참여하셨군요. 다행이에요.")).support()).isEqualTo("아침에 참여하셨군요. 다행이에요.");
		// 강조어는 소프트(T14): 그대로 저장된다.
		assertThat(storedChangeOf(analyzeOrdinary("참 가볍게 뛰어 다행이에요.")).support()).isEqualTo("참 가볍게 뛰어 다행이에요.");
	}

	// ---- T11: 성취형 직접 인정, 위로형 톤, nextAction 병합·누락 로그 ----

	private static String chg(String support) {
		return "{\"text\":null,\"support\":\"" + support + "\",\"evidenceRecordId\":%ID%}";
	}

	@Test
	void t11_retryResponseWithInvalidNextAction_alsoKeepsFirstNextAction() {
		ActivityRecord result = analyzeSequence("수영", "자유형 50m", "자유형 50m를 쉬지 않고 한 번 갔다", "숨 쉬는 타이밍", Feeling.STUCK,
				metaBody(chg("자유형을 쉬지 않고 가셨다니 멋져요."), metaAction("숨 쉬는 타이밍을 세며 25m만 천천히 가 봐요", 7)),
				metaBody(chg("숨 쉬는 타이밍이 어려운 날에도 가셨군요. 이만큼도 충분해요."), metaAction("메모해 봐요", 30)));

		assertThat(result.getAiAnalysis()).contains("숨 쉬는 타이밍을 세며 25m만 천천히 가 봐요");
	}

	@Test
	void t11_metaRetry_usesTheRetryNextAction_andRetryPromptKeepsOtherFieldsInstruction() {
		ActivityRecord result = analyzeSequence("독서", "매일 읽기", "피곤해서 5쪽만 읽었다", "졸렸다", Feeling.STUCK,
				metaBody(chg("졸린 날에 5쪽을 읽으셨군요. 이런 날은 그 정도면 충분해요."), metaAction("그 5쪽을 메모해 봐요", 5)),
				metaBody(chg("졸린 날에 5쪽을 읽으셨군요. 이런 날은 그 정도면 충분해요."), metaAction("잠들기 전 5분만 책을 펼쳐 읽어 봐요", 5)));

		assertThat(result.getAiAnalysis()).contains("잠들기 전 5분만 책을 펼쳐 읽어 봐요").doesNotContain("메모");
		org.mockito.ArgumentCaptor<String> system = org.mockito.ArgumentCaptor.forClass(String.class);
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(system.capture(), anyString());
		assertThat(system.getAllValues().get(1)).contains("다른 필드는 그대로 두고", "전체 JSON 형식을 유지해요");
	}

	@Test
	void t11_metaRetryThatLosesNextAction_logsRetryLost() {
		java.util.List<String> logs = captureLogs();
		String change = chg("졸린 날에 5쪽을 읽으셨군요. 이런 날은 그 정도면 충분해요.");

		ActivityRecord result = analyzeSequence("독서", "매일 읽기", "피곤해서 5쪽만 읽었다", "졸렸다", Feeling.STUCK,
				metaBody(change, metaAction("그 5쪽을 메모해 봐요", 5)), metaBody(change, "null"));

		assertThat(result.getAiAnalysis()).contains("\"nextAction\":null");
		assertThat(logs).anyMatch(l -> l.startsWith("NEXT_ACTION_MISSING recordId=") && l.contains("cause=RETRY_LOST"));
	}

	@Test
	void t11_nextActionMissingCause_isLogged() {
		java.util.List<String> logs = captureLogs();
		String change = chg("졸린 날에 5쪽을 읽으셨군요. 이런 날은 그 정도면 충분해요.");

		analyzeSequence("독서", "매일 읽기", "피곤해서 5쪽만 읽었다", "졸렸다", Feeling.STUCK, metaBody(change, "null"));
		assertThat(logs).anyMatch(l -> l.contains("NEXT_ACTION_MISSING") && l.contains("cause=FIRST_MISSING"));

		analyzeSequence("독서", "매일 읽기", "피곤해서 5쪽만 읽었다", "졸렸다", Feeling.STUCK,
				metaBody(change, metaAction("잠들기 전 책을 읽어 봐요", 30)));
		assertThat(logs).anyMatch(l -> l.contains("NEXT_ACTION_MISSING") && l.contains("cause=DROPPED_RANGE"));

		analyzeSequence("독서", "매일 읽기", "피곤해서 5쪽만 읽었다", "졸렸다", Feeling.STUCK,
				metaBody(change, metaAction("그 5쪽을 메모해 봐요", 5)), metaBody(change, metaAction("그 5쪽을 정리해 봐요", 5)));
		assertThat(logs).anyMatch(l -> l.contains("NEXT_ACTION_MISSING") && l.contains("cause=DROPPED_META"));
		assertThat(logs).noneMatch(l -> l.startsWith("NEXT_ACTION_MISSING") && l.contains("5쪽"));
	}

	private ActivityRecord splitRecord(String difficulty, String improvement, Feeling feeling) {
		ActivityRecord record = pendingRecord("F 코드를 쳤다", difficulty, feeling);
		record.setImprovement(improvement);
		record.setNotesSplit(true);
		return activityRecordRepository.save(record);
	}

	@Test
	void nt_splitRecord_sendsDifficultyAndImprovementSeparately_withoutNote() {
		ActivityRecord current = splitRecord("새끼손가락이 늦게 올라가요", "속도 60에서 끊기지 않았어요", Feeling.NEUTRAL);
		stubAiResponse(BASE + FILLER_ACTION + "}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		assertThat(capturedUserPrompt())
				.contains("\"difficulty\":\"새끼손가락이 늦게 올라가요\"")
				.contains("\"improvement\":\"속도 60에서 끊기지 않았어요\"")
				.doesNotContain("\"note\"");
	}

	@Test
	void nt_legacyRecord_sendsSingleNoteOnly() {
		ActivityRecord current = pendingRecord("F 코드를 쳤다", "예전 한 칸 메모", Feeling.NEUTRAL);
		stubAiResponse(BASE + FILLER_ACTION + "}");

		service(enabledProperties()).analyze(current.getId(), 1L);

		assertThat(capturedUserPrompt()).contains("\"note\":\"예전 한 칸 메모\"")
				.doesNotContain("\"improvement\"")
				.doesNotContain("\"difficulty\":\"예전");
	}

	@Test
	void nt_achievementJudgement_improvementOrOvercome_butNotDifficultyAloneOrHard() {
		// 나아진 점이 있으면 감정이 좋음·보통이어도 성취형, 힘듦이면 아니다.
		assertThat(RecordAnalysisService.isAchievement("F 코드를 쳤다", "속도 60에서 끊기지 않았어요", null, "GOOD")).isTrue();
		assertThat(RecordAnalysisService.isAchievement("F 코드를 쳤다", "속도 60에서 끊기지 않았어요", null, "NEUTRAL")).isTrue();
		assertThat(RecordAnalysisService.isAchievement("F 코드를 쳤다", "속도 60에서 끊기지 않았어요", null, "HARD")).isFalse();
		// 막힌 점만 있는 두 칸 기록(improvement 없음, note 없음)은 감정이 좋아도 성취형이 아니다.
		assertThat(RecordAnalysisService.isAchievement("F 코드를 쳤다", null, null, "GOOD")).isFalse();
		assertThat(RecordAnalysisService.isAchievement("F 코드를 쳤다", "  ", null, "GOOD")).isFalse();
		// 본문 극복 표현(힘듦이 아닐 때)
		String phrase = RecordAnalysisService.OVERCOME_PHRASES.get(0);
		assertThat(RecordAnalysisService.isAchievement("오늘은 " + phrase + " 쳤다", null, null, "NEUTRAL")).isTrue();
		assertThat(RecordAnalysisService.isAchievement("오늘은 " + phrase + " 쳤다", null, null, "HARD")).isFalse();
		// 옛 한 칸 메모는 기존 규칙 그대로(메모 + 감정 좋음 = 성취형)
		assertThat(RecordAnalysisService.isAchievement("F 코드를 쳤다", null, "손가락이 아프다", "GOOD")).isTrue();
		assertThat(RecordAnalysisService.isAchievement("F 코드를 쳤다", null, "손가락이 아프다", "NEUTRAL")).isFalse();
	}

	@Test
	void nt_traits_splitUsesImprovement_legacyUsesNote() {
		ActivityRecord split = splitRecord("느려요", "끊기지 않았어요", Feeling.NEUTRAL);
		ActivityRecord splitDifficultyOnly = splitRecord("느려요", null, Feeling.PROUD);
		ActivityRecord legacy = pendingRecord("F 코드를 쳤다", "손가락이 아프다", Feeling.PROUD);

		assertThat(RecordTraits.isAchievement(split)).isTrue();
		assertThat(RecordTraits.isAchievement(splitDifficultyOnly)).isFalse();
		assertThat(RecordTraits.isAchievement(legacy)).isTrue();
	}

	private static final String SWITCH_TEXT = "C→Am 전환에서 Dm→G7로 대상이 바뀌었군요.";
	private static final String SWITCH_SUPPORT = "F 코드를 깨끗하게 잡아내서 대단해요.";
	private static final String CRITERION_TEXT = "이어 치는 횟수가 15번에서 20번으로 많아졌어요.";

	@Test
	void t13_targetSwitchSentences_areDetected_criterionComparisonIsNot() {
		assertThat(RecordAnalysisService.TARGET_SWITCH.matcher(SWITCH_TEXT).find()).isTrue();
		assertThat(RecordAnalysisService.TARGET_SWITCH.matcher("C→Am 전환에서 Dm→G7로 대상이 바뀌었군요. 박자가 안 밀렸다니 20번을 이어 가셨다니 대단해요.").find()).isTrue();
		assertThat(RecordAnalysisService.TARGET_SWITCH.matcher("이번에는 Dm→G7을 하셨군요.").find()).isTrue();
		assertThat(RecordAnalysisService.TARGET_SWITCH.matcher("곡이 바뀌었어요.").find()).isTrue();
		assertThat(RecordAnalysisService.TARGET_SWITCH.matcher("코드에서 곡으로 옮겨 갔어요.").find()).isTrue();
		assertThat(RecordAnalysisService.TARGET_SWITCH.matcher(CRITERION_TEXT).find()).isFalse();
		assertThat(RecordAnalysisService.TARGET_SWITCH.matcher("30분이던 달리기가 오늘은 40분까지 이어졌군요.").find()).isFalse();
	}

	@Test
	void t13_targetSwitch_stillViolatingAfterRetry_dropsOnlyChangeAndKeepsSupport() {
		java.util.List<String> logs = captureLogs();

		ActivityRecord result = analyzeAchievementSeq(cj(SWITCH_TEXT, SWITCH_SUPPORT),
				cj("이번에는 Dm→G7을 하셨군요.", SWITCH_SUPPORT));

		assertThat(storedChangeOf(result).text()).isNull();
		assertThat(storedChangeOf(result).support()).isEqualTo(SWITCH_SUPPORT);
		assertThat(logs).anyMatch(l -> l.startsWith("CHANGE_DROPPED recordId=") && l.contains("reason=TARGET_SWITCH"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
	}

	@Test
	void t13_changeNull_savesSupportOnly() {
		ActivityRecord result = analyzeAchievementSeq(cj(null, SWITCH_SUPPORT));

		assertThat(storedChangeOf(result).text()).isNull();
		assertThat(storedChangeOf(result).support()).isEqualTo(SWITCH_SUPPORT);
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());
	}


	// ---- T14: 카드 종류(COMPARE·STRENGTH·COMFORT·NONE), 하드/소프트 규칙, 재진술·비교 유효 조건 ----

	private static String cjp(String text, String support) {
		return changeJson(text, support, 0L).replace("\"evidenceRecordId\":0", "\"evidenceRecordId\":%PREV%");
	}

	private static final String NO_CARD = BASE + FILLER_ACTION + "}";

	/** 이전 기록(previousContent가 null이면 없음)과 이번 기록을 만들고, bodies의 %ID%·%PREV%를 채워 순서대로 AI 응답으로 쓴다. */
	private ActivityRecord t14Analyze(Feeling feeling, String content, String difficulty, String improvement,
			String previousContent, String... bodies) {
		Long hobbyId = createHobby(1L);
		ActivityRecord previous = null;
		if (previousContent != null) {
			previous = new ActivityRecord(1L, hobbyId, LocalDate.of(2026, 10, 1), previousContent, 20, null, Feeling.NEUTRAL, false);
			previous.markAnalysisPending(LocalDateTime.now());
			previous = activityRecordRepository.save(previous);
		}
		ActivityRecord current = new ActivityRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), content, 20, difficulty, feeling, false);
		if (improvement != null) {
			current.setImprovement(improvement);
		}
		if (improvement != null || difficulty != null) {
			current.setNotesSplit(true);
		}
		current.markAnalysisPending(LocalDateTime.now());
		current = activityRecordRepository.save(current);
		String[] filled = new String[bodies.length];
		for (int i = 0; i < bodies.length; i++) {
			filled[i] = bodies[i].replace("%ID%", String.valueOf(current.getId()))
					.replace("%PREV%", String.valueOf(previous != null ? previous.getId() : current.getId()));
		}
		return analyzeRecord(current, filled);
	}

	private static final String CASE1 = "C→Am 전환을 15번 중 12번 깨끗하게 쳤다";
	private static final String CASE2 = "Dm→G7 전환을 속도 60으로 20번 중 18번 깨끗하게 쳤다";

	@Test
	void t14_case2_changeWithoutComparison_isDropped_andStrengthRemains() {
		java.util.List<String> logs = captureLogs();

		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, CASE2, "새끼손가락이 늦는다", "박자가 안 밀렸다", "C→Am 전환을 쳤다",
				cjp("20번 중 18번 깨끗하게 치셨군요.", "성공 횟수까지 함께 적어 둬서 다음에 전환을 비교하기 쉬워졌어요."));

		StoredChange change = storedChangeOf(result);
		assertThat(change.text()).isNull();
		assertThat(change.cardKind()).isEqualTo("COMFORT");
		assertThat(change.support()).isEqualTo("성공 횟수까지 함께 적어 둬서 다음에 전환을 비교하기 쉬워졌어요.");
		assertThat(logs).anyMatch(l -> l.contains("CHANGE_DROPPED") && l.contains("reason=NO_COMPARISON"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());
	}

	@Test
	void t14_validComparison_isCompareCard_withSupportBelow() {
		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, "Dm→G7을 20번 쳤다", null, "박자가 안 밀렸다", "C→Am 전환을 15번 중 12번 깨끗하게 쳤다",
				cjp("이어 치는 횟수가 15번에서 20번으로 많아졌어요.",
						"손가락이 바빴을 텐데 박자를 지켜 낸 점이 대단해요."));

		StoredChange change = storedChangeOf(result);
		assertThat(change.cardKind()).isEqualTo("COMPARE");
		assertThat(change.text()).startsWith("이어 치는 횟수가");
		assertThat(change.support()).isEqualTo("손가락이 바빴을 텐데 박자를 지켜 낸 점이 대단해요.");
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());
	}

	@Test
	void t14_changeWithoutPreviousRecord_isNeverCompare() {
		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj("지난번보다 12번 늘었군요.", "어디가 늦는지 콕 짚어 둔 게 다음 연습의 단서가 돼요."));

		StoredChange change = storedChangeOf(result);
		assertThat(change.text()).isNull();
		assertThat(change.cardKind()).isEqualTo("COMFORT");
	}

	@Test
	void t14_comparisonRules_requireMarkerAndBothValues() {
		AnalysisRecordInput current = new AnalysisRecordInput("d", "Dm→G7을 20번 쳤다", null, "f", 5, 1L, "NEUTRAL", false);
		String history = "C→Am 전환을 15번 중 12번 깨끗하게 쳤다";
		assertThat(RecordAnalysisService.hasValidComparison("지난번엔 15번 중 12번 깨끗하게 쳤는데, 이번엔 20번을 이어 치셨군요.", current, history)).isTrue();
		// 비교 표지가 없다
		assertThat(RecordAnalysisService.hasValidComparison("15번 중 12번 깨끗하게 쳤고 20번을 쳤군요.", current, history)).isFalse();
		// 이번 값만 있다
		assertThat(RecordAnalysisService.hasValidComparison("지난번보다 20번을 쳤군요.", current, history)).isFalse();
		// 이전 기록이 없다
		assertThat(RecordAnalysisService.hasValidComparison("지난번엔 15번이었는데 이번엔 20번이에요.", current, "")).isFalse();
	}

	@Test
	void t14_unknownNumberInSupport_isHard_retriesOnce() {
		java.util.List<String> logs = captureLogs();

		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "30번이나 이어 간 선택이 단서가 돼요."), cj(null, "어디가 늦는지 콕 짚어 둔 게 다음 연습의 단서가 돼요."));

		assertThat(storedChangeOf(result).support()).isEqualTo("어디가 늦는지 콕 짚어 둔 게 다음 연습의 단서가 돼요.");
		assertThat(logs).anyMatch(l -> l.contains("CHANGE_DROPPED") && l.contains("field=support") && l.contains("reason=NUMBER"));
		assertThat(RecordAnalysisService.unknownNumber("15번 중 12번", CASE1, null)).isNull();
		assertThat(RecordAnalysisService.unknownNumber("3번 늘었어요", CASE1, null)).isNull();
		assertThat(RecordAnalysisService.unknownNumber("30번 쳤어요", CASE1, null)).isEqualTo("30");
		assertThat(RecordAnalysisService.unknownNumber("20분 했어요", CASE1, 20)).isNull();
	}

	@Test
	void t14_targetSwitch_retries_thenCorrectedChangeIsUsed() {
		java.util.List<String> logs = captureLogs();
		String good = "이어 치는 횟수가 15번에서 20번으로 많아졌어요.";

		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, "Dm→G7을 20번 쳤다", null, "박자가 안 밀렸다", "C→Am 전환을 15번 중 12번 깨끗하게 쳤다",
				cjp("C→Am 전환에서 Dm→G7로 대상이 바뀌었군요.", "박자를 지켜 낸 점이 대단해요."),
				cjp(good, "박자를 지켜 낸 점이 대단해요."));

		assertThat(storedChangeOf(result).text()).isEqualTo(good);
		assertThat(logs).anyMatch(l -> l.contains("SUPPORT_RETRY") && l.contains("대상이 바뀐 것은 변화가 아니다"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
	}

	@Test
	void t14_targetSwitch_stillAfterRetry_dropsChange_keepsSupportAsStrength() {
		java.util.List<String> logs = captureLogs();

		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, "Dm→G7을 20번 쳤다", null, "박자가 안 밀렸다", "C→Am 전환을 15번 중 12번 깨끗하게 쳤다",
				cjp("C→Am 전환에서 Dm→G7로 대상이 바뀌었군요.", "박자를 지켜 낸 점이 대단해요."),
				cjp("이번에는 Dm→G7을 하셨군요.", "박자를 지켜 낸 점이 대단해요."));

		StoredChange change = storedChangeOf(result);
		assertThat(change.text()).isNull();
		assertThat(change.cardKind()).isEqualTo("COMFORT");
		assertThat(change.support()).isEqualTo("박자를 지켜 낸 점이 대단해요.");
		assertThat(logs).anyMatch(l -> l.startsWith("CHANGE_DROPPED recordId=") && l.contains("reason=TARGET_SWITCH"));
	}

	@Test
	void t14_ordinaryRecord_hardViolationTwice_makesNoCard_notAGenericSentence() {
		java.util.List<String> logs = captureLogs();

		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, CASE1, null, null, null,
				cj(null, "완벽하게 이어 가셨군요."), cj(null, "완벽하게 이어 가셨군요."));

		assertThat(storedChangeOf(result)).isNull();
		assertThat(logs).anyMatch(l -> l.contains("SUPPORT_FALLBACK") && l.contains("reason=NONE"));
	}

	@Test
	void t14_styleRules_areSoft_logOnly_noRetryNoFallback() {
		java.util.List<String> logs = captureLogs();
		String support = "어디가 늦는지 콕 짚어 둔 게 단서가 됐다니 정말 멋져요. 그 선택이 좋았다니 대단해요.";

		ActivityRecord result = t14Analyze(Feeling.PROUD, CASE1, "어디가 늦는지 모르겠다", "박자를 지켰다", null, cj(null, support));

		assertThat(storedChangeOf(result).support()).isEqualTo(support);
		assertThat(logs).anyMatch(l -> l.contains("STYLE_SOFT") && l.contains("rule=DANI"));
		assertThat(logs).anyMatch(l -> l.contains("STYLE_SOFT") && l.contains("rule=EMPHASIS"));
		assertThat(logs).noneMatch(l -> l.contains("SUPPORT_RETRY") || l.contains("SUPPORT_FALLBACK"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());
	}

	@Test
	void t14_forbiddenAndLengthLimits_stayHard() {
		java.util.List<String> logs = captureLogs();
		String eighty = "코드 전환" + "가".repeat(115);

		StoredChange ok = storedChangeOf(t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null, cj(null, eighty.substring(0, 120))));
		assertThat(ok.support()).hasSize(120);

		ActivityRecord over = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, eighty.substring(0, 120) + "요"), cj(null, eighty.substring(0, 120) + "요"));
		assertThat(storedChangeOf(over)).isNull();
		assertThat(logs).anyMatch(l -> l.contains("field=support") && l.contains("reason=LENGTH"));
	}

	@Test
	void t14_cardKind_legacyResultsAreInterpreted_andExplicitKindsKept() {
		assertThat(new StoredChange("지난번보다 늘었어요", 1L, null).resolvedCardKind()).isEqualTo("COMPARE");
		assertThat(new StoredChange(null, 1L, "괜찮아요").resolvedCardKind()).isEqualTo("COMFORT");
		assertThat(new StoredChange(null, 1L, "단서가 돼요", "STRENGTH").resolvedCardKind()).isEqualTo("STRENGTH");

		StoredAnalysis old = service(enabledProperties()).readJson("{\"title\":\"연습\",\"tags\":[],"
				+ "\"relatedRecordIds\":[],\"change\":{\"text\":null,\"support\":\"괜찮아요\",\"evidenceRecordId\":1},"
				+ "\"promptVersion\":5,\"model\":\"m\"}");
		assertThat(old.change().cardKind()).isNull();
		assertThat(old.change().resolvedCardKind()).isEqualTo("COMFORT");
		StoredAnalysis fresh = service(enabledProperties()).readJson("{\"title\":\"연습\",\"tags\":[],"
				+ "\"relatedRecordIds\":[],\"change\":{\"text\":null,\"support\":\"단서가 돼요\",\"evidenceRecordId\":1,\"cardKind\":\"STRENGTH\"},"
				+ "\"promptVersion\":32,\"model\":\"m\"}");
		assertThat(fresh.change().resolvedCardKind()).isEqualTo("STRENGTH");
	}

	@Test
	void t14_supportRetry_isNotCountedTowardTheDailyLimit() {
		Long hobbyId = createHobby(1L);
		ActivityRecord previous = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 1), "예전 연습");
		ActivityRecord current = createPendingRecord(1L, hobbyId, LocalDate.of(2026, 10, 10), "코드 전환 연습");
		given(aiChatClient.complete(anyString(), anyString())).willReturn(
				new AiChatResponse(changeJson(null, "완벽하게 이어 쳤어요.", previous.getId()), 10, "model"),
				new AiChatResponse(changeJson(null, "이어 쳐 보려는 선택이 단서가 돼요.", previous.getId()), 10, "model"));
		AiProperties properties = enabledProperties();
		properties.setAnalysisUserDailyLimit(1);

		service(properties).analyze(current.getId(), 1L);

		assertThat(activityRecordRepository.findById(current.getId()).orElseThrow().getAiStatus()).isEqualTo(AiStatus.DONE);
		assertThat(aiLogRepository.findAll()).extracting(l -> l.getState()).containsExactlyInAnyOrder("OK", "RETRY");
	}

	// ---- T15: 나열(NARRATION)·같은 구절 반복·nextAction 독립 ----

	private static String chp(String text, String support) {
		String t = text == null ? "null" : "\"" + text + "\"";
		String s = support == null ? "null" : "\"" + support + "\"";
		return "{\"text\":" + t + ",\"support\":" + s + ",\"evidenceRecordId\":%PREV%}";
	}

	private static final String PREV_CONTENT = "C→Am 전환을 15번 중 12번 깨끗하게 쳤다";
	private static final String NARRATION_TEXT = "지난번엔 15번 중 12번 깨끗하게 쳤는데, 이번엔 20번을 박자 안 밀리게 이어 치셨군요.";
	private static final String ONE_CHANGE_TEXT = "이어 치는 횟수가 15번에서 20번으로 많아졌어요.";
	private static final String SLOW_ACTION = "C에서 Am으로 넘어가는 코드만 열 번 쳐 봐요";

	private ActivityRecord doneCard(Long hobbyId, LocalDate date, String support, String kind) {
		ActivityRecord r = createPendingRecord(1L, hobbyId, date, "연습 " + date);
		r.markAnalysisDone("{\"title\":\"연습\",\"tags\":[],\"relatedRecordIds\":[],\"change\":{\"text\":null,\"support\":\"" + support
				+ "\",\"evidenceRecordId\":" + r.getId() + ",\"cardKind\":\"" + kind + "\"},\"promptVersion\":19,\"model\":\"m\"}");
		return activityRecordRepository.save(r);
	}

	@Test
	void t15_narrationDetection_listsTwoRecordsWithoutOneChange() {
		assertThat(RecordAnalysisService.isNarration(NARRATION_TEXT)).isTrue();
		assertThat(RecordAnalysisService.isNarration("그때는 12번이었고 오늘은 18번이에요.")).isTrue();
		assertThat(RecordAnalysisService.isNarration("12번 깨끗하게 쳤고 이번엔 박자를 지켰어요.")).isTrue();
		assertThat(RecordAnalysisService.isNarration("앞서 15번 쳤는데 오늘 20번 쳤어요.")).isTrue();
		assertThat(RecordAnalysisService.isNarration(ONE_CHANGE_TEXT)).isFalse();
		assertThat(RecordAnalysisService.isNarration("지난번보다 이번에 박자가 더 안정적이에요.")).isFalse();
		assertThat(RecordAnalysisService.isNarration("30분이던 달리기가 이제는 40분까지 이어져요.")).isFalse();
		assertThat(RecordAnalysisService.isNarration("지난번에 막혔던 전환이 이번에는 풀렸어요.")).isFalse();
	}

	@Test
	void t15_narrationChange_retries_thenDropsChangeAndLogs_keepsNextAction() {
		java.util.List<String> logs = captureLogs();
		String body = metaBody(chp(NARRATION_TEXT, null), metaAction(SLOW_ACTION, 7));

		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, "Dm→G7을 20번 쳤다", null, "박자가 안 밀렸다", PREV_CONTENT, body, body);

		assertThat(storedChangeOf(result)).isNull();
		assertThat(result.getAiAnalysis()).contains(SLOW_ACTION);
		assertThat(logs).anyMatch(l -> l.contains("CHANGE_DROPPED") && l.contains("reason=NARRATION"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
	}

	@Test
	void t15_narrationChange_retryCorrectedToOneChange_isCompareCard() {
		String first = metaBody(chp(NARRATION_TEXT, null), metaAction(SLOW_ACTION, 7));
		String second = metaBody(chp(ONE_CHANGE_TEXT, null), "null");

		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, "Dm→G7을 20번 쳤다", null, "박자가 안 밀렸다", PREV_CONTENT, first, second);

		assertThat(storedChangeOf(result).cardKind()).isEqualTo("COMPARE");
		assertThat(storedChangeOf(result).text()).isEqualTo(ONE_CHANGE_TEXT);
		// 재호출 응답에 nextAction이 없어도 첫 응답에서 통과한 것을 유지한다(T11 병합).
		assertThat(result.getAiAnalysis()).contains(SLOW_ACTION);
	}

	@Test
	void t15_phraseExtraction_isFourWordWindowsPerSentence() {
		assertThat(RecordAnalysisService.fourWordPhrases("어디가 늦는지 적어 둔 게 도움이 돼요. 좋아요"))
				.containsExactly("어디가 늦는지 적어 둔", "늦는지 적어 둔 게", "적어 둔 게 도움이", "둔 게 도움이 돼요");
		assertThat(RecordAnalysisService.fourWordPhrases("세 단어 문장")).isEmpty();
		assertThat(RecordAnalysisService.fourWordPhrases(null)).isEmpty();
	}

	@Test
	void t15_avoidPhrases_areMostFrequentFirst_atMostTwelve() {
		java.util.List<java.util.Set<String>> cards = new java.util.ArrayList<>();
		for (int i = 0; i < 5; i++) {
			java.util.Set<String> card = new java.util.LinkedHashSet<>();
			card.add("공통 구절 하나 둘");
			for (int j = 0; j < 4; j++) {
				card.add("카드" + i + " 고유 구절" + j + " 입니다");
			}
			cards.add(card);
		}
		java.util.List<String> avoid = RecordAnalysisService.avoidPhrasesOf(cards);

		assertThat(avoid).hasSize(12).first().isEqualTo("공통 구절 하나 둘");
		assertThat(RecordAnalysisService.repeatsPhrases("공통 구절 하나 둘 입니다", avoid, cards)).isTrue();
		assertThat(RecordAnalysisService.repeatsPhrases("완전히 새로운 문장을 써요", avoid, cards)).isFalse();
	}

	@Test
	void t15_repeatRule_twoAvoidedPhrases_orOnePhraseInTwoRecentCards() {
		java.util.Set<String> a = new java.util.LinkedHashSet<>(RecordAnalysisService.fourWordPhrases("어디가 늦는지 적어 둔 게 도움이 돼요"));
		java.util.Set<String> b = new java.util.LinkedHashSet<>(RecordAnalysisService.fourWordPhrases("막힌 곳을 적어 둔 게 도움이 돼요"));
		java.util.List<java.util.Set<String>> recent = java.util.List.of(a, b);

		// 같은 구절("적어 둔 게 도움이")이 최근 카드 2개에 이미 있다
		assertThat(RecordAnalysisService.repeatsPhrases("오늘도 적어 둔 게 도움이 되죠", java.util.List.of(), recent)).isTrue();
		// avoidPhrases와 2개 겹친다
		assertThat(RecordAnalysisService.repeatsPhrases("어디가 늦는지 적어 둔 게 다음 단서예요",
				java.util.List.of("어디가 늦는지 적어 둔", "늦는지 적어 둔 게"), java.util.List.of())).isTrue();
	}

	@Test
	void t15_payload_serializesAvoidPhrases_onlyWhenPresent() throws Exception {
		com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
		AnalysisPayload with = new AnalysisPayload(new AnalysisHobbyInput("기타", "목표"),
				new AnalysisRecordInput("d", "c", null, "f", 5, 1L, "NEUTRAL", false), java.util.List.of(),
				new AnalysisContext(true, null), null, java.util.List.of("어디가 늦는지 적어 둔"));
		AnalysisPayload without = new AnalysisPayload(new AnalysisHobbyInput("기타", "목표"),
				new AnalysisRecordInput("d", "c", null, "f", 5, 1L, "NEUTRAL", false), java.util.List.of());

		assertThat(mapper.writeValueAsString(with)).contains("\"avoidPhrases\":[\"어디가 늦는지 적어 둔\"]");
		assertThat(mapper.writeValueAsString(without)).doesNotContain("avoidPhrases");
	}

	@Test
	void t15_recentCards_lastFive_goIntoAvoidPhrases_andOlderOnesDoNot() {
		Long other = createHobby(1L);
		doneCard(other, LocalDate.of(2026, 9, 1), "가장 오래된 카드의 문장 입니다", "STRENGTH");
		doneCard(other, LocalDate.of(2026, 9, 2), "둘째 카드의 고유한 문장 입니다", "STRENGTH");
		doneCard(other, LocalDate.of(2026, 9, 3), "위로 카드는 빠져야 하는 문장 입니다", "COMFORT");
		doneCard(other, LocalDate.of(2026, 9, 4), "셋째 카드의 고유한 문장 입니다", "STRENGTH");
		doneCard(other, LocalDate.of(2026, 9, 5), "넷째 카드의 고유한 문장 입니다", "STRENGTH");
		doneCard(other, LocalDate.of(2026, 9, 6), "다섯째 카드의 고유한 문장 입니다", "STRENGTH");
		doneCard(other, LocalDate.of(2026, 9, 7), "여섯째 카드의 고유한 문장 입니다", "STRENGTH");

		t14Analyze(Feeling.NEUTRAL, CASE1, null, null, null, NO_CARD);

		String prompt = capturedUserPrompt();
		assertThat(prompt).contains("\"avoidPhrases\"").contains("여섯째 카드의 고유한").contains("위로 카드는 빠져야");
		assertThat(prompt).doesNotContain("가장 오래된 카드의").doesNotContain("둘째 카드의 고유한");
	}

	@Test
	void t15_repeatedPhrases_retryOnce_thenSupportIsDropped_withLog() {
		java.util.List<String> logs = captureLogs();
		Long other = createHobby(1L);
		String support = "어디가 늦는지 적어 둔 게 도움이 돼요.";
		doneCard(other, LocalDate.of(2026, 9, 1), support, "STRENGTH");
		doneCard(other, LocalDate.of(2026, 9, 2), support, "STRENGTH");
		String repeated = metaBody(chp(null, support), metaAction(SLOW_ACTION, 7));

		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null, repeated, repeated);

		assertThat(storedChangeOf(result)).isNull();
		assertThat(result.getAiAnalysis()).contains(SLOW_ACTION);
		assertThat(logs).anyMatch(l -> l.contains("STYLE_VIOLATION") && l.contains("rule=REPEAT_PHRASE"));
		assertThat(logs).noneMatch(l -> l.contains(support));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
	}

	@Test
	void t15_repeatedPhrases_retryWithNewSentence_isUsed() {
		Long other = createHobby(1L);
		String support = "어디가 늦는지 적어 둔 게 도움이 돼요.";
		doneCard(other, LocalDate.of(2026, 9, 1), support, "STRENGTH");
		doneCard(other, LocalDate.of(2026, 9, 2), support, "STRENGTH");
		String fresh = "어디가 늦는지 써 둔 덕분에 연습할 지점이 선명해져요.";

		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				metaBody(chp(null, support), metaAction(SLOW_ACTION, 7)), metaBody(chp(null, fresh), "null"));

		assertThat(storedChangeOf(result).support()).isEqualTo(fresh);
		assertThat(result.getAiAnalysis()).contains(SLOW_ACTION);
	}

	@Test
	void t15_cardKindNone_stillSavesNextAction() {
		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, CASE1, null, null, null, metaBody("null", metaAction(SLOW_ACTION, 7)));

		assertThat(storedChangeOf(result)).isNull();
		assertThat(result.getAiAnalysis()).contains(SLOW_ACTION);
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());
	}

	@Test
	void t15_supportOnlyCard_savesNextAction_andNoCardKeepsIt() {
		ActivityRecord withCard = analyzeSequence("독서", "매일 읽기", "졸려서 4쪽 읽었다", "졸렸다", Feeling.STUCK,
				metaBody(chg("졸린 날에도 책을 펼치셨군요. 이런 날은 그 정도면 충분해요."), metaAction("잠들기 전 5분만 책을 펼쳐 읽어 봐요", 5)));
		assertThat(storedChangeOf(withCard).cardKind()).isEqualTo("COMFORT");
		assertThat(withCard.getAiAnalysis()).contains("잠들기 전 5분만 책을 펼쳐 읽어 봐요");

		// AI가 코멘트를 비워도 서버가 문장을 채우지 않고, nextAction은 그대로 저장된다.
		ActivityRecord noCard = analyzeSequence("독서", "매일 읽기", "졸려서 4쪽 읽었다", "졸렸다", Feeling.STUCK,
				metaBody("null", metaAction("잠들기 전 5분만 책을 펼쳐 읽어 봐요", 5)));
		assertThat(storedChangeOf(noCard)).isNull();
		assertThat(noCard.getAiAnalysis()).contains("잠들기 전 5분만 책을 펼쳐 읽어 봐요");
	}

	@Test
	void t15_readingCase_missingNextAction_isRetriedAndFilled() {
		java.util.List<String> logs = captureLogs();
		String comfort = chg("졸린 날에도 책을 펼치셨군요. 이런 날은 그 정도면 충분해요.");

		// 예전에는 첫 응답의 nextAction이 비어 있으면 META 위반이 아닌 한 재호출 없이 카드만 남았다.
		ActivityRecord result = analyzeSequence("독서", "매일 읽기", "졸려서 4쪽 읽었다", "졸렸다", Feeling.STUCK,
				metaBody(comfort, "null"), metaBody(comfort, metaAction("잠들기 전 5분만 책을 펼쳐 읽어 봐요", 5)));

		assertThat(result.getAiAnalysis()).contains("잠들기 전 5분만 책을 펼쳐 읽어 봐요");
		assertThat(storedChangeOf(result).cardKind()).isEqualTo("COMFORT");
		assertThat(logs).anyMatch(l -> l.contains("SUPPORT_RETRY") && l.contains("nextAction이 없어요"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
	}

	@Test
	void t15_allReasonsTogether_stillUseASingleRetry() {
		Long other = createHobby(1L);
		String support = "어디가 늦는지 적어 둔 게 도움이 돼요.";
		doneCard(other, LocalDate.of(2026, 9, 1), support, "STRENGTH");
		doneCard(other, LocalDate.of(2026, 9, 2), support, "STRENGTH");
		String bad = metaBody(chp(NARRATION_TEXT, support), "null");

		t14Analyze(Feeling.NEUTRAL, "Dm→G7을 20번 쳤다", "어디가 늦는지 모르겠다", "박자가 안 밀렸다", PREV_CONTENT, bad, bad, bad);

		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
	}

	@Test
	void fix4b_increaseWordIsAllowedInNumberComparison_butNotAsAnEvaluation() {
		ActivityRecord ok = t14Analyze(Feeling.NEUTRAL, "스쿼트를 12번 했다", null, null, "스쿼트를 7번 했다",
				cjp("7번에서 12번으로 늘었어요.", null));
		assertThat(storedChangeOf(ok).cardKind()).isEqualTo("COMPARE");
		assertThat(storedChangeOf(ok).text()).isEqualTo("7번에서 12번으로 늘었어요.");

		assertThat(RecordAnalysisService.countComparisonAllowed("7번에서 12번으로 늘었어요.")).doesNotContain("늘었");
		assertThat(RecordAnalysisService.countComparisonAllowed("실력이 늘었어요.")).contains("늘었");

		ActivityRecord evaluation = t14Analyze(Feeling.NEUTRAL, "스쿼트를 12번 했다", null, null, "스쿼트를 7번 했다",
				cjp("실력이 늘었어요.", null), cjp("실력이 늘었어요.", null));
		assertThat(storedChangeOf(evaluation)).isNull();
		// 숫자가 있어도 다른 금지어(실력)는 그대로 막는다
		ActivityRecord stillForbidden = t14Analyze(Feeling.NEUTRAL, "스쿼트를 12번 했다", null, null, "스쿼트를 7번 했다",
				cjp("7번에서 12번으로 실력이 늘었어요.", null), cjp("7번에서 12번으로 실력이 늘었어요.", null));
		assertThat(storedChangeOf(stillForbidden)).isNull();
	}

	@Test
	void fix4c_stateWordsWithoutHardStateInRecord_dropSupportOnly_withLog_noRetry() {
		java.util.List<String> logs = captureLogs();
		for (String support : new String[] {"힘든 날에도 기록을 남기셨군요.", "피곤한 날 힘차게 쳤군요."}) {
			ActivityRecord result = t14Analyze(Feeling.NEUTRAL, "코드를 20번 쳤다", null, null, null, cj(null, support));
			assertThat(storedChangeOf(result)).as(support).isNull();
			assertThat(result.getAiAnalysis()).as(support).contains("nextAction\":{");
		}
		assertThat(logs).anyMatch(l -> l.contains("STYLE_VIOLATION") && l.contains("rule=UNGROUNDED_STATE"));
		// 기록 글에 없는 상태 단정은 단일 재호출을 거쳐도 같으면 그 문장만 버린다(문장 2개 × 호출 2번).
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(4)).complete(anyString(), anyString());
	}

	@Test
	void fix4d_formalEnding_usesTheSingleRetry_thenKeepsCardWithSoftLog() {
		java.util.List<String> logs = captureLogs();
		assertThat(RecordAnalysisService.isFormal("어디가 늦는지 적어 두셨습니다.")).isTrue();
		assertThat(RecordAnalysisService.isFormal("적었어요. 쉬워집니다")).isTrue();
		assertThat(RecordAnalysisService.isFormal("적어 두셨어요.")).isFalse();

		ActivityRecord fixed = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "어디가 늦는지 구체적으로 짚으셨습니다."), cj(null, "어디가 늦는지 구체적으로 짚으셨군요."));
		assertThat(storedChangeOf(fixed).support()).isEqualTo("어디가 늦는지 구체적으로 짚으셨군요.");
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());

		org.mockito.Mockito.clearInvocations(aiChatClient);
		ActivityRecord still = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "어디가 늦는지 구체적으로 짚으셨습니다."));
		assertThat(storedChangeOf(still).support()).isEqualTo("어디가 늦는지 구체적으로 짚으셨습니다.");
		assertThat(logs).anyMatch(l -> l.contains("STYLE_SOFT") && l.contains("rule=FORMAL"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
	}

	@Test
	void fix5_stateWords_areGroundedOnlyByRecordText_notByFeelingDirection() {
		AnalysisRecordInput hardDirection = new AnalysisRecordInput("d", "코드를 20번 쳤다", null, "답답함", 5, 1L, "HARD", false);
		AnalysisRecordInput withWord = new AnalysisRecordInput("d", "피곤해서 4쪽 읽었다", null, "평온", 5, 1L, "NEUTRAL", false);
		AnalysisRecordInput inNote = new AnalysisRecordInput("d", "4쪽 읽었다", "졸려서 집중이 안 됐다", "평온", 5, 1L, "NEUTRAL", false);
		AnalysisRecordInput labelWord = new AnalysisRecordInput("d", "4쪽 읽었다", null, "막막함", 5, 1L, "HARD", false);

		assertThat(RecordAnalysisService.ungroundedState("힘든 날에도 20번 치셨군요.", hardDirection)).isEqualTo("힘든");
		assertThat(RecordAnalysisService.ungroundedState("답답한 마음이 느껴져요.", hardDirection)).isNull();
		assertThat(RecordAnalysisService.ungroundedState("피곤한 날에 4쪽이면 충분해요.", withWord)).isNull();
		assertThat(RecordAnalysisService.ungroundedState("졸린 날에 4쪽이면 충분해요.", inNote)).isNull();
		assertThat(RecordAnalysisService.ungroundedState("막막한 날이었겠어요.", labelWord)).isNull();
		assertThat(RecordAnalysisService.ungroundedState("고생하셨어요.", hardDirection)).isNull();
		assertThat(RecordAnalysisService.ungroundedState("고생한 날이었겠어요.", hardDirection)).isEqualTo("고생한");
	}

	@Test
	void fix5_everyRecordGetsItsComment_withoutFixedOrGenericSentences() {
		// 힘든 날이라는 말이 기록에 없으면 서버가 같은 위로 문장을 대신 채우지 않는다
		ActivityRecord none = t14Analyze(Feeling.STUCK, "코드를 20번 쳤다", null, null, null, NO_CARD);
		assertThat(none.getAiAnalysis()).doesNotContain("힘든 날에도 기록을 남기셨군요").doesNotContain("이걸로 충분해요");
		assertThat(storedChangeOf(none)).isNull();

		String comment = "이어 치는 동안 손끝이 풀리는 중이에요. 풀리는 속도에 맞춰 천천히 가 봐요.";
		ActivityRecord commented = t14Analyze(Feeling.NEUTRAL, "코드를 20번 쳤다", null, null, null, cj(null, comment));
		assertThat(storedChangeOf(commented).support()).isEqualTo(comment);
		assertThat(storedChangeOf(commented).cardKind()).isEqualTo("COMFORT");
		assertThat(comment.length()).isLessThanOrEqualTo(100);
	}

	@Test
	void fix5b_recordingActMention_usesTheSingleRetry_thenDropsThatSentenceOnly() {
		java.util.List<String> logs = captureLogs();
		for (String act : new String[] {"적으셨네요", "적어 두신 점", "기록하셨고", "남기신 건", "쓰셨는데", "남긴 말"}) {
			assertThat(RecordAnalysisService.RECORDING_ACT.matcher("전환이 늦는 건 흔해요. " + act).find()).as(act).isTrue();
		}
		for (String ok : new String[] {"적어도 괜찮아요", "애쓰셨어요", "횟수가 적은 날이에요", "전환이 늦는 건 흔한 일이에요"}) {
			assertThat(RecordAnalysisService.RECORDING_ACT.matcher(ok).find()).as(ok).isFalse();
		}

		// 일부 문장만 어기면 그 문장만 버리고 나머지를 남긴다(재호출 없음)
		ActivityRecord partial = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "어디가 늦는지 적으셨네요. 전환은 원래 느려요."));
		assertThat(storedChangeOf(partial).support()).isEqualTo("전환은 원래 느려요.");
		assertThat(logs).anyMatch(l -> l.contains("SUPPORT_SENTENCE_DROPPED"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(1)).complete(anyString(), anyString());

		// 남은 문장이 없을 때만 재호출한다
		org.mockito.Mockito.clearInvocations(aiChatClient);
		ActivityRecord fixed = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "어디가 늦는지 적으셨네요. 어제도 기록하셨고요."), cj(null, "전환은 처음엔 원래 늦어요. 천천히 해 봐요."));
		assertThat(storedChangeOf(fixed).support()).isEqualTo("전환은 처음엔 원래 늦어요. 천천히 해 봐요.");
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());

		org.mockito.Mockito.clearInvocations(aiChatClient);
		String bad = cj(null, "어디가 늦는지 적으셨네요. 어제도 기록하셨고요.");
		ActivityRecord dropped = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null, bad);
		assertThat(storedChangeOf(dropped)).isNull();
		assertThat(dropped.getAiAnalysis()).contains("nextAction\":{");
		assertThat(logs).anyMatch(l -> l.contains("STYLE_VIOLATION") && l.contains("rule=RECORDING_ACT"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
	}

	@Test
	void fix5c_forbiddenSentenceIsDroppedAlone_andStateStemsMatchAnyForm() {
		java.util.List<String> logs = captureLogs();
		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "전환이 늦는 건 이 단계에서 흔해요. 반드시 도움이 될 거예요."));
		assertThat(storedChangeOf(result).support()).isEqualTo("전환이 늦는 건 이 단계에서 흔해요.");
		assertThat(logs).anyMatch(l -> l.contains("SUPPORT_SENTENCE_DROPPED") && l.contains("kept=1/2"));
		assertThat(RecordAnalysisService.splitSentences("가요. 나요! 다요? 라요")).hasSize(4);

		AnalysisRecordInput tired = new AnalysisRecordInput("d", "지치고 졸려서 4쪽만 읽었다", null, "평온", 5, 1L, "NEUTRAL", false);
		assertThat(RecordAnalysisService.ungroundedState("지친 몸으로 4쪽을 읽으셨군요.", tired)).isNull();
		assertThat(RecordAnalysisService.ungroundedState("졸리는 날이었군요.", tired)).isNull();
		assertThat(RecordAnalysisService.ungroundedState("피곤한 날이었군요.", tired)).isEqualTo("피곤");
	}

	@Test
	void fix5c_nextActionMinutesFollowTheTextAndTheOldFlowStillWorks() {
		java.util.List<String> logs = captureLogs();
		ActivityRecord r = analyzeSequence("기타", "코드 전환", CASE1, "어디가 늦는지 모르겠다", Feeling.NEUTRAL,
				metaBody("{\"text\":null,\"support\":\"전환이 늦는 건 이 단계에서 흔해요. 천천히 가면 돼요.\",\"evidenceRecordId\":%ID%}",
						metaAction("코드 전환을 10분 동안 천천히 쳐 봐요", 5)));
		assertThat(r.getAiAnalysis()).contains("\"minutes\":10");
		assertThat(logs).anyMatch(l -> l.contains("NEXT_ACTION_MINUTES_SYNCED"));
	}

	@Test
	void fix5d_targetSwitchIsBackToV25_andNormalChangeSentenceSurvives() {
		String normal = "C에서 Am으로 넘어가는 전환 성공률이 9/15에서 15/20으로 늘었다";
		assertThat(RecordAnalysisService.TARGET_SWITCH.matcher(normal).find()).isFalse();
	}

	@Test
	void fix5d_supportSentencesWithInputEchoMetaPhraseOrFeelingNameAreDroppedAlone() {
		AnalysisRecordInput record = new AnalysisRecordInput("d", "C→Am 전환을 15번 중 12번 쳤다", "새끼손가락이 늦다", "답답함", 20, 1L, "HARD", false);
		assertThat(RecordAnalysisService.echoedInput("15번 중 12번이면 충분해요.", record)).isNotNull();
		assertThat(RecordAnalysisService.echoedInput("새끼손가락이 늦다는 점이 보여요.", record)).isNull();
		assertThat(RecordAnalysisService.echoedInput("손끝 움직임이 차분해지는 중이에요.", record)).isNull();
		assertThat(RecordAnalysisService.META_PHRASE.matcher("이 기록은 전환이 핵심이에요.").find()).isTrue();
		assertThat(RecordAnalysisService.META_PHRASE.matcher("당신의 손끝이 풀려요.").find()).isTrue();
		assertThat(RecordAnalysisService.quotedFeelingName("답답함을 느끼셨군요.", record)).isNotNull();
		assertThat(RecordAnalysisService.quotedFeelingName("답답하셨겠어요.", record)).isNull();

		java.util.List<String> logs = captureLogs();
		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "이 기록은 전환이 핵심이에요. 손끝이 차분해지는 중이에요."));
		assertThat(storedChangeOf(result).support()).isEqualTo("손끝이 차분해지는 중이에요.");
		assertThat(logs).anyMatch(l -> l.contains("SUPPORT_SENTENCE_DROPPED") && l.contains("kept=1/2"));
	}

	@Test
	void fix5d_nextActionLatinWordsMustBeInTheInput_andMinutesFollowTheTextEvenOutOfRange() {
		assertThat(RecordAnalysisService.unknownLatinWord("Dm에서 G7로 5분 쳐 봐요", "C→Am 전환 기타")).isEqualTo("Dm");
		assertThat(RecordAnalysisService.unknownLatinWord("C에서 Am으로 5분 천천히 60bpm", "C→Am 전환 기타")).isNull();
		assertThat(RecordAnalysisService.unknownLatinWord("C에서 Am으로 30번 쳐 봐요", "C Am 전환 30번")).isNull();
		assertThat(RecordAnalysisService.unknownLatinWord("C에서 Am으로 7줄 쳐 봐요", "C Am 전환")).isEqualTo("7");

		java.util.List<String> logs = captureLogs();
		ActivityRecord r = analyzeSequence("기타", "코드 전환", CASE1, "어디가 늦는지 모르겠다", Feeling.NEUTRAL,
				metaBody("{\"text\":null,\"support\":\"손끝이 차분해지는 중이에요.\",\"evidenceRecordId\":%ID%}",
						metaAction("코드 전환을 8분 동안 천천히 쳐 봐요", 5)));
		assertThat(r.getAiAnalysis()).contains("\"minutes\":8").contains("8분 동안");
		assertThat(logs).anyMatch(l -> l.contains("NEXT_ACTION_MINUTES_SYNCED"));
	}

	@Test
	void fix5e_outOfRangeMinutesInText_goThroughTheRetry_andTextIsNeverCut() {
		java.util.List<String> logs = captureLogs();
		ActivityRecord r = analyzeSequence("기타", "코드 전환", CASE1, "어디가 늦는지 모르겠다", Feeling.NEUTRAL,
				metaBody("{\"text\":null,\"support\":\"손끝이 차분해지는 중이에요.\",\"evidenceRecordId\":%ID%}",
						metaAction("코드 전환을 15분 동안 천천히 쳐 봐요", 5)),
				metaBody("{\"text\":null,\"support\":\"손끝이 차분해지는 중이에요.\",\"evidenceRecordId\":%ID%}",
						metaAction("코드 전환을 7분 동안 천천히 쳐 봐요", 7)));
		assertThat(r.getAiAnalysis()).contains("\"minutes\":7").contains("7분 동안").doesNotContain("15분");
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());

		// 재호출 뒤에도 남으면 글은 그대로 두고 minutes만 5~10으로 맞춘다.
		org.mockito.Mockito.clearInvocations(aiChatClient);
		ActivityRecord still = analyzeSequence("기타", "코드 전환", CASE1, "어디가 늦는지 모르겠다", Feeling.NEUTRAL,
				metaBody("{\"text\":null,\"support\":\"손끝이 차분해지는 중이에요.\",\"evidenceRecordId\":%ID%}",
						metaAction("코드 전환을 15분 동안 천천히 쳐 봐요", 5)),
				metaBody("{\"text\":null,\"support\":\"손끝이 차분해지는 중이에요.\",\"evidenceRecordId\":%ID%}",
						metaAction("코드 전환을 15분 동안 천천히 쳐 봐요", 5)));
		assertThat(still.getAiAnalysis()).contains("\"minutes\":5").contains("코드 전환을 15분 동안 천천히 쳐 봐요");
		assertThat(logs).anyMatch(l -> l.contains("NEXT_ACTION_MINUTES_CLAMPED"));
	}

	@Test
	void fix5e_changeNeedsNumbersOrImprovementInTheCurrentRecord() {
		AnalysisRecordInput noNumbers = new AnalysisRecordInput("d", "F 코드를 쳤다", null, "뿌듯함", 25, 1L, "GOOD", false);
		String history = "C에서 Am으로 넘어가는 전환을 15번 중 9번 깨끗하게 쳤다";
		assertThat(RecordAnalysisService.changeGroundedInRecord("C에서 Am으로 넘어갈 때 15번 중 9번 깨끗하게 친 데서 오늘은 전환이 부드러워졌다", noNumbers, history)).isFalse();
		assertThat(RecordAnalysisService.changeGroundedInRecord("코드 바꿀 때 손이 느리다에서 C 코드만 쳐 보는 것으로 이어졌군요", noNumbers, history)).isFalse();
		AnalysisRecordInput improved = new AnalysisRecordInput("d", "F 코드를 쳤다", null, "뿌듯함", 25, 1L, "GOOD", true, "전환이 한결 부드러웠다", null);
		assertThat(RecordAnalysisService.changeGroundedInRecord("전환이 이전보다 부드러워졌어요", improved, history)).isTrue();
		assertThat(RecordAnalysisService.changeGroundedInRecord("깨끗하게 친 횟수가 9번에서 더 늘었어요", improved, history)).isFalse();
		AnalysisRecordInput numbers = new AnalysisRecordInput("d", "같은 전환을 20번 중 15번 깨끗하게 쳤다", null, "뿌듯함", 20, 1L, "GOOD", false);
		assertThat(RecordAnalysisService.changeGroundedInRecord("전환 성공이 9/15에서 15/20으로 늘었다", numbers, history)).isTrue();
	}

	@Test
	void fix5e_inputEchoNeedsTwoRecordNumbersOrALongPhrase_andLoneDemonstrativeRetries() {
		AnalysisRecordInput record = new AnalysisRecordInput("d", "퇴근 후 20분 뛰었다 4쪽도 읽었다", "새끼손가락이 늦다", "평온", 20, 1L, "NEUTRAL", false);
		assertThat(RecordAnalysisService.echoedInput("퇴근 후 지친 몸으로도 20분 뛰었군요.", record)).isNull();
		assertThat(RecordAnalysisService.echoedInput("새끼손가락이 늦다는 점이 보여요.", record)).isNull();
		assertThat(RecordAnalysisService.echoedInput("20분 뛰고 4쪽 읽으셨군요.", record)).isNotNull();
		assertThat(RecordAnalysisService.echoedInput("퇴근 후 20분 뛰었다 4쪽도 읽었다는 말이에요", record)).isNotNull();
		assertThat(RecordAnalysisService.DEMONSTRATIVE_START.matcher("그 과정에서 손끝이 풀려요.").find()).isTrue();
		assertThat(RecordAnalysisService.DEMONSTRATIVE_START.matcher("이어 치는 동안 손끝이 풀려요.").find()).isFalse();

		java.util.List<String> logs = captureLogs();
		ActivityRecord result = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "어디가 늦는지 적으셨네요. 그 과정에서 손끝이 풀려요."), cj(null, "전환은 손끝이 풀리며 빨라져요. 천천히 해 봐요."));
		assertThat(storedChangeOf(result).support()).isEqualTo("전환은 손끝이 풀리며 빨라져요. 천천히 해 봐요.");
		assertThat(logs).anyMatch(l -> l.contains("STYLE_VIOLATION") && l.contains("rule=DEMONSTRATIVE"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
	}

	@Test
	void fix5f_conditionalEncouragementIsAllowed_guaranteesAreNot() {
		ActivityRecord ok = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "퇴근 후 피곤하실 텐데 오늘도 달리셨군요. 이어 가다 보면 달라지는 걸 느끼게 될 거예요."));
		assertThat(storedChangeOf(ok).support()).contains("느끼게 될 거예요");

		for (String bad : new String[] {"반드시 좋아질 거예요.", "분명 잘 풀릴 거예요.", "틀림없이 돼요."}) {
			ActivityRecord dropped = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null, cj(null, bad));
			assertThat(storedChangeOf(dropped)).as(bad).isNull();
		}
	}

	@Test
	void fix5f_feelingNameEmpathyFormIsAllowed_nounQuotesAreDropped() {
		AnalysisRecordInput record = new AnalysisRecordInput("d", "F 코드를 쳤다", null, "답답함", 20, 1L, "HARD", false);
		for (String ok : new String[] {"답답하셨겠어요.", "뿌듯하실 텐데 쉬세요.", "숨 쉬는 타이밍이 아직 어렵게 느껴져 답답하시군요.",
				"답답한 마음이 들었을 때도 멈추지 않고 이어가셨군요.", "개운한 마음이 다음에도 이어지길 바라요.", "그 개운함이 이어지길 바라요."}) {
			assertThat(RecordAnalysisService.quotedFeelingName(ok, record)).as(ok).isNull();
		}
		for (String bad : new String[] {"'답답함'이 느껴지셨군요.", "답답함을 느끼셨군요.", "답답함이라고 쓰셨군요.", "\"뿌듯함\"이 남았군요."}) {
			assertThat(RecordAnalysisService.quotedFeelingName(bad, record)).as(bad).isNotNull();
		}
		assertThat(RecordAnalysisService.addressesFeeling("답답하시군요.")).isTrue();
		assertThat(RecordAnalysisService.addressesFeeling("천천히 가도 괜찮아요.")).isFalse();
	}

	@Test
	void fix5f_supportMayBeUpTo120Chars_andTheWordGirokIsDroppedPerSentence() {
		String long110 = "오늘도 손끝을 움직이셨군요. " + "차분히 이어 가시는 모습이 보기 좋아요 ".repeat(4).trim() + ".";
		assertThat(long110.length()).isBetween(101, 120);
		ActivityRecord longOk = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null, cj(null, long110));
		assertThat(storedChangeOf(longOk)).isNotNull();

		java.util.List<String> logs = captureLogs();
		ActivityRecord mixed = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "기록이 쌓이고 있어요. 천천히 가도 괜찮아요."));
		assertThat(storedChangeOf(mixed).support()).isEqualTo("천천히 가도 괜찮아요.");
		assertThat(logs).anyMatch(l -> l.contains("SUPPORT_SENTENCE_DROPPED") && l.contains("kept=1/2"));
	}

	@Test
	void fix5f_prevOnlyWordsAreDroppedPerSentence() {
		AnalysisRecordInput record = new AnalysisRecordInput("d", "F 코드를 쳤다", null, "평온", 20, 1L, "NEUTRAL", false);
		String history = "C에서 Am으로 넘어가는 전환을 새끼손가락이 늦게 올라가서 어려웠다";
		assertThat(RecordAnalysisService.prevOnlyToken("새끼손가락 때문에 힘드셨겠어요.", record, history, "기타 코드")).isNotNull();
		assertThat(RecordAnalysisService.prevOnlyToken("F 코드를 만나셨군요.", record, history, "기타 코드")).isNull();
		assertThat(RecordAnalysisService.prevOnlyToken("새끼손가락 때문에 힘드셨겠어요.", record, "", "기타 코드")).isNull();
	}

	@Test
	void fix6_supportSafetyRules_dropNumbersJointJoyAndUngroundedProgress() {
		AnalysisRecordInput noImprovement = new AnalysisRecordInput("d", "코드 전환을 했다", "박자 맞추기", "답답함", 20, 1L, "HARD", false);
		AnalysisRecordInput withImprovement = new AnalysisRecordInput("d", "코드 전환을 했다", null, "뿌듯함", 20, 1L, "GOOD", true, "손가락 미리 움직이기", null);
		assertThat(RecordAnalysisService.supportSafetyViolation("8번이라도 이어 가셨네요.", noImprovement, "")).isEqualTo("SUPPORT_NUMBER");
		assertThat(RecordAnalysisService.supportSafetyViolation("함께 기뻐요.", noImprovement, "")).isEqualTo("JOINT_JOY");
		assertThat(RecordAnalysisService.supportSafetyViolation("같이 기쁘네요.", noImprovement, "")).isEqualTo("JOINT_JOY");
		assertThat(RecordAnalysisService.supportSafetyViolation("조금씩 박자를 잡아가고 있네요.", noImprovement, "")).isEqualTo("PROGRESS_CLAIM");
		assertThat(RecordAnalysisService.supportSafetyViolation("조금씩 박자를 잡아가고 있네요.", withImprovement, "")).isNull();
		assertThat(RecordAnalysisService.supportSafetyViolation("꾸준히 하다 보면 박자가 잡힐 거예요.", noImprovement, "")).isNull();
		assertThat(RecordAnalysisService.supportSafetyViolation("박자가 어려워 답답하셨겠어요.", noImprovement, "")).isNull();

		java.util.List<String> logs = captureLogs();
		ActivityRecord r = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "8번이나 이어 가셨네요. 함께 기뻐요. 천천히 가셔도 괜찮아요."));
		assertThat(storedChangeOf(r).support()).isEqualTo("천천히 가셔도 괜찮아요.");
		assertThat(logs).anyMatch(l -> l.contains("SUPPORT_SENTENCE_DROPPED") && l.contains("kept=1/3"));
	}

	@Test
	void fix6_whenEverySupportSentenceIsDropped_supportIsRegeneratedOnce() {
		java.util.List<String> logs = captureLogs();
		ActivityRecord r = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "함께 기뻐요."), cj(null, "차분히 이어 가셨군요. 그 마음이 쌓일 거예요."));
		assertThat(storedChangeOf(r).support()).isEqualTo("차분히 이어 가셨군요. 그 마음이 쌓일 거예요.");
		assertThat(logs).anyMatch(l -> l.contains("SUPPORT_RETRY"));
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
	}

	@Test
	void fix6c_supportStartingWithADemonstrativeIsRetried() {
		java.util.List<String> logs = captureLogs();
		ActivityRecord r = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "그 마음이 소중해요. 천천히 가셔도 괜찮아요."), cj(null, "마음이 소중해요. 천천히 가셔도 괜찮아요."));
		assertThat(storedChangeOf(r).support()).isEqualTo("마음이 소중해요. 천천히 가셔도 괜찮아요.");
		assertThat(logs).anyMatch(l -> l.contains("rule=DEMONSTRATIVE"));
	}

	@Test
	void fix5g_recordingActAuxiliaryVerbsAreCaught_otherMeaningsAreNot() {
		for (String bad : new String[] {"자세히 적어 주셨네요.", "적어 주셨으니 보여요.", "적어 두셨군요.", "적어 놓으셨네요.", "써 주셨어요.",
				"남겨 주셨네요.", "기록해 주셨어요.", "구체적으로 시작해 주셨네요.", "구체적으로 써 보셨군요."}) {
			assertThat(RecordAnalysisService.RECORDING_ACT.matcher(bad).find()).as(bad).isTrue();
		}
		for (String ok : new String[] {"적게 쳐도 괜찮아요.", "적은 양이어도 이어 가셨군요.", "애써 쳐 보셨군요.", "구체적인 어려움이 느껴져요."}) {
			assertThat(RecordAnalysisService.RECORDING_ACT.matcher(ok).find()).as(ok).isFalse();
		}
		ActivityRecord r = t14Analyze(Feeling.NEUTRAL, CASE1, "어디가 늦는지 모르겠다", null, null,
				cj(null, "어디가 늦는지 적어 주셨네요. 손끝이 차분해지는 중이에요."));
		assertThat(storedChangeOf(r).support()).isEqualTo("손끝이 차분해지는 중이에요.");
	}

	@Test
	void fix5g_unitlessNumberUsesTheSingleRetry_andIsNeverCut() {
		ActivityRecord unitless = analyzeSequence("기타", "코드 전환", CASE1, "어디가 늦는지 모르겠다", Feeling.NEUTRAL,
				metaBody("{\"text\":null,\"support\":\"손끝이 차분해지는 중이에요.\",\"evidenceRecordId\":%ID%}",
						metaAction("코드 전환 속도를 5만큼 낮춰 쳐 봐요", 5)),
				metaBody("{\"text\":null,\"support\":\"손끝이 차분해지는 중이에요.\",\"evidenceRecordId\":%ID%}",
						metaAction("코드 전환 속도를 낮춰 쳐 봐요", 5)));
		assertThat(unitless.getAiAnalysis()).contains("속도를 낮춰");
		org.mockito.Mockito.verify(aiChatClient, org.mockito.Mockito.times(2)).complete(anyString(), anyString());
		assertThat(RecordAnalysisService.UNITLESS_NUMBER.matcher("5분 동안 3번 쳐 봐요").find()).isFalse();
		assertThat(RecordAnalysisService.UNITLESS_NUMBER.matcher("5 낮춰 쳐 봐요").find()).isTrue();
	}
}
