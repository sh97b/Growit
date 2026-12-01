package com.growit.stats.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.growit.ai.entity.AiResult;
import com.growit.ai.repository.AiResultRepository;
import com.growit.common.exception.ApiException;
import com.growit.common.exception.ErrorCode;
import com.growit.hobby.entity.Hobby;
import com.growit.hobby.repository.HobbyRepository;
import com.growit.record.entity.ActivityRecord;
import com.growit.record.entity.Feeling;
import com.growit.record.entity.FeelingDirection;
import com.growit.record.repository.ActivityRecordRepository;
import com.growit.roadmap.entity.Roadmap;
import com.growit.roadmap.entity.RoadmapItem;
import com.growit.roadmap.entity.RoadmapItemOrigin;
import com.growit.roadmap.entity.RoadmapStep;
import com.growit.roadmap.repository.RoadmapItemRepository;
import com.growit.roadmap.repository.RoadmapRepository;
import com.growit.roadmap.repository.RoadmapStepRepository;
import com.growit.stats.dto.GrowthTrendResponse;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

@DataJpaTest
class GrowthTrendServiceTest {

	private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	@Autowired
	private ActivityRecordRepository activityRecordRepository;
	@Autowired
	private HobbyRepository hobbyRepository;
	@Autowired
	private AiResultRepository aiResultRepository;
	@Autowired
	private RoadmapRepository roadmapRepository;
	@Autowired
	private RoadmapStepRepository roadmapStepRepository;
	@Autowired
	private RoadmapItemRepository roadmapItemRepository;

	private GrowthTrendService service() {
		return new GrowthTrendService(activityRecordRepository, hobbyRepository, aiResultRepository,
				roadmapRepository, roadmapStepRepository, roadmapItemRepository, new ObjectMapper());
	}

	private LocalDate thisMonday() {
		return LocalDate.now(ZONE).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
	}

	private Long hobby(Long userId, String name) {
		return hobbyRepository.save(new Hobby(userId, name, null)).getId();
	}

	private ActivityRecord record(Long userId, Long hobbyId, LocalDate date, int minutes, Feeling feeling) {
		return activityRecordRepository
				.save(new ActivityRecord(userId, hobbyId, date, "연습했다", minutes, null, feeling, false));
	}

	/** 최근 4주와 이전 4주에 걸쳐 8개 이상 기록을 만든다. */
	private void seedEnough(Long userId, Long hobbyId) {
		for (int i = 0; i < 4; i++) {
			record(userId, hobbyId, thisMonday().minusWeeks(i), 30, Feeling.PROUD);
			record(userId, hobbyId, thisMonday().minusWeeks(4 + i), 20, Feeling.NEUTRAL);
		}
	}

	@Test
	void trend_emptyPeriod_returnsZeroWeeksAndNotEnoughData() {
		hobby(1L, "기타");

		GrowthTrendResponse response = service().trend(1L, null, null);

		assertThat(response.weeks()).hasSize(12);
		assertThat(response.weeks()).allSatisfy(w -> {
			assertThat(w.records()).isZero();
			assertThat(w.days()).isZero();
		});
		assertThat(response.markers()).isEmpty();
		assertThat(response.signals().enoughData()).isFalse();
		assertThat(response.signals().recent4().goodRatio()).isNull();
	}

	@Test
	void trend_weeksParamControlsLengthAndEndsAtCurrentMondayWeek() {
		GrowthTrendResponse response = service().trend(1L, null, 4);

		assertThat(response.weeks()).hasSize(4);
		assertThat(response.weeks().get(3).start()).isEqualTo(thisMonday());
		assertThat(response.weeks()).allSatisfy(w -> assertThat(w.start().getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY));
	}

	@Test
	void trend_weeksOutOfRange_throwsValidationError() {
		assertThatThrownBy(() -> service().trend(1L, null, 3)).isInstanceOf(ApiException.class)
				.extracting(e -> ((ApiException) e).getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
		assertThatThrownBy(() -> service().trend(1L, null, 27)).isInstanceOf(ApiException.class);
	}

	@Test
	void trend_weekBoundary_sundayBelongsToPreviousWeekAndMondayToNext() {
		Long hobbyId = hobby(1L, "기타");
		LocalDate monday = thisMonday().minusWeeks(1);
		record(1L, hobbyId, monday.minusDays(1), 10, Feeling.PROUD); // 그 전주 일요일
		record(1L, hobbyId, monday, 20, Feeling.PROUD); // 월요일
		record(1L, hobbyId, monday.plusDays(6), 30, Feeling.PROUD); // 일요일

		GrowthTrendResponse response = service().trend(1L, null, 4);

		GrowthTrendResponse.Week prevWeek = response.weeks().get(1);
		GrowthTrendResponse.Week week = response.weeks().get(2);
		assertThat(week.start()).isEqualTo(monday);
		assertThat(week.minutes()).isEqualTo(50);
		assertThat(week.days()).isEqualTo(2);
		assertThat(prevWeek.minutes()).isEqualTo(10);
		assertThat(response.weeks().get(0).minutes()).isEqualTo(0);
	}

	@Test
	void trend_hobbyFilter_countsOnlyThatHobby() {
		Long guitar = hobby(1L, "기타");
		Long run = hobby(1L, "러닝");
		record(1L, guitar, thisMonday(), 30, Feeling.PROUD);
		record(1L, run, thisMonday(), 40, Feeling.PROUD);

		GrowthTrendResponse all = service().trend(1L, null, 4);
		GrowthTrendResponse onlyGuitar = service().trend(1L, guitar, 4);

		assertThat(all.weeks().get(3).minutes()).isEqualTo(70);
		assertThat(onlyGuitar.weeks().get(3).minutes()).isEqualTo(30);
	}

	@Test
	void trend_otherUsersHobby_isNotFound() {
		Long others = hobby(2L, "기타");

		assertThatThrownBy(() -> service().trend(1L, others, null)).isInstanceOf(ApiException.class)
				.extracting(e -> ((ApiException) e).getCode()).isEqualTo(ErrorCode.NOT_FOUND);
	}

	@Test
	void trend_otherUsersRecordsAreNotCounted() {
		Long mine = hobby(1L, "기타");
		Long theirs = hobby(2L, "기타");
		record(1L, mine, thisMonday(), 30, Feeling.PROUD);
		record(2L, theirs, thisMonday(), 99, Feeling.PROUD);

		GrowthTrendResponse response = service().trend(1L, null, 4);

		assertThat(response.weeks().get(3).minutes()).isEqualTo(30);
		assertThat(response.weeks().get(3).records()).isEqualTo(1);
	}

	@Test
	void trend_feelingDirections_includeCustomFeelingAndNone() {
		Long hobbyId = hobby(1L, "기타");
		record(1L, hobbyId, thisMonday(), 10, Feeling.PROUD); // GOOD
		record(1L, hobbyId, thisMonday(), 10, Feeling.NEUTRAL);
		record(1L, hobbyId, thisMonday(), 10, Feeling.STUCK); // HARD
		record(1L, hobbyId, thisMonday(), 10, null); // 감정 없음
		ActivityRecord custom = record(1L, hobbyId, thisMonday(), 10, null);
		custom.setCustomFeeling("설렘", FeelingDirection.GOOD);
		activityRecordRepository.save(custom);

		GrowthTrendResponse.Week week = service().trend(1L, null, 4).weeks().get(3);

		assertThat(week.good()).isEqualTo(2);
		assertThat(week.neutral()).isEqualTo(1);
		assertThat(week.hard()).isEqualTo(1);
		assertThat(week.none()).isEqualTo(1);
	}

	@Test
	void trend_achievement_overcomePhraseOrDifficultyWithGoodFeeling_notWhenHard() {
		Long hobbyId = hobby(1L, "기타");
		activityRecordRepository.save(new ActivityRecord(1L, hobbyId, thisMonday(), "드디어 코드를 바꿨다", 10, null,
				Feeling.NEUTRAL, false));
		activityRecordRepository.save(new ActivityRecord(1L, hobbyId, thisMonday(), "연습", 10, "손가락이 아팠다",
				Feeling.PROUD, false));
		activityRecordRepository.save(new ActivityRecord(1L, hobbyId, thisMonday(), "드디어 했다", 10, null,
				Feeling.STUCK, false));
		record(1L, hobbyId, thisMonday(), 10, Feeling.PROUD);

		GrowthTrendResponse response = service().trend(1L, null, 4);

		assertThat(response.weeks().get(3).achievements()).isEqualTo(2);
		assertThat(response.markers()).filteredOn(m -> m.type().equals("ACHIEVEMENT")).hasSize(2);
		assertThat(response.markers()).filteredOn(m -> m.type().equals("ACHIEVEMENT"))
				.allSatisfy(m -> assertThat(m.label().length()).isLessThanOrEqualTo(30));
	}

	@Test
	void trend_markers_coachAndStepDone() {
		Long hobbyId = hobby(1L, "기타");
		aiResultRepository.save(new AiResult(1L, hobbyId, "COACH", thisMonday(), thisMonday(), "{}", "[]", "k1"));
		aiResultRepository.save(new AiResult(1L, null, "WEEKLY", thisMonday(), thisMonday(), "{}", "[]", "k2"));
		Roadmap roadmap = roadmapRepository.save(new Roadmap(1L, hobbyId, "목표", null, 1));
		RoadmapStep done = roadmapStepRepository.save(new RoadmapStep(roadmap.getId(), 1, "손가락 풀기", "1주"));
		RoadmapStep notDone = roadmapStepRepository.save(new RoadmapStep(roadmap.getId(), 2, "코드 전환", "2주"));
		LocalDate day = thisMonday().minusWeeks(1);
		RoadmapItem a = new RoadmapItem(done.getId(), 1, "스트레칭", RoadmapItemOrigin.AI);
		a.markDone(true, day.atTime(9, 0));
		RoadmapItem b = new RoadmapItem(done.getId(), 2, "반음계", RoadmapItemOrigin.AI);
		b.markDone(true, day.plusDays(2).atTime(9, 0));
		RoadmapItem c = new RoadmapItem(notDone.getId(), 1, "Dm", RoadmapItemOrigin.AI);
		c.markDone(true, day.atTime(9, 0));
		RoadmapItem d = new RoadmapItem(notDone.getId(), 2, "G7", RoadmapItemOrigin.AI);
		roadmapItemRepository.saveAll(List.of(a, b, c, d));

		GrowthTrendResponse response = service().trend(1L, null, 4);

		assertThat(response.markers()).filteredOn(m -> m.type().equals("COACH")).hasSize(1);
		assertThat(response.markers()).filteredOn(m -> m.type().equals("STEP_DONE")).singleElement()
				.satisfies(m -> {
					assertThat(m.label()).isEqualTo("손가락 풀기");
					assertThat(m.date()).isEqualTo(day.plusDays(2));
					assertThat(m.refId()).isEqualTo(done.getId());
				});
		assertThat(response.signals().recent4().roadmapTotal()).isEqualTo(4);
		assertThat(response.signals().recent4().roadmapDone()).isEqualTo(3);
	}

	@Test
	void trend_coachOfOtherUser_notMarked() {
		hobby(1L, "기타");
		aiResultRepository.save(new AiResult(2L, null, "COACH", thisMonday(), thisMonday(), "{}", "[]", "k9"));

		assertThat(service().trend(1L, null, 4).markers()).isEmpty();
	}

	@Test
	void trend_enoughData_requiresEightRecordsAndBothPeriods() {
		Long hobbyId = hobby(1L, "기타");
		seedEnough(1L, hobbyId);

		GrowthTrendResponse enough = service().trend(1L, null, 12);

		assertThat(enough.signals().enoughData()).isTrue();
		assertThat(enough.signals().recent4().days()).isEqualTo(4);
		assertThat(enough.signals().recent4().minutes()).isEqualTo(120);
		assertThat(enough.signals().recent4().goodRatio()).isEqualTo(1.0);
		assertThat(enough.signals().prev4().minutes()).isEqualTo(80);
		assertThat(enough.signals().prev4().goodRatio()).isEqualTo(0.0);
	}

	@Test
	void trend_enoughData_falseWhenOnePeriodIsEmpty() {
		Long hobbyId = hobby(1L, "기타");
		for (int i = 0; i < 9; i++) {
			record(1L, hobbyId, thisMonday().minusWeeks(i % 4), 10, Feeling.PROUD); // 최근 4주에만
		}

		assertThat(service().trend(1L, null, 12).signals().enoughData()).isFalse();
	}

	@Test
	void trend_enoughData_falseWhenFewerThanEightRecords() {
		Long hobbyId = hobby(1L, "기타");
		for (int i = 0; i < 3; i++) {
			record(1L, hobbyId, thisMonday().minusWeeks(i), 10, Feeling.PROUD);
			record(1L, hobbyId, thisMonday().minusWeeks(4 + i), 10, Feeling.PROUD);
		}

		assertThat(service().trend(1L, null, 12).signals().enoughData()).isFalse();
	}

	@Test
	void trend_triedCount_countsTriedNextActions() {
		Long hobbyId = hobby(1L, "기타");
		ActivityRecord tried = record(1L, hobbyId, thisMonday(), 10, Feeling.PROUD);
		tried.markAnalysisDone("{\"nextAction\":{\"text\":\"해 보기\",\"state\":\"TRIED\"}}");
		ActivityRecord open = record(1L, hobbyId, thisMonday(), 10, Feeling.PROUD);
		open.markAnalysisDone("{\"nextAction\":{\"text\":\"해 보기\",\"state\":null}}");
		activityRecordRepository.saveAll(List.of(tried, open));

		assertThat(service().trend(1L, null, 4).signals().recent4().triedCount()).isEqualTo(1);
	}
}
