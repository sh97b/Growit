package com.growit.record.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.growit.ai.entity.AiLog;
import com.growit.ai.entity.AiLogState;
import com.growit.ai.entity.AiResultType;
import com.growit.ai.repository.AiLogRepository;
import com.growit.ai.service.AiCallResult;
import com.growit.ai.service.AiCallService;
import com.growit.ai.service.AiLimitException;
import com.growit.ai.service.AiProviderDownException;
import com.growit.ai.service.AiResponseValidator;
import com.growit.common.exception.ApiException;
import com.growit.common.exception.ErrorCode;
import com.growit.common.text.InputWords;
import com.growit.hobby.entity.Hobby;
import com.growit.hobby.repository.HobbyRepository;
import com.growit.record.entity.ActivityRecord;
import com.growit.record.entity.AiStatus;
import com.growit.record.repository.ActivityRecordRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RecordAnalysisService {

	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(RecordAnalysisService.class);
	private static final int RAW_LOG_MAX = 200;

	private static final int HISTORY_LIMIT = 5;
	private static final int HISTORY_CONTENT_MAX = 300;
	private static final int HISTORY_DIFFICULTY_MAX = 200;
	private static final int TITLE_MAX = 20;
	private static final int TAG_MAX = 12;
	private static final int TAGS_MAX_COUNT = 3;
	private static final int RELATED_MAX_COUNT = 2;
	private static final int CHANGE_TEXT_MAX = 90;
	private static final int SUPPORT_TEXT_MAX = 120;
	private static final int NEXT_ACTION_TEXT_MAX = 80;
	private static final int NEXT_ACTION_MIN_MINUTES = 5;
	private static final int NEXT_ACTION_MAX_MINUTES = 10;
	/** 단위(분·번·쪽 등)가 없는 숫자("5만큼", "5 낮춰"). */
	static final java.util.regex.Pattern UNITLESS_NUMBER = java.util.regex.Pattern.compile(
			"(?<![A-Za-z0-9])\\d+(?!\\d|\\s?(?:분|번|회|개|쪽|줄|세트|문장|곡|바퀴|장|곳|가지|명|초|시간|일|주|bpm|km|kg|%|페이지|단어|마디|[A-Za-z]))");
	private static final java.util.regex.Pattern TEXT_MINUTES = java.util.regex.Pattern.compile("(?<!\\d)(\\d{1,2})\\s?분");
	/**
	 * 접근 제한자를 package-private으로 완화함(E1 AI 품질 평가 하네스가 같은 패키지의 테스트에서 재사용).
	 * "잘했", "훌륭", "대단"은 뺐다 — 과정에 대한 구체적인 인정·응원은 허용하고, 근거 없는 일반 칭찬이 되지 않게
	 * 프롬프트가 제한한다.
	 */
	static final List<String> FORBIDDEN_WORDS = List.of(
			// 능력 단정·점수화
			"실력", "늘었", "향상", "점수", "순위",
			// 과장
			"완벽", "최고", "천재",
			// 단정적 예측
			"틀림없", "될 거예요", "될 거에요");
	/** 다음 행동에는 재촉하는 말도 막는다(기록 해석의 금지어에 더해). */
	static final List<String> URGENCY_WORDS = List.of("꼭", "반드시", "해야", "빨리");
	/** 아무 기록에나 맞는 뻔한 제안 표현. 프롬프트가 막지만 서버도 한 번 더 거른다. */
	static final List<String> GENERIC_PHRASES =
			List.of("다시 연습", "복습", "꾸준히", "자신 있는 곳", "한 번 더 연습", "한 번 더 해");
	/** reason 하드 한도. 프롬프트 목표(40자)보다 느슨하게 두어 1~2자 초과로 카드 전체가 버려지지 않게 한다. */
	private static final int NEXT_ACTION_REASON_MAX = 70;
	private static final int NEXT_ACTION_REASON_TARGET = 40;
	/** 강한 칭찬 어간(변형 어미도 잡는다: 해내셨군요, 대단한 걸음이에요). 어려움을 넘겼거나 새로 해 본 일, 뚜렷한 진전이 있을 때만 어울려, 평범한 기록에서는 과한 칭찬으로 본다. */
	static final List<String> WARM_STRONG = List.of("멋져", "대단", "해내", "해냈", "자랑스러", "잘하셨", "잘했", "장해", "큰 걸음", "큰 진전", "박수");
	/** 부드러운 따뜻한 표현의 어간(공감·가벼운 인정). 평범한 기록에도 쓸 수 있다. */
	static final List<String> WARM_SOFT = List.of("수고", "고생", "애쓰", "애썼", "괜찮", "충분", "응원", "다행", "좋았겠", "좋아 보",
			"편안했겠", "좋은 시작", "좋은 흐름", "이어 가");
	/** support에는 이 합집합(강함+부드러움) 중 하나 이상이 있어야 한다. 문구를 늘릴 때는 위 두 목록만 고친다. */
	static final List<String> WARM_PHRASES = java.util.stream.Stream.concat(WARM_STRONG.stream(), WARM_SOFT.stream())
			.toList();
	/** support에 쓰면 안 되는 강조어(하드). 칭찬이 부풀려 보이는 것을 막는다. */
	static final List<String> EMPHASIS_WORDS = List.of("정말", "너무", "진짜", "엄청", "굉장히");
	/** "참"은 "참여·참고" 안에도 있어 독립한 낱말일 때만 강조어로 본다. */
	private static final java.util.regex.Pattern EMPHASIS_CHAM = java.util.regex.Pattern.compile("(?<![가-힣])참(?![가-힣])");
	/** 말투 규칙(T10) 위반 이름과 재호출 교정 문구. */
	static final String STYLE_NERYO = "NERYO";
	static final String STYLE_COMMA = "COMMA";
	static final String STYLE_REPEAT = "REPEAT";
	static final String STYLE_DANI = "DANI";
	/** change가 연습 대상이 바뀐 것을 변화처럼 말하는 전환 서술(T13). 대상이 매일 다른 것은 발전이 아니다. */
	public static final java.util.regex.Pattern TARGET_SWITCH = java.util.regex.Pattern.compile(
			"(대상|곡|코드|주제|종목|동작|구간)(이|가)? ?(바뀌|달라졌|옮겨|넘어갔)|바뀌었군요|에서 .{1,12}(으)?로 (바뀌|옮겨|옮겼|넘어갔|넘어간)|이번에는 .{1,15}(를|을) 하셨군요");
	static final String TARGET_SWITCH_CORRECTION = "대상이 바뀐 것은 변화가 아니다. 같은 기준으로 비교되는 사실만 쓰고 없으면 change=null";
	private static final java.util.regex.Pattern SMALL_NUMBER = java.util.regex.Pattern.compile(
			"(?<!\\d)\\d{1,2}(?!\\d)|(?:두|세|다섯|여섯|일곱|여덟|아홉|열|스무|스물)(?=\\s?(?:번|개|쪽|분|곡|줄|세트|문장|바퀴|명|장|곳|가지))");
	/** 본문에 이 표현이 있으면(감정이 힘듦이 아닐 때) 어려움을 넘긴 성취형 기록으로 본다. */
	static final List<String> OVERCOME_PHRASES = List.of("막혔던", "안 되던", "못 하던", "어렵던", "드디어", "처음으로", "마침내", "결국");
	/** 이 말(어간)은 이번 기록 본문·막힌 점에 있을 때만 support·change에 쓸 수 있다(기록에 없는 행동·정도를 덧붙이지 않게). */
	static final List<String> UNGROUNDED_STEMS = List.of("집중", "열심히", "꾸준", "최선", "끝까지");
	private static final String UNGROUNDED_PREFIX = "기록에 없는 말";
	/** nextAction이 활동에 딸린 부가 작업(메모·정리 등)을 권할 때의 낱말. 이번 기록·분야 이름·목표에 같은 어간이 있으면 통과한다. */
	static final List<String> NEXT_ACTION_META_WORDS = List.of("메모", "정리", "요약", "복습", "기록해", "적어", "노트", "일기", "계획",
			"다짐", "사진", "녹음", "영상");
	/** 시점 표현 접두("내일은", "이번 주에는" 등). 위반으로 버리지 않고 접두만 떼어 보정한다. 뒤에 공백이 있어야 접두로 본다. */
	static final List<String> NEXT_ACTION_TIME_PREFIXES = List.of("내일", "오늘", "이번 주", "다음 주", "이번에는", "이번엔", "다음에는");
	private static final java.util.regex.Pattern TIME_PREFIX = java.util.regex.Pattern
			.compile("^(?:(?:내일|오늘|이번 ?주|다음 ?주)(?:에는|에|은|는|엔|도)?|(?:이번|다음)(?:에는|엔))\\s+");
	/** 막힌 점·시간 부족 같은 컨디션 낱말(소프트 검사 LOAD용). */
	private static final List<String> LOW_CONDITION_WORDS = List.of("피곤", "졸", "바쁘", "시간 부족", "시간이 부족", "시간이 없");
	static final String NEXT_ACTION_META_CORRECTION = "부가 작업(메모·정리·요약·기록·계획·사진·녹음 등) 대신 같은 활동을 더 작게·가볍게 다시 하는 행동 하나로 써요";
	/** 평범한 기록(어려움 없음, 감정이 힘듦 아님)의 support가 강한 칭찬을 쓸 때 재호출에 붙이는 교정 문구. */
	/** 보고서처럼 관찰하는 문체. support와 change 모두에서 막는다. */
	static final List<String> REPORT_STYLE_PHRASES = List.of("알 수 있어요", "알 수 있습니다", "주목해요", "기억해요", "느껴져요",
			"잘 드러", "과정이 보여", "점이에요", "기록이에요", "보여요");
	/** 카드 종류(T14). NONE은 카드를 만들지 않는 경우라 change를 저장하지 않는다. */
	static final String CARD_COMPARE = "COMPARE";
	static final String CARD_COMFORT = "COMFORT";
	/** 하드 규칙: 기록에 없는 숫자(change·support 문장). 한·두(1·2)는 낱말로 흔히 쓰여 검사하지 않는다. */
	static final String NUMBER_CORRECTION = "기록에 없는 숫자를 썼어요. 기록에 적힌 숫자만 써요";
	/** 해석 표지: 기록에 없는 의미(도움·이유·방법)를 보태는 낱말. 하나라도 있으면 되풀이가 아니다. */
	static final List<String> INTERPRETATION_MARKERS = List.of("덕분", "단서", "도움", "때문", "위해", "비교하기 쉬", "이어 가면", "방법",
			"방식", "선택", "습관", "점이 좋");
	/** 이전 기록과 같은 기준으로 비교하는 표지(change 유효 조건). */
	static final List<String> COMPARISON_MARKERS = List.of("지난번", "이전", "보다", "늘", "줄", "풀렸", "더", "덜");
	private static final java.util.regex.Pattern COMPARISON_FROM_TO = java.util.regex.Pattern.compile("에서 .{1,20}(으)?로");
	/** 나열(NARRATION) 검사(T15): 앞선 기록을 가리키는 말과 이번을 가리키는 말, 그 사이에 있어야 하는 변화 서술. */
	static final List<String> NARRATION_EARLIER = List.of("지난번", "이전", "그때", "앞서");
	static final List<String> NARRATION_LATER = List.of("이번", "금일");
	static final List<String> CHANGE_PREDICATES = List.of("늘", "줄", "풀렸", "더", "덜", "높아", "낮아", "빨라", "느려", "안정", "좋아졌", "길어", "짧아", "많아",
			"보다", "이제는");
	private static final java.util.regex.Pattern PARALLEL_CLAUSES = java.util.regex.Pattern
			.compile("(?:[았었였했쳤갔봤썼]고|[았었였했쳤갔봤썼]?는데|[았었였했쳤갔봤썼]지만|인데)[,\s]");
	static final String NARRATION_CORRECTION = "두 기록을 나열하지 말고 하나의 변화로 서술하거나 change=null로 해요";
	static final String STYLE_NARRATION = "NARRATION";
	/** 같은 구절 반복 검사(T15). */
	static final String STYLE_REPEAT_PHRASE = "REPEAT_PHRASE";
	static final String REPEAT_CORRECTION = "최근 카드와 같은 어구를 반복했어요. avoidPhrases의 어구를 쓰지 않고 새 문장으로 써요";
	static final int RECENT_CARD_LIMIT = 5;
	static final int AVOID_PHRASE_LIMIT = 12;
	static final int PHRASE_WORDS = 4;
	static final String NEXT_ACTION_NO_INPUT_CORRECTION = "nextAction이 이 기록의 낱말(활동·막힌 점·내용)을 하나도 쓰지 않았어요. 이 기록에 나온 말로 작은 행동 하나를 써요";
	static final String NEXT_ACTION_MINUTES_CORRECTION = "nextAction 글에 5~10분을 벗어난 분이 있어요. 5~10분 안에 끝나는 행동으로 쓰고 글의 분도 5~10 사이로 써요";
	static final String NEXT_ACTION_UNITLESS_CORRECTION = "nextAction 글의 숫자에 단위(분·번·쪽 등)가 없어요. 단위를 붙이거나 숫자 없이 써요";
	static final String NEXT_ACTION_MISSING_CORRECTION = "nextAction이 없어요. 이 기록에서만 나올 수 있는 5~10분짜리 작은 행동 하나를 채워요(위로형이면 같은 활동을 더 짧게)";
	/** 간이 어미·조사 제거용(긴 것부터). 의미 단어 비교에만 쓴다. */
	private static final List<String> TOKEN_ENDINGS = List.of("하셨군요", "으셨군요", "셨군요", "했군요", "이에요", "예요", "했어요", "였어요",
			"셨어요", "했다니", "습니다", "에서", "에게", "으로", "부터", "까지", "이나", "라고", "한테", "보다", "처럼", "군요", "네요",
			"어요", "아요", "해요", "다니", "를", "을", "은", "는", "이", "가", "의", "도", "만", "에", "로", "와", "과", "고", "요", "다");
	private static final java.util.regex.Pattern DIGITS = java.util.regex.Pattern.compile("\\d+");
	private static final String PROMPT_RESOURCE_NAME = "record-analysis-system.txt";
	/** prompts/record-analysis-system.txt의 내용을 바꿀 때마다 올린다. 저장된 결과가 어떤 지시문으로 만들어졌는지 추적하기 위해서다. */
	static final int PROMPT_VERSION = 31;

	private final ActivityRecordRepository activityRecordRepository;
	private final HobbyRepository hobbyRepository;
	private final AiCallService aiCallService;
	private final AiResponseValidator aiResponseValidator;
	private final AiLogRepository aiLogRepository;
	private final ObjectMapper objectMapper;
	private final TransactionTemplate transactionTemplate;

	/** 패키지 안 테스트에서만 다른 리소스 이름으로 바꿔 끼워 읽기 실패를 재현한다. */
	SystemPromptLoader promptLoader = new SystemPromptLoader(PROMPT_RESOURCE_NAME);

	/**
	 * true면 구체성 검사(입력 낱말·일반 표현)에 걸린 제안을 버린다. 기본은 완화(false)라서 로그(NEXT_ACTION_SOFT)만
	 * 남기고 통과시킨다. 환경변수 AI_NEXT_ACTION_STRICT=true로 켠다.
	 */
	/** 로드맵 요약(없으면 항상 null이라 기존 동작 그대로). 생성자를 늘리지 않으려고 setter로 받는다. */
	private RoadmapContextSource roadmapContextSource = new RoadmapContextSource() {
		@Override
		public RoadmapContext currentContext(Long userId, Long hobbyId) {
			return null;
		}

		@Override
		public RoadmapItemRef findPendingItem(Long userId, Long itemId) {
			return null;
		}
	};

	@Autowired(required = false)
	void setRoadmapContextSource(RoadmapContextSource source) {
		this.roadmapContextSource = source;
	}

	/** FAILED 상태의 ai_analysis에 넣는 값. 한도로 건너뛴 경우에만 있고, 예전 FAILED 행은 비어 있다. */
	static final String FAIL_REASON_LIMIT = "LIMIT";
	static final String FAIL_REASON_PROVIDER_DOWN = "PROVIDER_DOWN";

	boolean strictSpecificity = "true".equalsIgnoreCase(System.getenv("AI_NEXT_ACTION_STRICT"));

	public RecordAnalysisService(ActivityRecordRepository activityRecordRepository, HobbyRepository hobbyRepository,
			AiCallService aiCallService, AiResponseValidator aiResponseValidator, AiLogRepository aiLogRepository,
			ObjectMapper objectMapper, PlatformTransactionManager transactionManager) {
		this.activityRecordRepository = activityRecordRepository;
		this.hobbyRepository = hobbyRepository;
		this.aiCallService = aiCallService;
		this.aiResponseValidator = aiResponseValidator;
		this.aiLogRepository = aiLogRepository;
		this.objectMapper = objectMapper;
		this.transactionTemplate = new TransactionTemplate(transactionManager);
	}

	/**
	 * AI 호출(네트워크 I/O)은 트랜잭션 밖에서 한다. DB 조회·저장만 각각 짧은 트랜잭션으로 묶어, AI 응답을
	 * 기다리는 동안 커넥션을 붙들고 있지 않게 했다. 분석 시작 전과 저장 직전 모두 상태가 PENDING인지 다시
	 * 확인해, 그 사이 기록이 수정·삭제되었으면 조용히 건너뛴다.
	 */
	public void analyze(Long recordId, Long userId) {
		AnalysisInput input;
		try {
			input = transactionTemplate.execute(status -> prepareInput(recordId, userId));
		} catch (RuntimeException e) {
			transactionTemplate.executeWithoutResult(status -> markFailedIfPending(recordId, userId));
			return;
		}
		if (input == null) {
			return;
		}

		String systemPrompt;
		try {
			systemPrompt = promptLoader.load();
		} catch (IOException e) {
			aiLogRepository.save(new AiLog(userId, AiResultType.ANALYSIS.name(), AiLogState.FAIL.name(), null, null,
					"프롬프트 파일을 읽지 못함"));
			transactionTemplate.executeWithoutResult(status -> markFailedIfPending(recordId, userId));
			return;
		}

		StoredAnalysis analysis;
		String failReason = null;
		try {
			analysis = runAnalysis(input, systemPrompt,
					(prompt, retry) -> aiCallService.call(userId, AiResultType.ANALYSIS, prompt, input.payload(), retry));
		} catch (AiLimitException e) {
			// 하루 한도 때문에 건너뛴 것은 화면에서 "한도"로 따로 안내하려고 실패 이유를 남긴다.
			analysis = null;
			failReason = FAIL_REASON_LIMIT;
		} catch (AiProviderDownException e) {
			analysis = null;
			failReason = FAIL_REASON_PROVIDER_DOWN;
		} catch (RuntimeException e) {
			analysis = null;
		}

		StoredAnalysis finalAnalysis = analysis;
		String finalFailReason = failReason;
		transactionTemplate.executeWithoutResult(status -> applyResult(recordId, userId, finalAnalysis, finalFailReason));
	}

	/** 분석 호출 한 번(재호출 포함)을 대신하는 연결부. 실제 서비스는 한도·로그를 거치는 AiCallService, 일괄 평가 도구는 AI 클라이언트를 직접 쓴다. */
	@FunctionalInterface
	interface AnalysisCaller {
		AiCallResult call(String systemPrompt, boolean retry);
	}

	/** 호출 → 검증 → 필요하면 단일 재호출 → 대체 처리까지. DB를 쓰지 않아 일괄 평가 도구(EV1)도 그대로 쓴다. */
	StoredAnalysis runAnalysis(AnalysisInput input, String systemPrompt, AnalysisCaller caller) {
		AiCallResult result = caller.call(systemPrompt, false);
		ValidationOutcome outcome = validateOutcome(result.content(), input.allowedHistoryIds(), result.model(),
				input.recordId(), input.corpus(), input.roadmapItemIds(), input.payload().record(),
				input.payload().hobby(), historyTextOf(input), repeatOf(input));
		if (outcome.supportIssue() != null || outcome.textIssue() != null || outcome.nextActionMeta() != null
				|| outcome.styleRule() != null || outcome.analysis().nextAction() == null || outcome.nextActionSoft() != null) {
			outcome = retryForSupport(caller, systemPrompt, input, outcome);
		}
		if (outcome.styleRule() != null && outcome.supportIssue() == null) {
			// 재호출 뒤에도 말투 규칙을 어기면 그대로 저장하고 로그만 남긴다(사용자 글은 남기지 않는다).
			log.warn("STYLE_SOFT recordId={} rule={}", input.recordId(), outcome.styleRule());
		}
		if (outcome.nextActionMeta() != null) {
			// 재호출 뒤에도 부가 작업 제안이면 nextAction만 버렸다(대체 문장 없음). 사용자 글은 로그에 남기지 않는다.
			log.warn("NEXT_ACTION_DROPPED recordId={} reason=META matched={}", input.recordId(),
					outcome.nextActionMeta());
		}
		if (outcome.analysis().nextAction() == null) {
			// 카드가 안 뜬 이유를 운영에서 볼 수 있게 한다(사용자 글은 남기지 않는다).
			String drop = outcome.nextActionDrop();
			String cause = drop == null ? "UNKNOWN" : "MISSING".equals(drop) ? "FIRST_MISSING"
					: "RETRY_LOST".equals(drop) ? "RETRY_LOST" : "DROPPED_" + drop;
			log.warn("NEXT_ACTION_MISSING recordId={} cause={}", input.recordId(), cause);
		}
		StoredAnalysis analysis = outcome.supportIssue() == null ? outcome.analysis() : withFallbackSupport(outcome, input);
		if (analysis.change() == null || analysis.change().text() == null) {
			String drop = outcome.changeDrop();
			String cause = input.payload().context().isFirstRecord() && (drop == null || "AI_NULL".equals(drop))
					? "NO_PREVIOUS" : drop == null ? "AI_NULL" : drop;
			log.warn("CHANGE_NULL recordId={} cause={}", input.recordId(), cause);
		}
		return analysis;
	}

	/**
	 * support가 규칙을 어겼을 때만 같은 분석을 교정 지시와 함께 한 번 더 부른다. 다시 불러도 실패하거나 호출 자체가
	 * 막히면(한도 등) 처음 결과를 그대로 두고 support만 기본 문장으로 채운다.
	 */
	private ValidationOutcome retryForSupport(AnalysisCaller caller, String systemPrompt, AnalysisInput input,
			ValidationOutcome first) {
		List<String> reasons = new ArrayList<>();
		if (first.supportIssue() != null) {
			reasons.add(first.supportIssue());
		}
		if (first.textIssue() != null) {
			reasons.add(first.textIssue());
		}
		boolean contentIssue = !reasons.isEmpty();
		if (first.styleRule() != null) {
			reasons.add(styleCorrection(first.styleRule()));
		}
		if (first.nextActionMeta() != null) {
			reasons.add(NEXT_ACTION_META_CORRECTION + "(부가 작업 낱말: " + first.nextActionMeta() + ")");
		} else if (first.analysis().nextAction() == null) {
			// 카드 종류와 상관없이 다음에 해 볼 일은 항상 있어야 하므로 비어 있으면 같은 재호출에서 함께 채우게 한다.
			reasons.add(NEXT_ACTION_MISSING_CORRECTION);
		}
		if (first.nextActionSoft() != null && first.analysis().nextAction() != null) {
			reasons.add(switch (first.nextActionSoft()) {
				case "MINUTES_RANGE" -> NEXT_ACTION_MINUTES_CORRECTION;
				case "UNITLESS_NUMBER" -> NEXT_ACTION_UNITLESS_CORRECTION;
				default -> NEXT_ACTION_NO_INPUT_CORRECTION;
			});
		}
		boolean nextActionOnly = !contentIssue && first.styleRule() == null;
		String reason = String.join("; ", reasons);
		String target = first.supportIssue() == null && first.textIssue() != null ? "change" : contentIssue ? "support" : first.styleRule() != null ? "change·support" : "nextAction";
		if (nextActionOnly && !"nextAction".equals(target)) {
			target = "nextAction";
		}
		log.warn("SUPPORT_RETRY recordId={} achievement={} reason={}", input.recordId(),
				input.payload().record().achievement(), reason);
		String corrected = systemPrompt + "\n\n[교정 지시] 직전 응답의 " + target + "이 규칙을 어겼어요: " + reason
				+ ". 같은 입력으로 규칙을 지켜 JSON 객체 하나만 다시 응답해요. 고치라는 필드 말고 다른 필드는 그대로 두고, 전체 JSON 형식을 유지해요.";
		ValidationOutcome second;
		try {
			AiCallResult result = caller.call(corrected, true);
			second = validateOutcome(result.content(), input.allowedHistoryIds(), result.model(), input.recordId(),
					input.corpus(), input.roadmapItemIds(), input.payload().record(), input.payload().hobby(),
					historyTextOf(input), repeatOf(input));
		} catch (RuntimeException e) {
			return first.overpraise() ? acceptedWithOverpraise(first, input) : first;
		}
		ValidationOutcome chosen;
		if (second.supportIssue() == null) {
			chosen = second;
		} else if (second.overpraise()) {
			// 과한 칭찬은 문장 자체는 규칙에 맞으므로, 다시 불러도 같으면 그대로 두고 경고만 남긴다.
			chosen = acceptedWithOverpraise(second, input);
		} else {
			// support가 다시 실패하면 말투·부가 작업 위반만 있던 첫 결과가 더 낫다.
			chosen = first.overpraise() ? acceptedWithOverpraise(first, input) : first;
		}
		return mergeNextAction(chosen, first, second);
	}

	/**
	 * 재호출은 support·change를 고치려는 것이라 nextAction은 첫 응답에서 검증을 통과한 것을 그대로 쓴다(재호출 응답에 nextAction이
	 * 없거나 틀려도 잃지 않는다). 첫 응답의 nextAction이 없을 때만(부가 작업 위반으로 재호출한 경우 포함) 재호출의 값을 쓴다.
	 */
	private ValidationOutcome mergeNextAction(ValidationOutcome chosen, ValidationOutcome first, ValidationOutcome second) {
		StoredNextAction next;
		String meta;
		String drop;
		String soft = null;
		if (first.analysis().nextAction() != null && first.nextActionSoft() != null && second.analysis().nextAction() != null
				&& second.nextActionSoft() == null) {
			// 첫 제안이 기록에 없는 낱말만 썼고 재호출 제안은 고쳐졌으면 재호출 쪽을 쓴다.
			next = second.analysis().nextAction();
			meta = null;
			drop = null;
		} else if (first.analysis().nextAction() != null) {
			soft = first.nextActionSoft();
			next = first.analysis().nextAction();
			meta = null;
			drop = null;
		} else if (first.nextActionMeta() == null && second.analysis().nextAction() == null) {
			next = null;
			meta = null;
			drop = first.nextActionDrop();
		} else {
			next = second.analysis().nextAction();
			meta = second.nextActionMeta();
			drop = next != null ? null : "MISSING".equals(second.nextActionDrop()) ? "RETRY_LOST" : second.nextActionDrop();
		}
		StoredAnalysis a = chosen.analysis();
		StoredAnalysis merged = new StoredAnalysis(a.title(), a.tags(), a.relatedRecordIds(), a.change(), a.tagsFeedback(),
				a.changeFeedback(), a.promptVersion(), a.model(), next, a.roadmapSuggestion());
		return new ValidationOutcome(merged, chosen.supportIssue(), chosen.evidenceId(), chosen.overpraise(),
				chosen.textIssue(), meta, chosen.styleRule(), drop, chosen.changeDrop(), soft);
	}

	private ValidationOutcome acceptedWithOverpraise(ValidationOutcome outcome, AnalysisInput input) {
		log.warn("SUPPORT_OVERPRAISE recordId={} achievement={}", input.recordId(), input.payload().record().achievement());
		return new ValidationOutcome(outcome.analysis(), null, outcome.evidenceId(), false, null, outcome.nextActionMeta(),
				outcome.styleRule(), outcome.nextActionDrop(), outcome.changeDrop(), outcome.nextActionSoft());
	}

	/**
	 * 재호출 뒤에도 support가 안전 규칙을 어겼을 때. 대체 문장 없이 support를 버린다
	 * (달라진 점 text가 있으면 그것만 남기고, 없으면 카드를 만들지 않는다).
	 */
	private StoredAnalysis withFallbackSupport(ValidationOutcome outcome, AnalysisInput input) {
		StoredAnalysis a = outcome.analysis();
		String text = a.change() == null ? null : a.change().text();
		Long evidence = outcome.evidenceId() != null ? outcome.evidenceId() : input.recordId();
		log.warn("SUPPORT_FALLBACK recordId={} reason=NONE", input.recordId());
		StoredChange change = text != null ? new StoredChange(text, evidence, null, CARD_COMPARE) : null;
		return new StoredAnalysis(a.title(), a.tags(), a.relatedRecordIds(), change, a.tagsFeedback(),
				a.changeFeedback(), a.promptVersion(), a.model(), a.nextAction(), a.roadmapSuggestion());
	}

	/** 이전 기록들의 본문·막힌 점·나아진 점을 한 덩어리로(change가 이전 기록 값을 담았는지 보는 자료). */
	private static String historyTextOf(AnalysisInput input) {
		StringBuilder text = new StringBuilder();
		for (AnalysisHistoryItem item : input.payload().history()) {
			text.append(' ').append(item.content() == null ? "" : item.content());
			text.append(' ').append(item.difficulty() == null ? "" : item.difficulty());
			text.append(' ').append(item.improvement() == null ? "" : item.improvement());
		}
		return text.toString().trim();
	}

	/** supportIssue가 null이 아니면 support가 규칙을 어긴 것이다(evidenceId는 그때 기본 문장을 붙일 근거 기록). */
	private record ValidationOutcome(StoredAnalysis analysis, String supportIssue, Long evidenceId,
			boolean overpraise, String textIssue, String nextActionMeta, String styleRule, String nextActionDrop,
			String changeDrop, String nextActionSoft) {
	}

	/**
	 * overpraise가 true이면 supportIssue는 "과한 칭찬"뿐이고 support 문장 자체는 저장 가능한 상태다. textIssue는 change 문장이
	 * 기록에 없는 말 때문에 버려졌을 때의 이유로, 재호출만 부르고 기본 문장으로 바꾸지는 않는다.
	 */
	private record ChangeOutcome(StoredChange change, String supportIssue, Long evidenceId, boolean overpraise,
			String textIssue, String styleRule) {
	}

	/** FAILED 기록의 실패 이유("LIMIT")를 읽는다. 예전 행처럼 값이 없거나 읽을 수 없으면 null. */
	public String failReasonOf(String json) {
		if (json == null || json.isBlank()) {
			return null;
		}
		try {
			JsonNode reason = objectMapper.readTree(json).path("failReason");
			String value = reason.asText();
			return FAIL_REASON_LIMIT.equals(value) || FAIL_REASON_PROVIDER_DOWN.equals(value) ? value : null;
		} catch (Exception e) {
			return null;
		}
	}

	public void markQueueRejected(Long recordId, Long userId) {
		transactionTemplate.executeWithoutResult(status -> markFailedIfPending(recordId, userId));
	}

	private AnalysisInput prepareInput(Long recordId, Long userId) {
		ActivityRecord record = activityRecordRepository.findByIdAndUserId(recordId, userId).orElse(null);
		if (record == null || record.getAiStatus() != AiStatus.PENDING) {
			return null;
		}
		Hobby hobby = hobbyRepository.findById(record.getHobbyId()).orElseThrow();

		List<ActivityRecord> history = activityRecordRepository.findPrevious(userId, record.getHobbyId(),
				record.getRecordDate(), record.getId(), PageRequest.of(0, HISTORY_LIMIT));

		// 두 칸 기록은 막힌 점·나아진 점을 따로, 옛 한 칸 기록은 note 하나로 넘긴다.
		boolean legacyNote = RecordTraits.isLegacyNote(record);
		String hardPoint = legacyNote ? null : blankToNull(record.getDifficulty());
		String note = legacyNote ? blankToNull(record.getDifficulty()) : null;
		String improvement = RecordTraits.improvementOf(record);
		AnalysisRecordInput recordInput = new AnalysisRecordInput(
				record.getRecordDate().toString(),
				record.getContent(),
				hardPoint,
				// 직접 추가한 감정의 이름은 길이가 8자로 제한된 "자료"로만 넘긴다(지시로 읽히지 않게 프롬프트의 사용자 글 규칙을 따른다)
				feelingText(record),
				record.getMinutes(),
				record.getId(),
				feelingDirectionOf(record),
				isAchievement(record.getContent(), improvement, note, feelingDirectionOf(record)),
				improvement,
				note);
		List<AnalysisHistoryItem> historyItems = history.stream()
				.map(h -> new AnalysisHistoryItem(h.getId(), h.getRecordDate().toString(),
						truncate(h.getContent(), HISTORY_CONTENT_MAX),
						truncate(h.getDifficulty(), HISTORY_DIFFICULTY_MAX),
						truncate(RecordTraits.improvementOf(h), HISTORY_DIFFICULTY_MAX)))
				.toList();
		List<ActivityRecord> previousOfUser = activityRecordRepository.findPreviousOfUser(userId,
				record.getRecordDate(), record.getId(), PageRequest.of(0, 1));
		AnalysisContext context = previousOfUser.isEmpty()
				? new AnalysisContext(true, null, history.size())
				: new AnalysisContext(false, (int) java.time.temporal.ChronoUnit.DAYS
						.between(previousOfUser.get(0).getRecordDate(), record.getRecordDate()), history.size());
		RoadmapContextSource.RoadmapContext roadmapContext = roadmapContextSource.currentContext(userId,
				record.getHobbyId());
		AnalysisRoadmapInput roadmapInput = roadmapContext == null ? null
				: new AnalysisRoadmapInput(roadmapContext.stepTitle(), roadmapContext.items().stream()
						.map(item -> new AnalysisRoadmapInput.AnalysisRoadmapItem(item.id(), item.text())).toList());
		Set<Long> roadmapItemIds = roadmapContext == null ? Set.of()
				: roadmapContext.items().stream().map(RoadmapContextSource.RoadmapItemRef::id)
						.collect(java.util.stream.Collectors.toSet());
		List<Set<String>> recentCardPhrases = recentCardPhrases(userId, record);
		AnalysisPayload payload = new AnalysisPayload(
				new AnalysisHobbyInput(hobby.getName(), hobby.getGoal()), recordInput, historyItems, context,
				roadmapInput, avoidPhrasesOf(recentCardPhrases));

		Set<Long> allowedIds = history.stream().map(ActivityRecord::getId)
				.collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
		return new AnalysisInput(payload, allowedIds, record.getId(), corpusOf(hobby, record, history),
				roadmapItemIds, recentCardPhrases);
	}

	/**
	 * 같은 사용자(분야와 상관없이)의 바로 앞 기록들 중 AI 카드(달라진 점·잘한 점)가 있는 최근 5개의 4어절 구절.
	 * 위로형 카드는 고정 문장일 수 있어 제외한다. 카드를 못 읽으면 건너뛴다(반복 방지는 부가 기능이다).
	 */
	private List<Set<String>> recentCardPhrases(Long userId, ActivityRecord record) {
		List<Set<String>> cards = new ArrayList<>();
		List<ActivityRecord> recent = activityRecordRepository.findPreviousOfUser(userId, record.getRecordDate(),
				record.getId(), PageRequest.of(0, RECENT_CARD_LIMIT * 3));
		for (ActivityRecord previous : recent) {
			if (cards.size() >= RECENT_CARD_LIMIT) {
				break;
			}
			if (previous.getAiStatus() != AiStatus.DONE || previous.getAiAnalysis() == null) {
				continue;
			}
			try {
				StoredChange change = readJson(previous.getAiAnalysis()).change();
				if (change == null) {
					continue;
				}
				Set<String> phrases = new LinkedHashSet<>(fourWordPhrases(change.text()));
				phrases.addAll(fourWordPhrases(change.support()));
				if (!phrases.isEmpty()) {
					cards.add(phrases);
				}
			} catch (RuntimeException e) {
				// 읽을 수 없는 옛 결과는 건너뛴다.
			}
		}
		return cards;
	}

	private void applyResult(Long recordId, Long userId, StoredAnalysis analysis, String failReason) {
		ActivityRecord record = activityRecordRepository.findByIdAndUserId(recordId, userId).orElse(null);
		if (record == null || record.getAiStatus() != AiStatus.PENDING) {
			return;
		}
		if (analysis == null) {
			if (failReason != null) {
				record.markAnalysisFailed("{\"failReason\":\"" + failReason + "\"}");
			} else {
				record.markAnalysisFailed();
			}
			return;
		}
		record.markAnalysisDone(toJson(analysis));
	}

	private void markFailedIfPending(Long recordId, Long userId) {
		activityRecordRepository.findByIdAndUserId(recordId, userId)
				.filter(r -> r.getAiStatus() == AiStatus.PENDING)
				.ifPresent(ActivityRecord::markAnalysisFailed);
	}

	/** 접근 제한자를 package-private으로 완화함(E1 AI 품질 평가 하네스가 같은 패키지의 테스트에서 재사용). */
	StoredAnalysis validate(String rawJson, Set<Long> allowedHistoryIds, String model) {
		return validate(rawJson, allowedHistoryIds, model, null, null);
	}

	/** corpus가 null이면 낱말 포함 검사는 건너뛴다(품질 평가 하네스처럼 입력 전문이 없는 호출). */
	StoredAnalysis validate(String rawJson, Set<Long> allowedHistoryIds, String model, Long recordId,
			String corpus) {
		return validateOutcome(rawJson, allowedHistoryIds, model, recordId, corpus, Set.of(), null, null, null, null).analysis();
	}

	/** 같은 구절 반복 검사에 쓰는 자료: 모델에 보여 준 avoidPhrases와 최근 카드별 4어절 구절. */
	private record RepeatContext(List<String> avoid, List<Set<String>> recent) {
	}

	private static RepeatContext repeatOf(AnalysisInput input) {
		List<String> avoid = input.payload().avoidPhrases() == null ? List.of() : input.payload().avoidPhrases();
		List<Set<String>> recent = input.recentCardPhrases() == null ? List.of() : input.recentCardPhrases();
		return avoid.isEmpty() && recent.isEmpty() ? null : new RepeatContext(avoid, recent);
	}

	/** 문장들을 마침표 기준으로 나누고 문장마다 4어절 슬라이딩 구절(공백 기준, 앞뒤 문장부호만 제거)을 뽑는다. */
	static List<String> fourWordPhrases(String text) {
		List<String> phrases = new ArrayList<>();
		if (text == null) {
			return phrases;
		}
		for (String sentence : text.split("[.!?。…]+")) {
			List<String> words = new ArrayList<>();
			for (String raw : sentence.trim().split("\\s+")) {
				String word = raw.replaceAll("^[\\p{Punct}\"'“”‘’(),]+|[\\p{Punct}\"'“”‘’(),]+$", "");
				if (!word.isEmpty()) {
					words.add(word);
				}
			}
			for (int i = 0; i + PHRASE_WORDS <= words.size(); i++) {
				phrases.add(String.join(" ", words.subList(i, i + PHRASE_WORDS)));
			}
		}
		return phrases;
	}

	/** 최근 카드(최신순)의 구절 모음에서 빈도(카드 수)가 높은 순으로 최대 AVOID_PHRASE_LIMIT개. 같은 빈도는 더 최근 카드의 것이 먼저다. */
	static List<String> avoidPhrasesOf(List<Set<String>> recentCards) {
		java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
		for (Set<String> card : recentCards) {
			for (String phrase : card) {
				counts.merge(phrase, 1, Integer::sum);
			}
		}
		return counts.entrySet().stream().sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
				.limit(AVOID_PHRASE_LIMIT).map(java.util.Map.Entry::getKey).toList();
	}

	/** 새 문장의 구절이 avoidPhrases와 2개 이상 겹치거나, 같은 구절이 최근 카드 2개 이상에 이미 있으면 반복이다. */
	static boolean repeatsPhrases(String text, List<String> avoid, List<Set<String>> recent) {
		List<String> phrases = fourWordPhrases(text);
		long avoided = phrases.stream().distinct().filter(avoid::contains).count();
		if (avoided >= 2) {
			return true;
		}
		return phrases.stream().distinct().anyMatch(p -> recent.stream().filter(card -> card.contains(p)).count() >= 2);
	}

	/**
	 * 나열(NARRATION): 앞선 기록을 가리키는 말 뒤에 이번을 가리키는 말이 오는데 그 사이에 변화 서술어가 없거나,
	 * 변화 서술어 없이 두 절이 연결어미로만 이어진 문장이다. 두 기록을 나란히 놓았을 뿐 하나의 변화로 말하지 않았다.
	 */
	static boolean isNarration(String original) {
		// "오늘"의 "늘"이 변화 서술어로 잡히지 않게 뺀다.
		String text = original.replace("오늘", "금일");
		int earlier = -1;
		for (String marker : NARRATION_EARLIER) {
			int index = text.indexOf(marker);
			if (index >= 0 && (earlier < 0 || index < earlier)) {
				earlier = index;
			}
		}
		if (earlier >= 0) {
			int later = -1;
			for (String marker : NARRATION_LATER) {
				int index = text.indexOf(marker, earlier);
				if (index >= 0 && (later < 0 || index < later)) {
					later = index;
				}
			}
			// 변화 서술어는 두 표지 사이뿐 아니라 문장 끝("이전에 막혔던 전환이 이번엔 풀렸어요")에 올 수도 있어 표지 뒤 전체에서 찾는다.
			if (later > earlier && CHANGE_PREDICATES.stream().noneMatch(text.substring(earlier)::contains)) {
				return true;
			}
		}
		boolean changeExpression = CHANGE_PREDICATES.stream().anyMatch(text::contains)
				|| COMPARISON_FROM_TO.matcher(text).find();
		return !changeExpression && PARALLEL_CLAUSES.matcher(text + " ").find();
	}

	/** historyText가 null이면 "이전 기록과 실제 비교했는지" 검사를 건너뛴다(입력 전문이 없는 호출). */
	private ValidationOutcome validateOutcome(String rawJson, Set<Long> allowedHistoryIds, String model,
			Long recordId, String corpus, Set<Long> roadmapItemIds, AnalysisRecordInput record,
			AnalysisHobbyInput hobby, String historyText, RepeatContext repeat) {
		JsonNode node = aiResponseValidator.parse(rawJson);
		aiResponseValidator.requireFields(node, "title", "tags", "relatedRecordIds");

		String title = sanitizeTitle(node.path("title"));
		List<String> tags = sanitizeTags(node.path("tags"));
		List<Long> relatedRecordIds = sanitizeRelatedIds(node.path("relatedRecordIds"), allowedHistoryIds);
		// 비교할 이전 기록이 없을 때는 이 기록 자신이 근거가 될 수 있다(그래서 이 기록의 id도 허용한다).
		Set<Long> nextActionEvidenceIds = new LinkedHashSet<>(allowedHistoryIds);
		if (recordId != null) {
			nextActionEvidenceIds.add(recordId);
		}
		lastChangeDrop.remove();
		ChangeOutcome changeOutcome = sanitizeChange(node.path("change"), nextActionEvidenceIds, recordId, record, corpus,
				historyText, repeat, hobby);
		String changeDrop = changeOutcome.change() == null || changeOutcome.change().text() == null
				? lastChangeDrop.get() : null;
		lastChangeDrop.remove();

		// nextAction이 이상해도 나머지 결과는 살린다(전체 실패 금지).
		lastNextActionMeta.remove();
		lastNextActionDrop.remove();
		lastNextActionSoft.remove();
		StoredNextAction nextAction = sanitizeNextAction(node.path("nextAction"), nextActionEvidenceIds, corpus,
				recordId, record, hobby);
		String nextActionMeta = lastNextActionMeta.get();
		String nextActionDrop = nextAction == null ? lastNextActionDrop.get() : null;
		String nextActionSoft = nextAction == null ? null : lastNextActionSoft.get();
		lastNextActionSoft.remove();
		lastNextActionMeta.remove();
		lastNextActionDrop.remove();

		StoredRoadmapSuggestion suggestion = sanitizeRoadmapSuggestion(node.path("roadmapSuggestion"), roadmapItemIds,
				recordId);
		StoredAnalysis analysis = new StoredAnalysis(title, tags, relatedRecordIds, changeOutcome.change(), null, null,
				PROMPT_VERSION, model, nextAction, suggestion);
		return new ValidationOutcome(analysis, changeOutcome.supportIssue(), changeOutcome.evidenceId(),
				changeOutcome.overpraise(), changeOutcome.textIssue(), nextActionMeta, changeOutcome.styleRule(), nextActionDrop,
				changeDrop, nextActionSoft);
	}

	/** 입력으로 준 미완료 항목의 id만 받는다(남의 것·이미 체크한 것·지어낸 id는 버린다). 자동 체크는 하지 않는다. */
	private StoredRoadmapSuggestion sanitizeRoadmapSuggestion(JsonNode node, Set<Long> allowedItemIds, Long recordId) {
		if (node.isMissingNode() || node.isNull()) {
			return null;
		}
		JsonNode idNode = node.path("itemId");
		if (!idNode.isIntegralNumber() || !idNode.canConvertToLong() || !allowedItemIds.contains(idNode.asLong())) {
			log.warn("ROADMAP_SUGGESTION_DROPPED recordId={} raw={}", recordId, rawOf(node));
			return null;
		}
		return new StoredRoadmapSuggestion(idNode.asLong(), null);
	}

	private String sanitizeTitle(JsonNode titleNode) {
		if (!titleNode.isTextual()) {
			return null;
		}
		String title = titleNode.asText().trim();
		if (title.isEmpty() || title.length() > TITLE_MAX || containsForbiddenWord(title)) {
			return null;
		}
		return title;
	}

	private List<String> sanitizeTags(JsonNode tagsNode) {
		List<String> result = new ArrayList<>();
		if (!tagsNode.isArray()) {
			return result;
		}
		for (JsonNode tagNode : tagsNode) {
			if (!tagNode.isTextual()) {
				continue;
			}
			String tag = tagNode.asText().trim();
			if (tag.isEmpty() || tag.length() > TAG_MAX || containsForbiddenWord(tag)) {
				continue;
			}
			result.add(tag);
			if (result.size() == TAGS_MAX_COUNT) {
				break;
			}
		}
		return result;
	}

	private List<Long> sanitizeRelatedIds(JsonNode idsNode, Set<Long> allowedIds) {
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
			if (result.size() == RELATED_MAX_COUNT) {
				break;
			}
		}
		return result;
	}

	private static boolean isHardCode(String code) {
		return STYLE_RECORDING_ACT.equals(code) || STYLE_UNGROUNDED_STATE.equals(code) || STYLE_INPUT_ECHO.equals(code) || STYLE_DEMONSTRATIVE.equals(code) || STYLE_PREV_ONLY.equals(code) || SUPPORT_NUMBER.equals(code) || JOINT_JOY.equals(code) || PROGRESS_CLAIM.equals(code) || STYLE_META_PHRASE.equals(code) || STYLE_FEELING_NAME.equals(code) || STYLE_REPEAT_PHRASE.equals(code) || "FORBIDDEN".equals(code) || "LENGTH".equals(code) || "NUMBER".equals(code) || "TARGET_SWITCH".equals(code);
	}

	private ChangeOutcome sanitizeChange(JsonNode changeNode, Set<Long> allowedIds, Long recordId,
			AnalysisRecordInput record, String corpus, String historyText, RepeatContext repeat,
			AnalysisHobbyInput hobby) {
		if (changeNode.isMissingNode() || changeNode.isNull() || !changeNode.isObject()) {
			// 카드를 만들지 않겠다는 응답(NONE)이거나 형식이 틀린 응답이다. 근거 기록이 없어 문장을 붙일 수 없다.
			lastChangeDrop.set(changeNode.isObject() || changeNode.isMissingNode() || changeNode.isNull() ? "AI_NULL" : "DROPPED_FORMAT");
			return new ChangeOutcome(null, null, null, false, null, null);
		}
		// 근거 id가 틀리면 어느 문장도 화면에 낼 수 없으므로 통째로 버린다.
		JsonNode evidenceNode = changeNode.path("evidenceRecordId");
		if (!evidenceNode.canConvertToLong() || !allowedIds.contains(evidenceNode.asLong())) {
			log.warn("CHANGE_DROPPED recordId={} field=change|support reason=EVIDENCE length=- raw={}", recordId,
					rawOf(changeNode));
			lastChangeDrop.set("DROPPED_EVIDENCE");
			return new ChangeOutcome(null, null, null, false, null, null);
		}
		long evidenceId = evidenceNode.asLong();
		// 한쪽만 실패하면 그 필드만 버리고 나머지는 살린다.
		String text = sanitizeChangeField(changeNode.path("text"), "change", CHANGE_TEXT_MAX, recordId, false, record, corpus);
		String textDropCode = lastFieldCode.get();
		String textIssue = text == null && isHardCode(textDropCode) ? lastDropReason.get() : null;
		if (text != null && record != null && historyText != null
				&& (!hasValidComparison(text, record, historyText) || !changeGroundedInRecord(text, record, historyText))) {
			// 이전 기록과 같은 기준으로 비교한 문장이 아니면 달라진 점으로 내지 않는다(되풀이를 변화로 표시하지 않기 위해).
			log.warn("CHANGE_DROPPED recordId={} field=change reason=NO_COMPARISON length={}", recordId, text.length());
			text = null;
			textDropCode = "NO_COMPARISON";
		}
		if (text != null && isNarration(text)) {
			// 이전 기록과 이번 기록을 나란히 적기만 한 문장은 변화가 아니다. 재호출로 고치게 하고, 그래도 같으면 change를 비운다.
			log.warn("CHANGE_DROPPED recordId={} field=change reason={} length={}", recordId, STYLE_NARRATION, text.length());
			text = null;
			textDropCode = STYLE_NARRATION;
			textIssue = NARRATION_CORRECTION;
		}
		if (text == null) {
			lastChangeDrop.set(textDropCode != null ? "DROPPED_" + textDropCode : "AI_NULL");
		}
		JsonNode supportNode = changeNode.path("support");
		String support = sanitizeSupport(supportNode, recordId, record, corpus, historyText, hobby);
		String supportCode = lastFieldCode.get();
		String supportIssue = null;
		if (support != null && repeat != null
				&& repeatsPhrases(support, repeat.avoid(), repeat.recent())) {
			// 최근 카드와 같은 어구를 또 쓴 문장은 버린다(사용자 글은 로그에 남기지 않는다). 재호출 뒤에도 같으면 이 문장만 빠진다.
			log.warn("STYLE_VIOLATION recordId={} rule={}", recordId, STYLE_REPEAT_PHRASE);
			support = null;
			supportCode = STYLE_REPEAT_PHRASE;
			lastDropReason.set(REPEAT_CORRECTION);
		}
		if (support == null) {
			if (isHardCode(supportCode)) {
				supportIssue = lastDropReason.get();
			}
		}
		lastDropReason.remove();
		logSameEndingRun(recordId, text, support);
		if (support != null) {
			String rule = styleViolation(text, support);
			if (rule != null) {
				log.warn("STYLE_SOFT recordId={} rule={}", recordId, rule);
			}
		}
		if (text == null && support == null) {
			return new ChangeOutcome(null, supportIssue, evidenceId, false, textIssue, null);
		}
		// 코멘트(support)만 있는 카드는 화면에서 "응원 한마디"로 보인다. 카드 종류에 따라 문장을 달리 강제하지 않는다.
		String kind = text != null ? CARD_COMPARE : CARD_COMFORT;
		// 격식체(~습니다/~합니다)는 기존 단일 재호출 경로에 말투 교정으로 싣는다. 재호출 뒤에도 같으면 카드는 그대로 표시한다.
		String styleRule = isFormal(text) || isFormal(support) ? STYLE_FORMAL : null;
		return new ChangeOutcome(new StoredChange(text, evidenceId, support, kind), supportIssue, evidenceId, false,
				textIssue, styleRule);
	}

	/**
	 * change 유효 조건: 비교 표지(지난번·~보다·~에서 ~로·늘/줄/풀렸/더/덜)가 있고, 이전 기록에만 있는 값과 이번 기록에만 있는 값(숫자·낱말)을
	 * 함께 담아야 한다. 이전 기록이 없으면(historyText가 빔) 비교할 수 없으므로 유효하지 않다.
	 */
	static boolean hasValidComparison(String text, AnalysisRecordInput record, String historyText) {
		if (historyText == null || historyText.isBlank()) {
			return false;
		}
		boolean marker = COMPARISON_MARKERS.stream().anyMatch(text::contains) || COMPARISON_FROM_TO.matcher(text).find();
		if (!marker) {
			return false;
		}
		String current = (record.content() == null ? "" : record.content()) + " " + record.allNotesText();
		boolean previousValue = false;
		boolean currentValue = false;
		for (String token : meaningTokens(text)) {
			boolean inHistory = looseContains(historyText, token);
			boolean inCurrent = looseContains(current, token);
			previousValue |= inHistory && !inCurrent;
			currentValue |= inCurrent && !inHistory;
		}
		return previousValue && currentValue;
	}

	/**
	 * change의 근거 검사. 숫자가 있으면 현재 기록에도 숫자가 있고 이전·현재 양쪽 숫자가 각각 들어가야 하고, 현재 기록에 숫자도
	 * 나아진 점도 없으면 달라진 점으로 낼 근거가 없다(이전 기록 값을 끌어와 지어내는 문장을 막는다).
	 */
	static boolean changeGroundedInRecord(String text, AnalysisRecordInput record, String historyText) {
		String current = (record.content() == null ? "" : record.content()) + " " + record.allNotesText();
		List<Long> currentNumbers = numbersIn(current);
		boolean hasImprovement = record.improvement() != null && !record.improvement().isBlank();
		if (currentNumbers.isEmpty() && !hasImprovement) {
			return false;
		}
		List<Long> textNumbers = numbersIn(text);
		if (textNumbers.isEmpty()) {
			return true;
		}
		List<Long> historyNumbers = numbersIn(historyText);
		return !currentNumbers.isEmpty() && textNumbers.stream().anyMatch(historyNumbers::contains)
				&& textNumbers.stream().anyMatch(currentNumbers::contains);
	}

	private static boolean looseContains(String source, String token) {
		return source.contains(token) || (token.length() >= 3 && source.contains(token.substring(0, token.length() - 1)));
	}

	/** 조사·어미를 간이로 떼고 2글자 이상만 남긴 의미 단어들. */
	static List<String> meaningTokens(String sentence) {
		List<String> tokens = new ArrayList<>();
		for (String raw : sentence.split("[^\\p{L}\\p{N}]+")) {
			String token = raw;
			for (String ending : TOKEN_ENDINGS) {
				if (token.length() > ending.length() && token.endsWith(ending)) {
					token = token.substring(0, token.length() - ending.length());
					break;
				}
			}
			if (token.length() >= 2) {
				tokens.add(token);
			}
		}
		return tokens;
	}

	/** 문장의 숫자 중 기록 글(본문·막힌 점·나아진 점·이전 기록)과 시간에 없고 그 숫자들의 차·합도 아닌 것을 하나 돌려준다. 1·2는 검사하지 않는다. */
	static String unknownNumber(String value, String corpus, Integer minutes) {
		java.util.Set<Long> allowedSet = new java.util.LinkedHashSet<>(numbersIn(corpus));
		if (minutes != null) {
			allowedSet.add(minutes.longValue());
		}
		List<Long> allowed = new ArrayList<>(allowedSet);
		for (long number : numbersIn(value)) {
			if (number <= 2 || allowedSet.contains(number)) {
				continue;
			}
			boolean derived = false;
			for (int i = 0; i < allowed.size(); i++) {
				for (int j = i + 1; j < allowed.size(); j++) {
					if (allowed.get(i) + allowed.get(j) == number || Math.abs(allowed.get(i) - allowed.get(j)) == number) {
						derived = true;
					}
				}
			}
			if (!derived) {
				return String.valueOf(number);
			}
		}
		return null;
	}

	private static List<Long> numbersIn(String value) {
		List<Long> numbers = new ArrayList<>();
		java.util.regex.Matcher m = DIGITS.matcher(value);
		while (m.find()) {
			if (m.group().length() <= 9) {
				numbers.add(Long.parseLong(m.group()));
			}
		}
		return numbers;
	}

	/** 직전 sanitizeChangeField가 버린 이유를 교정 지시 문장으로 넘기는 용도(호출 스레드 안에서만 쓴다). */
	private final ThreadLocal<String> lastDropReason = new ThreadLocal<>();

	/** change가 통째로 null이 된 이유(AI_NULL·DROPPED_EVIDENCE 등). CHANGE_NULL 로그의 cause에 쓴다. */
	private final ThreadLocal<String> lastChangeDrop = new ThreadLocal<>();

	/** 직전 sanitizeChangeField가 버린 이유 코드(NUMBER·FORBIDDEN·LENGTH·STYLE 등). */
	private final ThreadLocal<String> lastFieldCode = new ThreadLocal<>();

	/** 직전 sanitizeNextAction이 부가 작업 낱말로 버린 제안의 낱말(없으면 null). 호출 스레드 안에서만 쓴다. */
	private final ThreadLocal<String> lastNextActionMeta = new ThreadLocal<>();

	/** 직전 sanitizeNextAction이 nextAction을 버린 이유(MISSING·RANGE·META 등). NEXT_ACTION_MISSING 로그의 cause에 쓴다. */
	private final ThreadLocal<String> lastNextActionDrop = new ThreadLocal<>();

	/** 직전 sanitizeNextAction이 통과시켰지만 기록에 없는 낱말(NO_INPUT_WORD)만 쓴 제안이면 그 이유. 단일 재호출에 한 번 싣는다. */
	private final ThreadLocal<String> lastNextActionSoft = new ThreadLocal<>();

	/**
	 * 하드 규칙(위반하면 null을 주고 재호출 대상): 형식·길이·금지어·대상 전환 서술(change)·기록에 없는 숫자·재진술(support).
	 * 그 밖의 말투·인정 규칙은 소프트라서 STYLE_SOFT 로그만 남기고 글은 그대로 통과시킨다.
	 */
	private String sanitizeChangeField(JsonNode node, String field, int maxLength, Long recordId, boolean requireWarm,
			AnalysisRecordInput record, String corpus) {
		lastDropReason.remove();
		lastFieldCode.remove();
		if (node.isMissingNode() || node.isNull()) {
			return null;
		}
		if (!node.isTextual()) {
			return dropField(recordId, field, "FORMAT", node, -1, field + "가 문자열이 아님");
		}
		String value = node.asText().trim();
		if (value.isEmpty()) {
			return dropField(recordId, field, "EMPTY", node, 0, field + "가 비어 있음");
		}
		if (value.length() > maxLength) {
			return dropField(recordId, field, "LENGTH", node, value.length(), field + "가 " + maxLength + "자를 넘음");
		}
		if (containsForbiddenWord(countComparisonAllowed(value))) {
			return dropField(recordId, field, "FORBIDDEN", node, value.length(), "능력 단정·과장·점수화·단정적 예측 표현을 씀");
		}
		if ("change".equals(field) && TARGET_SWITCH.matcher(value).find()) {
			return dropField(recordId, field, "TARGET_SWITCH", node, value.length(), TARGET_SWITCH_CORRECTION);
		}
		if (record != null && corpus != null) {
			String unknown = unknownNumber(value, corpus, record.minutes());
			if (unknown != null) {
				return dropField(recordId, field, "NUMBER", node, value.length(), NUMBER_CORRECTION + "(" + unknown + ")");
			}
		}
		if (requireWarm && (RECORDING_ACT.matcher(value).find() || value.contains("기록"))) {
			log.warn("STYLE_VIOLATION recordId={} field={} rule={}", recordId, field, STYLE_RECORDING_ACT);
			return dropField(recordId, field, STYLE_RECORDING_ACT, node, value.length(), RECORDING_ACT_CORRECTION);
		}
		if (requireWarm && record != null) {
			String echoed = echoedInput(value, record);
			if (echoed != null) {
				log.warn("STYLE_VIOLATION recordId={} field={} rule={}", recordId, field, STYLE_INPUT_ECHO);
				return dropField(recordId, field, STYLE_INPUT_ECHO, node, value.length(), INPUT_ECHO_CORRECTION);
			}
			if (META_PHRASE.matcher(value).find()) {
				log.warn("STYLE_VIOLATION recordId={} field={} rule={}", recordId, field, STYLE_META_PHRASE);
				return dropField(recordId, field, STYLE_META_PHRASE, node, value.length(), META_PHRASE_CORRECTION);
			}
			if (quotedFeelingName(value, record) != null) {
				log.warn("STYLE_VIOLATION recordId={} field={} rule={}", recordId, field, STYLE_FEELING_NAME);
				return dropField(recordId, field, STYLE_FEELING_NAME, node, value.length(), FEELING_NAME_CORRECTION);
			}
		}
		if (record != null) {
			// 기록 글에 없는 상태(힘든·피곤·지친·막막·졸린 등)를 단정한 문장은 재호출로 고치게 한다. 감정 이름·방향은 근거가 아니다.
			String state = ungroundedState(value, record);
			if (state != null) {
				log.warn("STYLE_VIOLATION recordId={} field={} rule={}", recordId, field, STYLE_UNGROUNDED_STATE);
				return dropField(recordId, field, STYLE_UNGROUNDED_STATE, node, value.length(), UNGROUNDED_STATE_CORRECTION);
			}
		}
		// 소프트 규칙: 로그만 남기고 통과시킨다(재호출·대체 문장에 쓰지 않는다).
		// "좋아 보여요"처럼 따뜻한 표현 안에 든 "보여요"는 관찰체로 보지 않는다.
		String styleTarget = value;
		for (String warm : WARM_PHRASES) {
			styleTarget = styleTarget.replace(warm, "");
		}
		if (requireWarm && (EMPHASIS_WORDS.stream().anyMatch(value::contains) || EMPHASIS_CHAM.matcher(value).find())) {
			softRule(recordId, field, "EMPHASIS");
		}
		final String checkedForStyle = styleTarget;
		if (REPORT_STYLE_PHRASES.stream().anyMatch(checkedForStyle::contains)) {
			softRule(recordId, field, "REPORT_STYLE");
		}
		if (ungroundedStem(value, record) != null) {
			softRule(recordId, field, "UNGROUNDED");
		}
		return value;
	}

	/**
	 * support는 문장마다 따로 검사해 위반한 문장만 버리고 나머지는 남긴다(한 문장 때문에 코멘트 전체가 사라지지 않게).
	 * 남은 문장이 없을 때만 null이고, 그때는 첫 위반 이유가 재호출 교정에 쓰인다. 길이 한도는 전체 기준이다.
	 */
	private String sanitizeSupport(JsonNode node, Long recordId, AnalysisRecordInput record, String corpus,
			String historyText, AnalysisHobbyInput hobby) {
		if (!node.isTextual() || node.asText().trim().length() > SUPPORT_TEXT_MAX) {
			return sanitizeChangeField(node, "support", SUPPORT_TEXT_MAX, recordId, true, record, corpus);
		}
		List<String> sentences = splitSentences(node.asText().trim());
		if (sentences.isEmpty()) {
			return sanitizeChangeField(node, "support", SUPPORT_TEXT_MAX, recordId, true, record, corpus);
		}
		String hobbyText = hobby == null ? "" : orEmpty(hobby.name()) + " " + orEmpty(hobby.goal());
		List<String> kept = new ArrayList<>();
		String firstCode = null;
		String firstReason = null;
		for (String sentence : sentences) {
			String ok = sanitizeChangeField(com.fasterxml.jackson.databind.node.TextNode.valueOf(sentence), "support",
					SUPPORT_TEXT_MAX, recordId, true, record, corpus);
			if (ok != null && record != null && prevOnlyToken(ok, record, historyText, hobbyText) != null) {
				log.warn("STYLE_VIOLATION recordId={} field=support rule={} raw={}", recordId, STYLE_PREV_ONLY, ok);
				lastFieldCode.set(STYLE_PREV_ONLY);
				lastDropReason.set(PREV_ONLY_CORRECTION);
				ok = null;
			}
			String safety = ok == null || record == null ? null : supportSafetyViolation(ok, record, historyText);
			if (safety != null) {
				log.warn("SUPPORT_SENTENCE_DROPPED recordId={} reason={} raw={}", recordId, safety, ok);
				lastFieldCode.set(safety);
				lastDropReason.set(safetyCorrection(safety));
				ok = null;
			}
			if (ok != null) {
				kept.add(ok);
			} else if (firstCode == null) {
				firstCode = lastFieldCode.get();
				firstReason = lastDropReason.get();
			}
		}
		if (kept.isEmpty()) {
			lastFieldCode.set(firstCode);
			lastDropReason.set(firstReason);
			return null;
		}
		if (kept.size() == 1 && sentences.size() > 1 && !kept.get(0).equals(sentences.get(0))
				&& DEMONSTRATIVE_START.matcher(kept.get(0)).find()) {
			// 앞 문장이 빠져 지시어로 시작하는 단독 문장이 남으면 뜻이 이어지지 않으므로 기존 단일 재호출로 다시 받는다.
			log.warn("STYLE_VIOLATION recordId={} field=support rule={}", recordId, STYLE_DEMONSTRATIVE);
			lastFieldCode.set(STYLE_DEMONSTRATIVE);
			lastDropReason.set(DEMONSTRATIVE_CORRECTION);
			return null;
		}
		if (kept.size() < sentences.size()) {
			log.warn("SUPPORT_SENTENCE_DROPPED recordId={} kept={}/{} firstRule={}", recordId, kept.size(), sentences.size(), firstCode);
		}
		lastFieldCode.remove();
		lastDropReason.remove();
		return String.join(" ", kept);
	}

	static final String SUPPORT_NUMBER = "SUPPORT_NUMBER";
	static final String JOINT_JOY = "JOINT_JOY";
	static final String PROGRESS_CLAIM = "PROGRESS_CLAIM";
	private static final java.util.regex.Pattern JOINT_JOY_PATTERN = java.util.regex.Pattern.compile("(함께|같이) ?기(뻐|쁘|쁜)");
	private static final java.util.regex.Pattern PROGRESS_ADVERB = java.util.regex.Pattern.compile("조금씩|점점|차츰|갈수록");
	private static final java.util.regex.Pattern PROGRESS_FORM = java.util.regex.Pattern.compile("고 있|가고 있|아가고|어가고|나아지|늘고|늘어");

	/**
	 * 코멘트 문장이 틀린 말을 하는지 보는 안전장치. 내용 규칙이 아니라 숫자 되풀이, AI가 함께했다는 말, 근거 없는 진전 판정만
	 * 막는다. 걸리면 그 문장만 버린다.
	 */
	static String supportSafetyViolation(String sentence, AnalysisRecordInput record, String historyText) {
		if (sentence.chars().anyMatch(c -> c >= '0' && c <= '9')) {
			return SUPPORT_NUMBER;
		}
		if (JOINT_JOY_PATTERN.matcher(sentence).find()) {
			return JOINT_JOY;
		}
		boolean improvementBlank = record.improvement() == null || record.improvement().isBlank();
		boolean numericComparison = historyText != null && !historyText.isBlank()
				&& !numbersIn(orEmpty(record.content()) + " " + record.allNotesText()).isEmpty() && !numbersIn(historyText).isEmpty();
		if (improvementBlank && !numericComparison && PROGRESS_ADVERB.matcher(sentence).find()
				&& PROGRESS_FORM.matcher(sentence).find()) {
			return PROGRESS_CLAIM;
		}
		return null;
	}

	static String safetyCorrection(String code) {
		return switch (code) {
			case SUPPORT_NUMBER -> "코멘트에 숫자를 쓰지 않아요. 숫자·횟수를 되풀이하지 말고 마음에 닿는 말만 건네요";
			case JOINT_JOY -> "'함께 기뻐요' 같은 AI가 함께했다는 표현은 쓰지 않아요";
			default -> "나아진 점이나 수치 비교가 기록에 없으면 '조금씩 ~고 있어요'처럼 나아지고 있다고 말하지 않아요";
		};
	}

	static final String STYLE_PREV_ONLY = "PREV_ONLY";
	static final String PREV_ONLY_CORRECTION = "지난 기록에만 있던 말을 끌어오지 않고 이번 기록에 나온 말로만 써요";

	/** 이전 기록에는 있고 이번 기록(내용·막힌 점·나아진 점)과 분야에는 없는 3글자 이상 낱말을 문장이 쓰면 그 낱말을 준다. */
	static String prevOnlyToken(String sentence, AnalysisRecordInput record, String historyText, String hobbyText) {
		if (historyText == null || historyText.isBlank()) {
			return null;
		}
		String current = orEmpty(record.content()) + " " + record.allNotesText() + " " + orEmpty(hobbyText);
		for (String token : meaningTokens(sentence)) {
			if (token.length() >= 3 && looseContains(historyText, token) && !looseContains(current, token)) {
				return token;
			}
		}
		return null;
	}

	private static String orEmpty(String value) {
		return value == null ? "" : value;
	}

	/** 마침표·물음표·느낌표 뒤(공백 또는 끝)에서 문장을 자른다. 구두점은 문장에 남긴다. */
	static List<String> splitSentences(String text) {
		List<String> result = new ArrayList<>();
		for (String part : text.split("(?<=[.!?。])\\s+")) {
			if (!part.isBlank()) {
				result.add(part.trim());
			}
		}
		return result;
	}

	private void softRule(Long recordId, String field, String rule) {
		log.warn("STYLE_SOFT recordId={} field={} rule={}", recordId, field, rule);
	}

	/** 성취형 판정: (막힌 점이 있고 감정 방향이 좋음) 또는 (본문에 극복 표현). 감정 방향이 힘듦이면 어느 쪽이든 성취형이 아니다(위로형 유지). */
	static boolean isAchievement(String content, String difficulty, String feelingDirection) {
		return isAchievement(content, null, difficulty, feelingDirection);
	}

	/**
	 * 성취형 판정(감정 방향이 힘듦이면 어느 쪽이든 아니다): ① 나아진 점(improvement)을 적었다 ② 본문에 극복 표현이 있다
	 * ③ 옛 한 칸 메모(legacyNote)가 있고 감정 방향이 좋음(옛 기록은 기존 규칙 그대로). 막힌 점만 적은 두 칸 기록은 성취형이 아니다.
	 */
	static boolean isAchievement(String content, String improvement, String legacyNote, String feelingDirection) {
		if ("HARD".equals(feelingDirection)) {
			return false;
		}
		if (improvement != null && !improvement.isBlank()) {
			return true;
		}
		boolean hasLegacyNote = legacyNote != null && !legacyNote.isBlank();
		if (hasLegacyNote && "GOOD".equals(feelingDirection)) {
			return true;
		}
		return content != null && OVERCOME_PHRASES.stream().anyMatch(content::contains);
	}

	/** value에 쓰인 UNGROUNDED_STEMS 중 이번 기록 본문·막힌 점에 없는 것을 하나 돌려준다(없으면 null, record가 없으면 검사 안 함). */
	private static String ungroundedStem(String value, AnalysisRecordInput record) {
		if (record == null) {
			return null;
		}
		String source = (record.content() == null ? "" : record.content()) + " " + record.allNotesText();
		for (String stem : UNGROUNDED_STEMS) {
			if (value.contains(stem) && !source.contains(stem)) {
				return stem;
			}
		}
		return null;
	}

	/** 같은 끝맺음("~네요.")이 연속 3문장 이상이면 읽기 단조롭다는 로그만 남긴다(버리지 않는다). */
	private void logSameEndingRun(Long recordId, String text, String support) {
		List<String> endings = new ArrayList<>();
		for (String part : new String[] {text, support}) {
			if (part == null) {
				continue;
			}
			for (String sentence : part.split("(?<=[.!?])\\s*")) {
				String core = sentence.replaceAll("[.!?\\s]+$", "");
				if (core.length() >= 2) {
					endings.add(core.substring(core.length() - 2));
				}
			}
		}
		int run = 1;
		for (int i = 1; i < endings.size(); i++) {
			run = endings.get(i).equals(endings.get(i - 1)) ? run + 1 : 1;
			if (run >= 3) {
				log.warn("STYLE_SOFT recordId={} reason=SAME_ENDING ending={} run={}", recordId, endings.get(i), run);
				return;
			}
		}
	}

	/** 말투 규칙 위반 이름(NERYO·COMMA·REPEAT) 중 첫 번째를 준다. 없으면 null. text는 null일 수 있다. */
	static String styleViolation(String text, String support) {
		List<String> sentences = new ArrayList<>();
		for (String part : new String[] {text, support}) {
			if (part == null) {
				continue;
			}
			for (String s : part.split("(?<=[.!?])\\s*")) {
				String core = s.replaceAll("[.!?\\s]+$", "");
				if (!core.isEmpty()) {
					sentences.add(core);
				}
			}
		}
		if (sentences.stream().filter(s -> s.endsWith("네요")).count() >= 2) {
			return STYLE_NERYO;
		}
		if (support != null && countOf(support, "다니") >= 2) {
			return STYLE_DANI;
		}
		for (String core : sentences) {
			if (core.length() <= 7 && WARM_STRONG.stream().anyMatch(core::contains)) {
				return STYLE_COMMA;
			}
			String[] clauses = core.split("\\s*,\\s*");
			for (int i = 1; i < clauses.length; i++) {
				String before = clauses[i - 1];
				String after = clauses[i];
				if (WARM_STRONG.stream().anyMatch(before::contains) && WARM_STRONG.stream().anyMatch(after::contains)) {
					return STYLE_COMMA;
				}
			}
		}
		if (text != null && support != null) {
			java.util.Set<String> inText = numbersOf(text);
			inText.retainAll(numbersOf(support));
			if (!inText.isEmpty()) {
				return STYLE_REPEAT;
			}
		}
		return null;
	}

	private static int countOf(String value, String part) {
		int count = 0;
		for (int i = value.indexOf(part); i >= 0; i = value.indexOf(part, i + part.length())) {
			count++;
		}
		return count;
	}

	private static java.util.Set<String> numbersOf(String value) {
		java.util.Set<String> numbers = new java.util.LinkedHashSet<>();
		java.util.regex.Matcher m = SMALL_NUMBER.matcher(value);
		while (m.find()) {
			numbers.add(m.group());
		}
		return numbers;
	}

	static String styleCorrection(String rule) {
		return switch (rule) {
			case STYLE_NERYO -> "'~네요'로 끝나는 문장이 카드 전체에 2개 이상이에요. ~셨군요·~이에요·~해요·~겠어요·~죠처럼 어미를 섞고 ~네요는 1번만 써요";
			case STYLE_FORMAL -> "격식체(~습니다·~합니다)로 끝난 문장이 있어요. 사용자에게 말을 거는 해요체(~해요·~이에요·~셨군요·~죠)로 써요";
			case STYLE_DANI -> "support에 '~다니'가 2번 이상이에요. '~다니'는 한 번만 쓰고 사실은 한 문장에 하나만 써요";
			case STYLE_COMMA -> "칭찬 단어를 쉼표로 잇거나 단독 문장으로 쓰지 말고 구체적 사실을 짚은 같은 문장 안에서 풀어 써요";
			default -> "change와 support에 같은 숫자를 쓰지 말고 한쪽은 의미를 바꿔 말해요";
		};
	}

	private String dropField(Long recordId, String field, String reason, JsonNode node, int length, String correction) {
		droppedField(recordId, field, reason, node, length);
		lastDropReason.set(correction);
		lastFieldCode.set(reason);
		return null;
	}

	/** raw는 앞 150자만 남긴다(사용자 글 전체를 로그에 남기지 않기 위해). */
	private void droppedField(Long recordId, String field, String reason, JsonNode node, int length) {
		String raw = node.toString();
		log.warn("CHANGE_DROPPED recordId={} field={} reason={} length={} raw={}", recordId, field, reason, length,
				raw.length() > 150 ? raw.substring(0, 150) : raw);
	}

	/**
	 * 하드 검사(형식·길이·분 범위·금지어·재촉어·남의 기록 id)에 걸리면 nextAction만 버리고, 근거 id가 없거나
	 * 입력에 없으면 "이 기록"으로 대체한다. 구체성 검사는 기본적으로 로그만 남기고 통과시킨다. 버릴 때마다
	 * NEXT_ACTION_DROPPED 로그로 이유를 남겨 어디서 막히는지 운영에서 볼 수 있게 한다.
	 */
	private StoredNextAction sanitizeNextAction(JsonNode actionNode, Set<Long> allowedIds, String corpus,
			Long recordId, AnalysisRecordInput record, AnalysisHobbyInput hobby) {
		if (actionNode.isMissingNode() || actionNode.isNull()) {
			return dropped(recordId, "MISSING", actionNode);
		}
		if (!actionNode.isObject()) {
			return dropped(recordId, "PARSE", actionNode);
		}
		JsonNode textNode = actionNode.path("text");
		JsonNode minutesNode = actionNode.path("minutes");
		JsonNode reasonNode = actionNode.path("reason");
		if (!textNode.isTextual() || !minutesNode.isIntegralNumber() || !minutesNode.canConvertToInt()
				|| !(reasonNode.isTextual() || reasonNode.isMissingNode() || reasonNode.isNull())) {
			return dropped(recordId, "FIELD", actionNode);
		}
		String text = textNode.asText().trim();
		String trimmed = TIME_PREFIX.matcher(text).replaceFirst("").trim();
		if (!trimmed.isEmpty() && !trimmed.equals(text)) {
			log.info("NEXT_ACTION_TRIMMED recordId={}", recordId);
			text = trimmed;
		}
		// reason은 부가 설명이라 없거나 비어 있어도 카드는 살린다(화면은 reason 없이 분만 보여 준다).
		String reason = reasonNode.isTextual() ? reasonNode.asText().trim() : "";
		int minutes = minutesNode.asInt();
		String softCode = null;
		java.util.regex.Matcher said = TEXT_MINUTES.matcher(text);
		if (said.find()) {
			int stated = Integer.parseInt(said.group(1));
			if (stated >= NEXT_ACTION_MIN_MINUTES && stated <= NEXT_ACTION_MAX_MINUTES) {
				// 글에 적힌 "N분"을 기준으로 minutes를 맞춘다(재호출 없이 보정).
				if (stated != minutes) {
					log.info("NEXT_ACTION_MINUTES_SYNCED recordId={}", recordId);
					minutes = stated;
				}
			} else {
				// 글은 자르지 않는다. 단일 재호출로 고치게 하고, 그래도 남으면 글은 그대로 두고 minutes만 5~10으로 맞춘다.
				softCode = "MINUTES_RANGE";
				minutes = Math.max(NEXT_ACTION_MIN_MINUTES, Math.min(NEXT_ACTION_MAX_MINUTES, minutes));
				log.info("NEXT_ACTION_MINUTES_CLAMPED recordId={}", recordId);
			}
		}
		if (minutes < NEXT_ACTION_MIN_MINUTES || minutes > NEXT_ACTION_MAX_MINUTES) {
			return dropped(recordId, "RANGE", actionNode);
		}
		if (text.isEmpty() || text.length() > NEXT_ACTION_TEXT_MAX) {
			return dropped(recordId, "LENGTH", actionNode, "text=" + text.length() + "/" + NEXT_ACTION_TEXT_MAX);
		}
		if (reason.length() > NEXT_ACTION_REASON_MAX) {
			// reason은 부가 설명이라 카드를 버리지 않고 reason만 줄인다(자를 곳이 없으면 비운다).
			reason = trimReason(reason);
			log.info("NEXT_ACTION_TRIMMED recordId={} field=reason", recordId);
		}
		if (isForbiddenWording(text) || isForbiddenWording(reason)) {
			return dropped(recordId, "FORBIDDEN", actionNode);
		}
		String meta = metaWord(text, record, hobby);
		if (meta != null) {
			// 버리는 로그는 재호출 결과까지 본 뒤 analyze()가 남긴다.
			lastNextActionMeta.set(meta);
			lastNextActionDrop.set("META");
			return null;
		}
		if (record != null && minutes > NEXT_ACTION_MIN_MINUTES && isLowCondition(record)) {
			log.warn("NEXT_ACTION_SOFT recordId={} reason=LOAD minutes={}", recordId, minutes);
		}

		JsonNode evidenceNode = actionNode.path("evidenceRecordId");
		Long evidenceId = evidenceNode.isIntegralNumber() && evidenceNode.canConvertToLong() ? evidenceNode.asLong()
				: null;
		if (evidenceId != null && !allowedIds.contains(evidenceId)) {
			if (isOtherUsersRecord(evidenceId, recordId)) {
				return dropped(recordId, "EVIDENCE", actionNode);
			}
			evidenceId = null;
		}
		if (evidenceId == null) {
			if (recordId == null) {
				return dropped(recordId, "EVIDENCE", actionNode);
			}
			log.info("NEXT_ACTION_EVIDENCE_SUBSTITUTED recordId={}", recordId);
			evidenceId = recordId;
		}

		if (corpus != null) {
			String soft = GENERIC_PHRASES.stream().anyMatch(text::contains) ? "GENERIC"
					: !InputWords.mentions(text, corpus) || unknownLatinWord(text, corpus) != null ? "NO_INPUT_WORD" : null;
			if (soft != null) {
				if (strictSpecificity) {
					return dropped(recordId, soft, actionNode);
				}
				log.warn("NEXT_ACTION_SOFT recordId={} reason={} raw={}", recordId, soft, rawOf(actionNode));
				if (softCode == null) {
					softCode = soft;
				}
			}
		}
		if (softCode == null && UNITLESS_NUMBER.matcher(text).find()) {
			softCode = "UNITLESS_NUMBER";
		}
		if (softCode != null) {
			lastNextActionSoft.set(softCode);
		}
		return new StoredNextAction(text, minutes, null, reason.isEmpty() ? null : reason, evidenceId);
	}

	private StoredNextAction dropped(Long recordId, String reason, JsonNode actionNode) {
		return dropped(recordId, reason, actionNode, "-");
	}

	/** 앞 40자 안에서 마지막 문장 경계(마침표·쉼표·"해서" 등)까지만 남긴다. 경계가 없으면 빈 문자열. */
	private static String trimReason(String reason) {
		String head = reason.substring(0, NEXT_ACTION_REASON_TARGET);
		int cut = -1;
		for (String boundary : List.of(".", ",", "!", "?", "。")) {
			cut = Math.max(cut, head.lastIndexOf(boundary));
		}
		int end = cut;
		for (String connective : List.of("해서", "어서", "아서", "라서", "여서")) {
			int index = head.lastIndexOf(connective);
			if (index >= 0) {
				end = Math.max(end, index + connective.length());
			}
		}
		if (end < 2) {
			return "";
		}
		return head.substring(0, end).replaceAll("[\\s,]+$", "").trim();
	}

	/**
	 * text에 부가 작업 낱말이 있고, 이번 기록 본문·막힌 점·분야 이름·목표에 그 낱말의 어간이 없으면 그 낱말을 준다.
	 * 기록·분야에 이미 있는 행동(예: 분야가 일기 쓰기)은 부가 작업이 아니라 활동 자체라서 통과시킨다. record가 없으면 검사하지 않는다.
	 */
	private static String metaWord(String text, AnalysisRecordInput record, AnalysisHobbyInput hobby) {
		if (record == null) {
			return null;
		}
		String source = nullSafe(record.content()) + " " + record.allNotesText() + " "
				+ (hobby == null ? "" : nullSafe(hobby.name()) + " " + nullSafe(hobby.goal()));
		// "적어도"는 "적어 보기"가 아니라 정도 표현이다.
		String target = text.replace("적어도", "");
		for (String word : NEXT_ACTION_META_WORDS) {
			if (!target.contains(word)) {
				continue;
			}
			String stem = word.equals("기록해") ? "기록" : word;
			if (!source.contains(stem)) {
				return word;
			}
		}
		return null;
	}

	private static boolean isLowCondition(AnalysisRecordInput record) {
		return "HARD".equals(record.feelingDirection())
				|| LOW_CONDITION_WORDS.stream().anyMatch(record.hardText()::contains);
	}

	/**
	 * "무거운" 기록: 감정 방향이 힘듦이거나 어려움이 적혀 있다. 옛 한 칸 메모는 있기만 하면 무겁게 보고(기존 규칙),
	 * 두 칸 기록은 막힌 점이 피곤·졸림·바쁨 같은 컨디션일 때만 무겁게 본다(막힌 점만 있고 감정이 좋으면 평범한 기록).
	 */
	private static boolean isHeavy(AnalysisRecordInput record) {
		if ("HARD".equals(record.feelingDirection())) {
			return true;
		}
		if (record.note() != null && !record.note().isBlank()) {
			return true;
		}
		return LOW_CONDITION_WORDS.stream().anyMatch(nullSafe(record.difficulty())::contains);
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}

	private static String nullSafe(String value) {
		return value == null ? "" : value;
	}

	/** detail은 어느 필드가 몇 자였는지 같은 보충(없으면 "-"). */
	private StoredNextAction dropped(Long recordId, String reason, JsonNode actionNode, String detail) {
		lastNextActionDrop.set(reason);
		log.warn("NEXT_ACTION_DROPPED recordId={} reason={} detail={} raw={}", recordId, reason, detail,
				rawOf(actionNode));
		return null;
	}

	private String rawOf(JsonNode node) {
		String raw = node.isMissingNode() ? "" : node.toString();
		return raw.length() > RAW_LOG_MAX ? raw.substring(0, RAW_LOG_MAX) : raw;
	}

	/** 입력에 없는 id가 실제로 다른 사용자의 기록이면 true(그 경우는 대체하지 않고 버린다). */
	private boolean isOtherUsersRecord(Long evidenceId, Long recordId) {
		if (recordId == null) {
			return false;
		}
		Long ownerId = activityRecordRepository.findById(recordId).map(ActivityRecord::getUserId).orElse(null);
		return activityRecordRepository.findById(evidenceId)
				.map(other -> ownerId == null || !other.getUserId().equals(ownerId)).orElse(false);
	}

	private boolean isForbiddenWording(String text) {
		return containsForbiddenWord(text) || URGENCY_WORDS.stream().anyMatch(text::contains);
	}

	private String corpusOf(Hobby hobby, ActivityRecord record, List<ActivityRecord> history) {
		StringBuilder corpus = new StringBuilder();
		corpus.append(hobby.getName()).append(' ').append(nullToEmpty(hobby.getGoal())).append(' ')
				.append(record.getContent()).append(' ').append(nullToEmpty(record.getDifficulty())).append(' ')
				.append(nullToEmpty(record.getImprovement()));
		for (ActivityRecord item : history) {
			corpus.append(' ').append(item.getContent()).append(' ').append(nullToEmpty(item.getDifficulty())).append(' ')
					.append(nullToEmpty(item.getImprovement()));
		}
		return corpus.toString();
	}

	private String nullToEmpty(String value) {
		return value == null ? "" : value;
	}

	private String feelingDirectionOf(ActivityRecord record) {
		if (record.getFeeling() == null) {
			return record.getFeelingDirection();
		}
		return switch (record.getFeeling()) {
			case PROUD, RELIEVED -> "GOOD";
			case NEUTRAL -> "NEUTRAL";
			case STUCK -> "HARD";
		};
	}

	/** AI가 읽기 좋게 기본 감정은 한글 이름으로, 직접 추가한 감정은 이름 그대로 넘긴다(자료로만 쓰인다). */
	private String feelingText(ActivityRecord record) {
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

	static final String STYLE_UNGROUNDED_STATE = "UNGROUNDED_STATE";
	static final String STYLE_INPUT_ECHO = "INPUT_ECHO";
	static final String STYLE_META_PHRASE = "META_PHRASE";
	static final String STYLE_FEELING_NAME = "FEELING_NAME";
	static final String INPUT_ECHO_CORRECTION = "사용자가 쓴 숫자·구절을 그대로 다시 말하지 않고 그 기록이 보여 주는 뜻을 새 말로 써요";
	static final String META_PHRASE_CORRECTION = "'이 기록은'·'이 기록에' 같은 말과 '당신' 호칭을 쓰지 않아요";
	static final String FEELING_NAME_CORRECTION = "감정 이름을 따옴표나 '~이라고'로 명사 그대로 인용하지 말고, 마음을 알아주는 말(형용사·높임 활용)로 건네요";
	/** 코멘트가 자기 자신을 가리키는 메타 표현과 호칭. */
	static final java.util.regex.Pattern META_PHRASE = java.util.regex.Pattern.compile("이 기록|당신");

	/**
	 * 문장이 기록 글(내용·막힌 점·나아진 점)의 숫자를 두 개 이상 다시 읽거나(15번 중 9번처럼) 15글자 이상 연속으로 같은 구절을
	 * 되풀이하면 그 조각을 준다. 숫자 하나와 활동·상황·낱말을 짚는 것은 허용한다.
	 */
	static String echoedInput(String value, AnalysisRecordInput record) {
		String source = (record.content() == null ? "" : record.content()) + " " + record.allNotesText();
		List<Long> sourceNumbers = numbersIn(source);
		java.util.Set<Long> echoed = new java.util.LinkedHashSet<>();
		for (long number : numbersIn(value)) {
			if (number > 2 && sourceNumbers.contains(number)) {
				echoed.add(number);
			}
		}
		if (echoed.size() >= 2) {
			return echoed.toString();
		}
		String compact = value.replaceAll("\\s+", "");
		String sourceCompact = source.replaceAll("\\s+", "");
		for (int i = 0; i + ECHO_PHRASE_LENGTH <= compact.length(); i++) {
			if (sourceCompact.contains(compact.substring(i, i + ECHO_PHRASE_LENGTH))) {
				return compact.substring(i, i + ECHO_PHRASE_LENGTH);
			}
		}
		return null;
	}

	static final int ECHO_PHRASE_LENGTH = 15;
	/** 앞 문장이 사라진 채 남으면 뜻이 이어지지 않는 지시어 시작. */
	static final java.util.regex.Pattern DEMONSTRATIVE_START = java.util.regex.Pattern
			.compile("^(그 |그런|그래서|그러|그리고|그때|이 |이런|이전에|이후|이어서)");
	static final String STYLE_DEMONSTRATIVE = "DEMONSTRATIVE";
	static final String DEMONSTRATIVE_CORRECTION = "코멘트가 앞 문장 없이도 뜻이 통하게, 지시어(그·이·이전에)로 시작하지 않는 2문장으로 써요";

	/**
	 * 감정 이름을 명사 그대로 인용하는 형태만 막는다: 따옴표로 감싼 감정어('답답함'), 감정 명사 + 을/를/이라고/이라는.
	 * "답답하셨겠어요", "답답한 마음", "개운한 마음" 같은 건네는 형태(형용사·높임 활용)는 사용자가 고른 감정을 마음 알아주기에
	 * 쓰는 것이라 허용한다.
	 */
	private static final java.util.regex.Pattern FEELING_NOUN_QUOTE = java.util.regex.Pattern.compile(
			"[\"'‘“]\s*(?:답답|뿌듯|개운|후련|홀가분)[가-힣]{0,3}\s*[\"'’”]|(?:답답|뿌듯|개운|후련|홀가분)함(?:을|를|이라고|이라는|이란|라고|이라 )");

	/** 감정 이름을 명사로 인용했으면 그 조각을 준다. */
	static String quotedFeelingName(String value, AnalysisRecordInput record) {
		java.util.regex.Matcher m = FEELING_NOUN_QUOTE.matcher(value);
		return m.find() ? m.group() : null;
	}

	/** 감정을 상대에게 건네는 형태(답답하셨겠어요·답답한 마음 등)가 들어 있는지. EV1 집계용. */
	static boolean addressesFeeling(String value) {
		return java.util.regex.Pattern.compile("(?:답답|뿌듯|개운|후련|홀가분|힘들|힘드|피곤|지치|지친|막막|속상|아쉬)(?:하시|하셨|한 마음|한 기분|하실|해서|하지|하죠)|마음").matcher(value).find();
	}

	private static final java.util.regex.Pattern LATIN_OR_NUMBER_WORD = java.util.regex.Pattern
			.compile("(?<![A-Za-z0-9])[A-Za-z][A-Za-z0-9#]*|(?<![A-Za-z0-9])\\d+(?!\\d|\\s?(?:분|번|bpm|%|[A-Za-z]))");

	/** nextAction 글의 영문·숫자 낱말(코드명 등) 중 입력 글(분야·목표·기록)에 없는 것을 하나 준다. 분·번·bpm·%가 붙은 숫자와 bpm은 뺀다. */
	static String unknownLatinWord(String text, String corpus) {
		java.util.regex.Matcher m = LATIN_OR_NUMBER_WORD.matcher(text);
		while (m.find()) {
			String word = m.group();
			if (word.equalsIgnoreCase("bpm")) {
				continue;
			}
			if (!java.util.regex.Pattern.compile("(?<![A-Za-z0-9#])" + java.util.regex.Pattern.quote(word) + "(?![A-Za-z0-9#])", java.util.regex.Pattern.CASE_INSENSITIVE)
					.matcher(corpus).find()) {
				return word;
			}
		}
		return null;
	}
	static final String STYLE_FORMAL = "FORMAL";
	/** 기록하는 행동을 말하는 어미·낱말(적으셨네요, 적어 두신, 기록하셨, 남기신, 쓰셨 등). 코멘트는 활동과 결과만 말한다. */
	static final java.util.regex.Pattern RECORDING_ACT = java.util.regex.Pattern
			.compile("적(으셨|으신|으셔|어 ?두|어 ?놓|었)|적어 ?(주|드|보)|기록(하셨|하신|했|해 ?(두|놓|주|드)|을 ?남)|남기(셨|신)|남긴|남겨|(?<!애)쓰셨|(?<!애)쓰신|(?<!애)써 ?(두|놓|주|드)|구체적으로 ?(시작|써|적)");
	static final String STYLE_RECORDING_ACT = "RECORDING_ACT";
	static final String RECORDING_ACT_CORRECTION = "기록하는 행동(적다·기록하다·남기다·쓰다)을 말하지 않고 활동과 그 결과에 대해서만 말해요";
	/** 상태를 단정하는 낱말 묶음. 한 묶음 안의 어느 낱말이든 기록 글에 있어야 그 묶음의 낱말을 문장에 쓸 수 있다. */
	static final List<List<String>> STATE_GROUPS = List.of(List.of("힘든", "힘들", "힘드"), List.of("피곤"),
			List.of("지치", "지친", "지쳐", "지침", "지쳤"), List.of("막막"), List.of("졸린", "졸려", "졸렸", "졸림", "졸리", "졸음"),
			List.of("고생한"), List.of("버거"));
	static final String UNGROUNDED_STATE_CORRECTION = "기록 글에 없는 상태(힘든·피곤·지친·막막·졸린 등)를 단정했어요. 사용자가 적은 낱말만 쓰고, 감정 이름에서 힘든 날이었다고 넓히지 않아요";

	/** 문장이 기록 글(내용·막힌 점·나아진 점)과 감정 이름에 없는 상태 낱말을 쓰면 그 낱말을 준다. 감정 방향은 근거가 아니다. */
	static String ungroundedState(String value, AnalysisRecordInput record) {
		String source = (record.content() == null ? "" : record.content()) + " " + record.allNotesText() + " "
				+ (record.feeling() == null ? "" : record.feeling());
		for (List<String> group : STATE_GROUPS) {
			String used = group.stream().filter(value::contains).findFirst().orElse(null);
			if (used != null && group.stream().noneMatch(source::contains)) {
				return used;
			}
		}
		return null;
	}

	/** 문장 중 하나라도 ~니다로 끝나면 격식체다(해요체 카드에 섞이면 어색하다). */
	static boolean isFormal(String text) {
		if (text == null) {
			return false;
		}
		for (String sentence : text.split("[.!?。]+")) {
			if (sentence.trim().endsWith("니다")) {
				return true;
			}
		}
		return false;
	}

	/**
	 * 숫자로 횟수·분·쪽을 비교한 문장("7번에서 12번으로 늘었어요")의 "늘었"은 능력 단정이 아니라 사실 서술이라 금지어 검사에서 뺀다.
	 * 숫자 없는 "실력이 늘었어요"는 그대로 걸린다. 기록에 없는 숫자는 별도로 NUMBER 검사가 막는다.
	 */
	static String countComparisonAllowed(String text) {
		return DIGITS.matcher(text).find() ? text.replace("늘었", "") : text;
	}

	/** "~하다 보면 ~질 거예요"처럼 조건을 단 격려는 예측 단정이 아니라 허용한다. 보장 표현(반드시·분명 …거예요)은 계속 막는다. */
	private static final java.util.regex.Pattern CONDITIONAL_ENCOURAGEMENT = java.util.regex.Pattern
			.compile("(?:다 보면|해 가면|가면|하면|보면)[^.!?]{0,30}?(?:될|질|느껴질|있을|생길|알게 될) ?(?:거예요|거에요|수 있어요)");
	private static final java.util.regex.Pattern GUARANTEE = java.util.regex.Pattern
			.compile("(?:반드시|분명|틀림없|확실히|무조건)[^.!?]*(?:거예요|거에요|것이에요|겁니다)");

	private boolean containsForbiddenWord(String text) {
		if (GUARANTEE.matcher(text).find()) {
			return true;
		}
		String checked = CONDITIONAL_ENCOURAGEMENT.matcher(text).replaceAll("");
		return FORBIDDEN_WORDS.stream().anyMatch(checked::contains);
	}

	private String truncate(String text, int maxLength) {
		if (text == null) {
			return null;
		}
		return text.length() > maxLength ? text.substring(0, maxLength) : text;
	}

	String toJson(StoredAnalysis analysis) {
		try {
			return objectMapper.writeValueAsString(analysis);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("분석 결과를 JSON으로 바꾸지 못함", e);
		}
	}

	/** 유효 태그(직접 편집 > AI). 집계·응답이 같은 규칙을 쓰도록 EffectiveTags에 위임한다. */
	public List<String> effectiveTags(ActivityRecord record) {
		return EffectiveTags.of(record, objectMapper);
	}

	public String tagsSource(ActivityRecord record) {
		return EffectiveTags.sourceOf(record, objectMapper);
	}

	public String tagsToJson(List<String> tags) {
		try {
			return objectMapper.writeValueAsString(tags);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("태그를 JSON으로 바꾸지 못함", e);
		}
	}

	StoredAnalysis readJson(String json) {
		try {
			return objectMapper.readValue(json, StoredAnalysis.class);
		} catch (JsonProcessingException e) {
			throw new ApiException(ErrorCode.ANALYSIS_NOT_READY, "저장된 분석을 읽지 못했어요");
		}
	}
}
