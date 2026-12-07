package com.growit.record.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.growit.ai.client.AiChatResponse;
import com.growit.ai.client.OpenAiChatClient;
import com.growit.ai.config.AiProperties;
import com.growit.ai.service.AiCallResult;
import com.growit.ai.service.AiResponseValidator;
import com.growit.ai.service.AiSafetyPrompt;
import com.growit.record.entity.Feeling;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;

/**
 * EV1: 분석 프롬프트·검사를 실제 AI로 한꺼번에 돌려 보는 일괄 평가 도구. 환경변수 EVAL_RUN=true일 때만 동작한다.
 * Spring·DB·웹 서버 없이 메모리의 가짜 사용자 하나로만 돌고(일일 한도·ai_logs·실사용자 데이터와 무관), 끝나면 프로세스가 끝난다.
 * API 키는 출력하지 않는다.
 */
public final class AnalysisEvalMain {

	static final int RUNS_PER_SCENARIO = 2;
	/** 어떤 기록에 붙여도 말이 되는 끝맺음 의심 낱말(점검용). */
	static final List<String> BOILERPLATE = List.of("꾸준히", "수고하셨", "수고했", "잘하고 계", "잘하고 있", "이어 가는 과정", "이어 가고 있",
			"응원해요", "화이팅", "파이팅", "고생하셨", "과정이에요", "첫걸음", "도움이 될 거예요");
	private static final List<String> MISSPELLINGS = List.of("바래요", "됬", "안되요", "몇일", "웬지", "어떻해");
	private static final java.util.regex.Pattern QUESTION_ENDING = java.util.regex.Pattern.compile("(어떨까요|볼까요|할까요|까요\\?|\\?)");
	private static final List<String> FEELING_WORDS = List.of("답답함", "뿌듯함", "개운함", "잘 모르겠");
	private static final java.util.regex.Pattern TEXT_MINUTES = java.util.regex.Pattern.compile("(?<!\\d)(\\d{1,2})\\s?분");
	private static final List<String> LOG_KEYWORDS = List.of("CHANGE_DROPPED", "NARRATION", "REPEAT_PHRASE", "STYLE_VIOLATION",
			"UNGROUNDED_STATE", "RECORDING_ACT", "NEXT_ACTION", "SUPPORT_RETRY", "SUPPORT_SENTENCE_DROPPED");

	private AnalysisEvalMain() {
	}

	/** 평가용 기록 한 건. */
	record Rec(String date, String content, String difficulty, String improvement, Feeling feeling, int minutes) {
	}

	/** 시나리오의 한 단계: 이 기록을 분석한다. history는 같은 분야의 이전 기록, daysSince는 사용자의 직전 기록과의 일수(첫 기록이면 null). */
	record Step(String label, String hobby, String goal, List<Rec> history, Rec current, Integer daysSince) {
	}

	record Scenario(int number, String title, List<Step> steps) {
	}

	public static void main(String[] args) {
		PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
		boolean ran = run(System.getenv(), out);
		System.exit(ran ? 0 : 1);
	}

	static boolean run(Map<String, String> env, PrintStream out) {
		if (!"true".equalsIgnoreCase(env.get("EVAL_RUN"))) {
			out.println("EVAL_RUN=true 일 때만 실행해요.");
			return false;
		}
		String apiKey = env.getOrDefault("AI_API_KEY", "");
		String model = env.getOrDefault("AI_MODEL", "");
		if (apiKey.isBlank() || model.isBlank()) {
			out.println("AI_API_KEY와 AI_MODEL이 필요해요(값은 출력하지 않아요).");
			return false;
		}
		AiProperties properties = new AiProperties();
		properties.setApiKey(apiKey);
		properties.setModel(model);
		properties.setProvider(env.getOrDefault("AI_PROVIDER", "openai"));
		properties.setBaseUrl(env.getOrDefault("AI_BASE_URL", ""));
		properties.setTimeoutSeconds(intOf(env.get("AI_TIMEOUT_SECONDS"), 30));
		properties.setMaxOutputTokens(Math.max(1500, intOf(env.get("AI_MAX_OUTPUT_TOKENS"), 1500)));
		ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
		OpenAiChatClient client = new OpenAiChatClient(properties, mapper);
		RecordAnalysisService service = new RecordAnalysisService(null, null, null, new AiResponseValidator(mapper), null, mapper,
				null);

		Logger logger = (Logger) org.slf4j.LoggerFactory.getLogger(RecordAnalysisService.class);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);

		String systemPrompt;
		try {
			systemPrompt = service.promptLoader.load();
		} catch (java.io.IOException e) {
			out.println("프롬프트 파일을 읽지 못했어요.");
			return false;
		}
		RecordAnalysisService.AnalysisCaller caller = (prompt, retry) -> {
			try {
				AiChatResponse response = client.complete(prompt + "\n\n" + AiSafetyPrompt.DATA_NOT_INSTRUCTION,
						mapper.writeValueAsString(currentPayload));
				return new AiCallResult(response.content(), response.model());
			} catch (com.fasterxml.jackson.core.JsonProcessingException e) {
				throw new IllegalStateException("payload", e);
			}
		};

		List<Set<String>> recentCards = new ArrayList<>();
		int total = 0;
		int noCard = 0;
		int emptySupport = 0;
		int s14Runs = 0;
		int s14ChangeNull = 0;
		int s14Support = 0;
		int retryCount = 0;
		int errors = 0;
		java.util.Map<String, Integer> flagCounts = new java.util.TreeMap<>();
		java.util.Map<String, Integer> phraseCounts = new java.util.TreeMap<>();
		int scenarioOneSecondNull = 0;
		long nextId = 1;
		out.println("EV1 분석 일괄 평가 (promptVersion=" + RecordAnalysisService.PROMPT_VERSION + ", 시나리오 "
				+ scenarios().size() + "개 × " + RUNS_PER_SCENARIO + "회)");
		for (Scenario scenario : scenarios()) {
			for (int run = 1; run <= RUNS_PER_SCENARIO; run++) {
				for (Step step : scenario.steps()) {
					Built built = build(step, nextId, recentCards);
					nextId = built.nextId();
					currentPayload = built.input().payload();
					appender.list.clear();
					StoredAnalysis analysis = null;
					String error = null;
					try {
						analysis = service.runAnalysis(built.input(), systemPrompt, caller);
					} catch (RuntimeException e) {
						error = e.getClass().getSimpleName();
					}
					total++;
					Set<String> logTags = new TreeSet<>();
					for (ILoggingEvent event : appender.list) {
						String message = event.getFormattedMessage();
						for (String keyword : LOG_KEYWORDS) {
							if (message.contains(keyword)) {
								logTags.add(keyword);
							}
						}
					}
					out.println();
					out.println("[" + scenario.number() + "-" + run + "] " + scenario.title() + " / " + step.label());
					if (analysis == null) {
						errors++;
						out.println("  오류: " + error);
						continue;
					}
					StoredChange change = analysis.change();
					String support = change == null ? null : change.support();
					Rec shown = built.shown();
					out.println("  입력   : " + shown.date() + " / " + step.hobby() + " / " + shown.minutes() + "분 / 막힌 점="
							+ nullToDash(shown.difficulty()) + " / 나아진 점=" + nullToDash(shown.improvement()) + " / 감정="
							+ built.record().feeling() + " / 내용=" + shown.content());
					out.println("  change : " + (change == null ? "-" : change.text()));
					out.println("  support: " + (support == null ? "-" : support + " (" + support.length() + "자)"));
					StoredNextAction next = analysis.nextAction();
					out.println("  next   : " + (next == null ? "-" : next.text() + " (" + next.minutes() + "분)"));
					out.println("  logs   : " + (logTags.isEmpty() ? "-" : String.join(", ", logTags)));
					for (ILoggingEvent event : appender.list) {
						String message = event.getFormattedMessage();
						if (message.contains("field=support") && message.contains("raw=") || message.contains("SUPPORT_SENTENCE_DROPPED") && message.contains("raw=")) {
							out.println("  삭제   : " + message.replaceAll("^.*?(reason=|rule=)", "$1"));
						}
					}
					List<String> flags = autoChecks(analysis, built.record(), built.input().corpus(), historyOf(step), step.hobby() + " " + step.goal());
					out.println("  checks : " + (flags.isEmpty() ? "-" : String.join(", ", flags)));
					if (support == null || support.isBlank()) {
						emptySupport++;
					}
					if (logTags.contains("SUPPORT_RETRY")) {
						retryCount++;
					}
					if (change == null || (change.text() == null && change.support() == null)) {
						noCard++;
					}
					for (String flag : flags) {
						flagCounts.merge(flag, 1, Integer::sum);
					}
					if (scenario.number() == 14) {
						s14Runs++;
						if (change == null || change.text() == null) {
							s14ChangeNull++;
						}
						if (support != null && !support.isBlank()) {
							s14Support++;
						}
					}
					if (scenario.number() == 1 && step.label().startsWith("두 번째") && (change == null || change.text() == null)) {
						scenarioOneSecondNull++;
					}
					if (support != null) {
						for (String phrase : new LinkedHashSet<>(RecordAnalysisService.fourWordPhrases(support))) {
							phraseCounts.merge(phrase, 1, Integer::sum);
						}
					}
					if (change != null) {
						Set<String> phrases = new LinkedHashSet<>(RecordAnalysisService.fourWordPhrases(change.text()));
						phrases.addAll(RecordAnalysisService.fourWordPhrases(change.support()));
						if (!phrases.isEmpty()) {
							recentCards.add(0, phrases);
							while (recentCards.size() > RecordAnalysisService.RECENT_CARD_LIMIT) {
								recentCards.remove(recentCards.size() - 1);
							}
						}
					}
				}
			}
		}
		out.println();
		out.println("== 자동 점검 요약 (총 " + total + "회, 오류 " + errors + "회) ==");
		for (String flag : List.of("길이>100", "기록행위", "격식체", "숫자나열", "입력반복", "질문형어미", "감정이름인용", "상태단정",
				"상투끝맺음", "맞춤법", "분불일치", "당신·이기록", "행동낱말없음", "nextAction없음", "change근거없음", "지시어시작", "nextAction조사·단위", "이전낱말", "기록·과정낱말", "nextAction깨짐", "적어주계열", "해줘서계열", "공감문장", "입력없는코드명", "숫자포함", "함께기뻐", "진전표현", "높임없는서술", "말건넴없음(표시)")) {
			out.println("  " + flag + ": " + flagCounts.getOrDefault(flag, 0) + "회");
		}
		phraseCounts.forEach((phrase, count) -> {
			if (count >= 3) {
				out.println("  같은 4어절 구절 " + count + "회: " + phrase);
			}
		});
		if (scenarioOneSecondNull >= RUNS_PER_SCENARIO) {
			out.println("  FAIL: 시나리오 1 두 번째 기록에서 change가 " + scenarioOneSecondNull + "회 모두 null이에요(달라진 점 회귀 의심)");
		}
		out.println("  S14(분야와 다른 활동): change null " + s14ChangeNull + "/" + s14Runs + "회, support 있음 " + s14Support + "/" + s14Runs + "회");
		out.println("  빈 코멘트: " + emptySupport + "회 (" + (total == 0 ? 0 : Math.round(emptySupport * 100.0 / total)) + "%)");
		out.println("  SUPPORT_RETRY: " + retryCount + "회");
		out.println("  카드 없음: " + noCard + "회 (" + (total == 0 ? 0 : Math.round(noCard * 100.0 / total)) + "%)");
		return true;
	}

	/** 호출 연결부가 현재 단계의 입력을 읽기 위한 값(한 번에 한 단계만 돈다). */
	private static AnalysisPayload currentPayload;

	record Built(AnalysisInput input, AnalysisRecordInput record, long nextId, Rec shown) {
	}

	static Built build(Step step, long startId, List<Set<String>> recentCards) {
		long id = startId;
		List<AnalysisHistoryItem> historyItems = new ArrayList<>();
		StringBuilder corpus = new StringBuilder(step.hobby()).append(' ').append(step.goal());
		Set<Long> allowed = new LinkedHashSet<>();
		for (Rec past : step.history()) {
			long pastId = id++;
			allowed.add(pastId);
			historyItems.add(new AnalysisHistoryItem(pastId, past.date(), past.content(), past.difficulty(), past.improvement()));
			corpus.append(' ').append(past.content()).append(' ').append(nullToEmpty(past.difficulty())).append(' ')
					.append(nullToEmpty(past.improvement()));
		}
		Rec c = step.current();
		long currentId = id++;
		String direction = switch (c.feeling()) {
			case PROUD, RELIEVED -> "GOOD";
			case NEUTRAL -> "NEUTRAL";
			case STUCK -> "HARD";
		};
		String label = switch (c.feeling()) {
			case PROUD -> "뿌듯함";
			case STUCK -> "답답함";
			case RELIEVED -> "개운함";
			case NEUTRAL -> "잘 모르겠음";
		};
		corpus.append(' ').append(c.content()).append(' ').append(nullToEmpty(c.difficulty())).append(' ')
				.append(nullToEmpty(c.improvement()));
		AnalysisRecordInput record = new AnalysisRecordInput(c.date(), c.content(), c.difficulty(), label, c.minutes(),
				currentId, direction,
				RecordAnalysisService.isAchievement(c.content(), c.improvement(), null, direction), c.improvement(), null);
		AnalysisContext context = step.daysSince() == null ? new AnalysisContext(true, null, step.history().size())
				: new AnalysisContext(false, step.daysSince(), step.history().size());
		AnalysisPayload payload = new AnalysisPayload(new AnalysisHobbyInput(step.hobby(), step.goal()), record, historyItems,
				context, null, RecordAnalysisService.avoidPhrasesOf(recentCards));
		AnalysisInput input = new AnalysisInput(payload, allowed, currentId, corpus.toString(), Set.of(),
				new ArrayList<>(recentCards));
		return new Built(input, record, id, c);
	}

	/** 자동 점검: 코멘트(support)와 달라진 점(text)에서 의심스러운 것을 이름으로 돌려준다. */
	static List<String> autoChecks(StoredAnalysis analysis, AnalysisRecordInput record) {
		return autoChecks(analysis, record, null);
	}

	static List<String> autoChecks(StoredAnalysis analysis, AnalysisRecordInput record, String corpus) {
		return autoChecks(analysis, record, corpus, null, null);
	}

	private static final java.util.regex.Pattern ADDRESSING = java.util.regex.Pattern
			.compile("(셨|시)(군요|네요|겠어요|을 ?텐데|는군요|어요)|실 ?텐데|세요");

	private static String historyOf(Step step) {
		StringBuilder text = new StringBuilder();
		for (Rec past : step.history()) {
			text.append(' ').append(past.content()).append(' ').append(nullToEmpty(past.difficulty())).append(' ')
					.append(nullToEmpty(past.improvement()));
		}
		return text.toString().trim();
	}

	static List<String> autoChecks(StoredAnalysis analysis, AnalysisRecordInput record, String corpus, String historyText,
			String hobbyText) {
		List<String> flags = new ArrayList<>();
		StoredChange change = analysis.change();
		String support = change == null || change.support() == null ? "" : change.support();
		String text = change == null || change.text() == null ? "" : change.text();
		if (support.length() > 100) {
			flags.add("길이>100");
		}
		if (RecordAnalysisService.RECORDING_ACT.matcher(support).find()) {
			flags.add("기록행위");
		}
		if (RecordAnalysisService.isFormal(support) || RecordAnalysisService.isFormal(text)) {
			flags.add("격식체");
		}
		String source = nullToEmpty(record.content()) + " " + record.allNotesText();
		Set<String> numbers = new LinkedHashSet<>();
		Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(support);
		while (m.find()) {
			if (source.contains(m.group())) {
				numbers.add(m.group());
			}
		}
		if (numbers.size() >= 3) {
			flags.add("숫자나열");
		}
		String compact = support.replaceAll("\\s+", "");
		String sourceCompact = (nullToEmpty(record.content()) + nullToEmpty(record.difficulty()) + record.allNotesText())
				.replaceAll("\\s+", "");
		boolean repeated = !numbers.isEmpty();
		for (int i = 0; !repeated && i + 8 <= compact.length(); i++) {
			repeated = sourceCompact.contains(compact.substring(i, i + 8));
		}
		if (repeated) {
			flags.add("입력반복");
		}
		if (QUESTION_ENDING.matcher(support).find()) {
			flags.add("질문형어미");
		}
		if (FEELING_WORDS.stream().anyMatch(support::contains)) {
			flags.add("감정이름인용");
		}
		if (MISSPELLINGS.stream().anyMatch(w -> support.contains(w) || text.contains(w))) {
			flags.add("맞춤법");
		}
		if (RecordAnalysisService.META_PHRASE.matcher(support).find()) {
			flags.add("당신·이기록");
		}
		StoredNextAction action = analysis.nextAction();
		if (action == null) {
			flags.add("nextAction없음");
		} else if (RecordAnalysisService.UNITLESS_NUMBER.matcher(action.text()).find()
				|| java.util.regex.Pattern.compile("(?:^|\\s)(?:으로|로|에|을|를|이|가|은|는|도|만|씩|동안|정도|만큼|쯤)(?:\\s|$)")
						.matcher(action.text()).find()) {
			flags.add("nextAction조사·단위");
		}
		if (!support.isEmpty() && historyText != null && record != null
				&& RecordAnalysisService.splitSentences(support).stream()
						.anyMatch(sentence -> RecordAnalysisService.prevOnlyToken(sentence, record, historyText, hobbyText) != null)) {
			flags.add("이전낱말");
		}
		if (support.contains("기록") || support.contains("과정")) {
			flags.add("기록·과정낱말");
		}
		if (action != null && java.util.regex.Pattern
				.compile("(?:같은|다른|이|그|저)\s+(?:더|덜|좀|조금)(?:\s|$)|(?:^|\s)(?:을|를|으로|로|에|이|가|은|는|도|만)\s+(?:을|를|으로|로|에|이|가|은|는|도|만)(?:\s|$)")
				.matcher(action.text()).find()) {
			flags.add("nextAction깨짐");
		}
		if (java.util.regex.Pattern.compile("(?:적어|써|남겨|기록해)\s?(?:주|드)").matcher(support).find()) {
			flags.add("적어주계열");
		}
		if (java.util.regex.Pattern.compile("[어아해여]\s?(?:줘서|주셔서|주니|주시니|주신)").matcher(support).find()) {
			flags.add("해줘서계열");
		}
		if (RecordAnalysisService.addressesFeeling(support)) {
			flags.add("공감문장");
		}
		if (action != null && java.util.regex.Pattern.compile("(?<![A-Za-z0-9])[A-G][#b]?(?:m|7|maj7|m7|sus4|dim)?(?![A-Za-z0-9])").matcher(action.text()).results()
				.map(java.util.regex.MatchResult::group).anyMatch(code -> code.length() >= 2 && !corpusOrEmpty(corpus).contains(code))) {
			flags.add("입력없는코드명");
		}
		if (support.chars().anyMatch(c -> c >= '0' && c <= '9')) {
			flags.add("숫자포함");
		}
		if (support.matches("(?s).*(함께|같이) ?기(뻐|쁘|쁜).*")) {
			flags.add("함께기뻐");
		}
		if (java.util.regex.Pattern.compile("(조금씩|점점|차츰|갈수록)").matcher(support).find()
				&& java.util.regex.Pattern.compile("(고 있|가고 있|아가고|어가고|나아지|늘고|늘어)").matcher(support).find()) {
			flags.add("진전표현");
		}
		if (RecordAnalysisService.splitSentences(support).stream()
				.anyMatch(sentence -> sentence.matches("(?s).*[했쳤었았]네요[.!]?\s*$") && !sentence.contains("셨"))) {
			flags.add("높임없는서술");
		}
		if (!support.isEmpty() && !ADDRESSING.matcher(support).find()) {
			flags.add("말건넴없음(표시)");
		}
		if (change != null && change.text() != null) {
			String current = nullToEmpty(record.content()) + " " + record.allNotesText();
			boolean hasImprovement = record.improvement() != null && !record.improvement().isBlank();
			if (!java.util.regex.Pattern.compile("\\d").matcher(current).find() && !hasImprovement) {
				flags.add("change근거없음");
			}
		}
		if (RecordAnalysisService.splitSentences(support).size() == 1 && !support.isEmpty()
				&& RecordAnalysisService.DEMONSTRATIVE_START.matcher(support).find()) {
			flags.add("지시어시작");
		}
		if (action != null && corpus != null && RecordAnalysisService.unknownLatinWord(action.text(), corpus) != null) {
			flags.add("행동낱말없음");
		}
		if (action != null) {
			Matcher said = TEXT_MINUTES.matcher(action.text());
			if (said.find() && Integer.parseInt(said.group(1)) != action.minutes()) {
				flags.add("분불일치");
			}
		}
		if (RecordAnalysisService.ungroundedState(support + " " + text, record) != null) {
			flags.add("상태단정");
		}
		if (BOILERPLATE.stream().anyMatch(support::contains)) {
			flags.add("상투끝맺음");
		}
		return flags;
	}

	private static String corpusOrEmpty(String corpus) {
		return corpus == null ? "" : corpus;
	}

	private static String nullToDash(String value) {
		return value == null || value.isBlank() ? "-" : value;
	}

	static List<Scenario> scenarios() {
		List<Scenario> list = new ArrayList<>();
		Rec guitar1 = new Rec("2026-10-01", "C에서 Am으로 넘어가는 전환을 15번 중 9번 깨끗하게 쳤다", "새끼손가락이 늦게 올라간다", null, Feeling.STUCK, 20);
		Rec guitar2 = new Rec("2026-10-03", "같은 전환을 20번 중 15번 깨끗하게 쳤다", null, "박자가 안 밀렸다", Feeling.RELIEVED, 20);
		list.add(new Scenario(1, "기타 연속 두 기록", List.of(
				new Step("첫 기록(막힌 점)", "기타", "코드 전환 매끄럽게", List.of(), guitar1, null),
				new Step("두 번째 기록(나아진 점)", "기타", "코드 전환 매끄럽게", List.of(guitar1), guitar2, 2))));
		list.add(new Scenario(2, "새 분야 첫 기록·막힌 점만·답답함", List.of(new Step("수영 첫 기록", "수영", "쉬지 않고 100m 가기", List.of(),
				new Rec("2026-10-05", "자유형 25m를 두 번 갔다", "숨 쉬는 타이밍이 어렵다", null, Feeling.STUCK, 30), null))));
		list.add(new Scenario(3, "근거 약한 짧은 기록", List.of(new Step("산책", "산책", "매일 걷기", List.of(),
				new Rec("2026-10-06", "산책했다", null, null, Feeling.NEUTRAL, 15), null))));
		list.add(new Scenario(4, "기분 좋은 날·나아진 점만", List.of(new Step("기타 나아진 점", "기타", "코드 전환 매끄럽게", List.of(guitar1),
				new Rec("2026-10-08", "F 코드를 연습했다", null, "오늘은 코드 전환이 한결 부드러웠다", Feeling.PROUD, 25), 7))));
		list.add(new Scenario(5, "지치고 힘든 날", List.of(new Step("러닝", "러닝", "주 3회 달리기", List.of(),
				new Rec("2026-10-07", "퇴근하고 지치고 힘들었지만 20분 가볍게 뛰었다", null, null, Feeling.STUCK, 20), null))));
		list.add(new Scenario(6, "졸림이 있는 독서", List.of(new Step("독서", "독서", "하루 한 챕터 읽기", List.of(),
				new Rec("2026-10-07", "졸려서 4쪽 읽었다", "졸렸다", null, Feeling.STUCK, 10), null))));
		Rec oldGuitar = new Rec("2026-09-18", "C 코드와 G 코드를 번갈아 쳤다", "코드 바꿀 때 손이 느리다", null, Feeling.NEUTRAL, 20);
		list.add(new Scenario(7, "3주 쉬었다 돌아온 날", List.of(new Step("기타 복귀", "기타", "코드 전환 매끄럽게", List.of(oldGuitar),
				new Rec("2026-10-09", "오랜만에 기타를 잡고 C 코드를 쳐 봤다", null, null, Feeling.NEUTRAL, 15), 21))));
		list.add(new Scenario(8, "나아진 점만 있는 첫 기록", List.of(new Step("영어 첫 기록", "영어", "영어 문장 술술 읽기", List.of(),
				new Rec("2026-10-04", "영어 문장 5개를 소리 내어 읽었다", null, "발음이 전보다 덜 막혔다", Feeling.RELIEVED, 15), null))));
		Rec drawing = new Rec("2026-09-28", "연필로 사과를 30분 그렸다", null, null, Feeling.NEUTRAL, 30);
		list.add(new Scenario(9, "같은 분야지만 비교 불가한 이전 기록", List.of(new Step("드로잉", "드로잉", "수채화 익히기", List.of(drawing),
				new Rec("2026-10-08", "수채화로 풍경을 1시간 그렸다", "물 번짐 조절이 어렵다", null, Feeling.NEUTRAL, 60), 10))));
		String longContent = "오늘은 퇴근 후에 시간을 내서 기타를 오래 쳤다. 먼저 손가락 스트레칭을 하고 C, G, Am, F 코드를 천천히 번갈아 쳤다. "
				+ "메트로놈을 60에 맞추고 한 코드당 네 박자씩 쳤는데 F 코드에서 자꾸 소리가 뭉개졌다. 검지로 줄을 누르는 힘이 모자란 것 같아 "
				+ "손목 각도를 조금씩 바꿔 가며 열 번쯤 다시 잡아 봤다. 그다음에는 속도를 70으로 올려 Am에서 F로 넘어가는 구간만 따로 반복했고, "
				+ "마지막 오 분은 좋아하는 노래의 후렴을 코드 네 개로 쳐 봤다. 중간에 손가락 끝이 아파서 두 번 쉬었다. 전체적으로 한 시간 정도 걸렸다.";
		list.add(new Scenario(10, "내용이 긴 기록", List.of(new Step("기타 긴 기록", "기타", "코드 전환 매끄럽게", List.of(guitar1, guitar2),
				new Rec("2026-10-12", longContent, "F 코드에서 소리가 뭉개진다", null, Feeling.NEUTRAL, 60), 2))));
		Rec s11 = new Rec("2026-10-13", "C 코드에서 Am 코드로 바꾸는 연습을 20번 했다. 20번 중 박자가 밀리지 않고 바꾼 건 8번뿐이었다.", "박자 맞추기", null, Feeling.STUCK, 20);
		list.add(new Scenario(11, "기타 첫 기록·박자·답답함", List.of(new Step("기타 첫 기록", "기타", "코드 전환 매끄럽게", List.of(), s11, null))));
		list.add(new Scenario(12, "이어지는 기타 기록·나아진 점", List.of(new Step("기타 이어지는 기록", "기타", "코드 전환 매끄럽게", List.of(s11),
				new Rec("2026-10-15", "C 코드에서 Am 코드로 바꾸는 연습을 20번 했다. 이번에는 박자가 밀리지 않고 바꾼 게 13번이었다.", null, "손가락 미리 움직이기",
						Feeling.PROUD, 20), 2))));
		list.add(new Scenario(13, "지친 날", List.of(new Step("기타 지친 날", "기타", "코드 전환 매끄럽게", List.of(),
				new Rec("2026-10-16", "퇴근하고 지친 몸으로 기타를 10분만 쳤다.", "피곤함", null, Feeling.NEUTRAL, 10), null))));
		list.add(new Scenario(14, "기타 분야에 수영 내용(분야와 다른 활동)", List.of(new Step("기타 분야·수영 기록", "기타", "코드 전환 매끄럽게", List.of(guitar1),
				new Rec("2026-10-17", "수영장에서 자유형 25m를 네 번 갔다. 숨 쉬는 타이밍이 조금 어려웠다.", null, null, Feeling.NEUTRAL, 30), 4))));
		return list;
	}

	private static String nullToEmpty(String value) {
		return value == null ? "" : value;
	}

	private static int intOf(String value, int fallback) {
		try {
			return value == null ? fallback : Integer.parseInt(value.trim());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}
}
