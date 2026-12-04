package com.growit.record.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.growit.record.entity.Feeling;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** EV1 일괄 평가 도구: 켜지는 조건, 시나리오 구성, 입력 조립, 자동 점검. 실제 AI는 부르지 않는다. */
class AnalysisEvalMainTest {

	private String runWith(Map<String, String> env, boolean[] ran) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);
		ran[0] = AnalysisEvalMain.run(env, out);
		return bytes.toString(StandardCharsets.UTF_8);
	}

	@Test
	void runsOnlyWhenEvalRunIsTrue_andNeverPrintsTheKey() {
		boolean[] ran = new boolean[1];
		assertThat(runWith(Map.of(), ran)).contains("EVAL_RUN=true");
		assertThat(ran[0]).isFalse();
		assertThat(runWith(Map.of("EVAL_RUN", "false", "AI_API_KEY", "secret-key", "AI_MODEL", "m"), ran)).doesNotContain("secret-key");
		assertThat(ran[0]).isFalse();

		String noKey = runWith(Map.of("EVAL_RUN", "true"), ran);
		assertThat(ran[0]).isFalse();
		assertThat(noKey).contains("AI_API_KEY");
	}

	@Test
	void tenScenarios_coverTheRequestedSituations() {
		List<AnalysisEvalMain.Scenario> scenarios = AnalysisEvalMain.scenarios();
		assertThat(scenarios).hasSize(13);
		assertThat(scenarios.get(0).steps()).hasSize(2);
		assertThat(scenarios.get(4).steps().get(0).current().content()).contains("지치고");
		assertThat(scenarios.get(5).steps().get(0).current().content()).contains("졸려");
		assertThat(scenarios.get(6).steps().get(0).daysSince()).isGreaterThanOrEqualTo(21);
		assertThat(scenarios.get(9).steps().get(0).current().content().length()).isGreaterThan(250);
		assertThat(scenarios.get(1).steps().get(0).current().feeling()).isEqualTo(Feeling.STUCK);
	}

	@Test
	void build_assemblesPayloadWithHistoryAndAvoidPhrases() throws Exception {
		AnalysisEvalMain.Step step = AnalysisEvalMain.scenarios().get(0).steps().get(1);
		Set<String> card = Set.of("어디가 늦는지 구체적으로 짚으셨군요");
		AnalysisEvalMain.Built built = AnalysisEvalMain.build(step, 1, List.of(card));

		assertThat(built.input().allowedHistoryIds()).hasSize(1);
		assertThat(built.input().payload().history()).hasSize(1);
		assertThat(built.input().payload().avoidPhrases()).containsExactly("어디가 늦는지 구체적으로 짚으셨군요");
		assertThat(built.record().feelingDirection()).isEqualTo("GOOD");
		assertThat(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(built.input().payload()))
				.contains("avoidPhrases");
	}

	@Test
	void autoChecks_flagTheSuspiciousPatterns() {
		AnalysisRecordInput record = new AnalysisRecordInput("d", "전환을 15번 중 9번 쳤다 20분", null, "답답함", 20, 1L, "HARD", false);
		StoredAnalysis bad = analysis("15번 중 9번을 20분 동안 적으셨습니다. 힘든 날에도 꾸준히 해요. " + "가".repeat(80));
		assertThat(AnalysisEvalMain.autoChecks(bad, record)).contains("길이>100", "기록행위", "격식체", "숫자나열", "상태단정", "상투끝맺음");

		StoredAnalysis fine = analysis("전환은 처음엔 늦는 게 흔해요. 천천히 해 봐요.");
		assertThat(AnalysisEvalMain.autoChecks(fine, record)).containsExactly("말건넴없음(표시)");
		assertThat(AnalysisEvalMain.autoChecks(new StoredAnalysis("t", List.of(), List.of(), null, null, null, 25, "m", null, null), record))
				.containsExactly("nextAction없음");
	}

	@Test
	void autoChecks_flagRepeatQuestionFeelingNameSpellingAndMinutesMismatch() {
		AnalysisRecordInput record = new AnalysisRecordInput("d", "전환을 15번 중 9번 쳤다", null, "답답함", 20, 1L, "HARD", false);
		StoredAnalysis bad = new StoredAnalysis("t", List.of(), List.of(), new StoredChange(null, 1L,
				"15번 연습한 건 답답함을 느끼는 부분이네요. 해 보는 건 어떨까요? 잘 바래요. 과정이에요.", "COMFORT"), null, null, 26, "m",
				new StoredNextAction("10분 동안 천천히 쳐 봐요", 5, null, null, 1L), null);
		assertThat(AnalysisEvalMain.autoChecks(bad, record)).contains("입력반복", "질문형어미", "감정이름인용", "맞춤법", "상투끝맺음", "분불일치");
	}

	@Test
	void autoChecks_fix5g_flagBrokenNextActionAndHelpedTheCoachPhrases() {
		AnalysisRecordInput record = new AnalysisRecordInput("d", "전환을 15번 중 9번 쳤다", null, "평온", 20, 1L, "NEUTRAL", false);
		StoredAnalysis bad = new StoredAnalysis("t", List.of(), List.of(), new StoredChange(null, 1L,
				"적어 주셨네요. 뛰어 줘서 고마워요. 손을 움직여 주셔서 보기 좋아요.", "COMFORT"), null, null, 29, "m",
				new StoredNextAction("같은 더 천천히 가볍게 쳐 봐요", 5, null, null, 1L), null);
		assertThat(AnalysisEvalMain.autoChecks(bad, record)).contains("nextAction깨짐", "적어주계열", "해줘서계열");
	}

	@Test
	void autoChecks_fix6_flagDigitsJointJoyProgressAndPlainNarration() {
		AnalysisRecordInput record = new AnalysisRecordInput("d", "전환을 했다", "박자 맞추기", "답답함", 20, 1L, "HARD", false);
		StoredAnalysis bad = analysis("퇴근 후 10분 동안 쳤네요. 조금씩 잡아가고 있어요. 함께 기뻐요.");
		assertThat(AnalysisEvalMain.autoChecks(bad, record)).contains("숫자포함", "진전표현", "함께기뻐", "높임없는서술");
		assertThat(AnalysisEvalMain.scenarios()).hasSize(13);
		assertThat(AnalysisEvalMain.autoChecks(analysis("전환이 어렵다고 느끼셨군요."), record)).contains("느끼셨군요끝");
		StoredAnalysis codes = new StoredAnalysis("t", List.of(), List.of(), new StoredChange(null, 1L, "답답하시군요.", "COMFORT"), null, null, 31, "m",
				new StoredNextAction("Dm에서 G7로 5분 쳐 봐요", 5, null, null, 1L), null);
		assertThat(AnalysisEvalMain.autoChecks(codes, record, "C Am 전환", null, "기타")).contains("공감문장", "입력없는코드명");
	}

	private StoredAnalysis analysis(String support) {
		return new StoredAnalysis("t", List.of(), List.of(), new StoredChange(null, 1L, support, "COMFORT"), null, null, 25, "m",
				new StoredNextAction("전환을 천천히 쳐 봐요", 5, null, null, 1L), null);
	}
}
