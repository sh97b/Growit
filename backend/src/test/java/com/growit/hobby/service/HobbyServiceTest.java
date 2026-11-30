package com.growit.hobby.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.growit.common.exception.ApiException;
import com.growit.common.exception.ErrorCode;
import com.growit.hobby.dto.HobbyCreateRequest;
import com.growit.hobby.dto.HobbyResponse;
import com.growit.hobby.dto.HobbyUpdateRequest;
import com.growit.hobby.repository.HobbyRepository;
import com.growit.record.entity.ActivityRecord;
import com.growit.record.repository.ActivityRecordRepository;
import com.growit.record.entity.Feeling;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

@DataJpaTest
class HobbyServiceTest {

	@Autowired
	private com.growit.roadmap.repository.RoadmapItemBlockRepository blockRepository;

	@Autowired
	private HobbyRepository hobbyRepository;

	@Autowired
	private ActivityRecordRepository activityRecordRepository;

	@Autowired
	private com.growit.roadmap.repository.RoadmapRepository roadmapRepository;

	@Autowired
	private com.growit.roadmap.repository.RoadmapStepRepository roadmapStepRepository;

	@Autowired
	private com.growit.roadmap.repository.RoadmapItemRepository roadmapItemRepository;

	private HobbyService hobbyService() {
		return new HobbyService(hobbyRepository, activityRecordRepository, roadmapRepository, roadmapStepRepository,
				roadmapItemRepository, blockRepository);
	}

	@Test
	void update_goal_syncsActiveRoadmapGoalTextOnly_andKeepsArchivedAndBlank() {
		HobbyService service = hobbyService();
		HobbyResponse hobby = service.create(1L, new HobbyCreateRequest("기타", "처음 목표"));
		com.growit.roadmap.entity.Roadmap active = roadmapRepository.save(new com.growit.roadmap.entity.Roadmap(1L, hobby.id(), "처음 목표", null, 1));
		com.growit.roadmap.entity.Roadmap archived = new com.growit.roadmap.entity.Roadmap(1L, hobby.id(), "옛 목표", null, 1);
		archived.archive();
		archived = roadmapRepository.save(archived);

		service.update(1L, hobby.id(), new com.growit.hobby.dto.HobbyUpdateRequest(null,
				org.openapitools.jackson.nullable.JsonNullable.of("바뀐 목표"), null));
		roadmapRepository.flush();

		assertThat(roadmapRepository.findById(active.getId()).orElseThrow().getGoalText()).isEqualTo("바뀐 목표");
		assertThat(roadmapRepository.findById(archived.getId()).orElseThrow().getGoalText()).isEqualTo("옛 목표");

		service.update(1L, hobby.id(), new com.growit.hobby.dto.HobbyUpdateRequest(null,
				org.openapitools.jackson.nullable.JsonNullable.of(" "), null));
		roadmapRepository.flush();
		assertThat(roadmapRepository.findById(active.getId()).orElseThrow().getGoalText()).isEqualTo("바뀐 목표");
	}

	@Test
	void create_savesHobby() {
		HobbyService service = hobbyService();

		HobbyResponse response = service.create(1L, new HobbyCreateRequest("기타", "코드 전환 연습"));

		assertThat(response.id()).isNotNull();
		assertThat(response.name()).isEqualTo("기타");
		assertThat(response.goal()).isEqualTo("코드 전환 연습");
		assertThat(response.recordCount()).isZero();
	}

	@Test
	void create_duplicateNameForSameUser_throwsHobbyNameTaken() {
		HobbyService service = hobbyService();
		service.create(1L, new HobbyCreateRequest("기타", null));

		assertThatThrownBy(() -> service.create(1L, new HobbyCreateRequest("기타", null)))
				.isInstanceOfSatisfying(ApiException.class,
						e -> assertThat(e.getCode()).isEqualTo(ErrorCode.HOBBY_NAME_TAKEN));
	}

	@Test
	void create_sameNameForDifferentUsers_succeeds() {
		HobbyService service = hobbyService();
		service.create(1L, new HobbyCreateRequest("기타", null));

		HobbyResponse response = service.create(2L, new HobbyCreateRequest("기타", null));

		assertThat(response.id()).isNotNull();
	}

	@Test
	void update_otherUsersHobby_throwsNotFound() {
		HobbyService service = hobbyService();
		HobbyResponse created = service.create(1L, new HobbyCreateRequest("기타", null));

		assertThatThrownBy(
				() -> service.update(2L, created.id(), new HobbyUpdateRequest("피아노", JsonNullable.undefined(), null)))
				.isInstanceOfSatisfying(ApiException.class,
						e -> assertThat(e.getCode()).isEqualTo(ErrorCode.NOT_FOUND));
	}

	@Test
	void delete_hobbyWithRecords_throwsHobbyHasRecords() {
		HobbyService service = hobbyService();
		HobbyResponse created = service.create(1L, new HobbyCreateRequest("기타", null));
		activityRecordRepository.save(new ActivityRecord(1L, created.id(), LocalDate.now(), "연습했다", 10, null,
				Feeling.PROUD, false));

		assertThatThrownBy(() -> service.delete(1L, created.id()))
				.isInstanceOfSatisfying(ApiException.class,
						e -> assertThat(e.getCode()).isEqualTo(ErrorCode.HOBBY_HAS_RECORDS));
	}

	@Test
	void delete_hobbyWithoutRecords_succeeds() {
		HobbyService service = hobbyService();
		HobbyResponse created = service.create(1L, new HobbyCreateRequest("기타", null));

		service.delete(1L, created.id());

		assertThat(hobbyRepository.findByIdAndUserId(created.id(), 1L)).isEmpty();
	}

	@Test
	void list_excludesArchivedByDefault() {
		HobbyService service = hobbyService();
		HobbyResponse active = service.create(1L, new HobbyCreateRequest("기타", null));
		HobbyResponse archived = service.create(1L, new HobbyCreateRequest("러닝", null));
		service.update(1L, archived.id(), new HobbyUpdateRequest(null, JsonNullable.undefined(), true));

		assertThat(service.list(1L, false)).extracting(HobbyResponse::id).containsExactly(active.id());
		assertThat(service.list(1L, true)).extracting(HobbyResponse::id).containsExactlyInAnyOrder(active.id(),
				archived.id());
	}

	@Test
	void update_goalOmitted_keepsExistingGoal() {
		HobbyService service = hobbyService();
		HobbyResponse created = service.create(1L, new HobbyCreateRequest("기타", "코드 전환 연습"));

		HobbyResponse updated = service.update(1L, created.id(),
				new HobbyUpdateRequest(null, JsonNullable.undefined(), null));

		assertThat(updated.goal()).isEqualTo("코드 전환 연습");
	}

	@Test
	void update_goalSetToNull_clearsGoal() {
		HobbyService service = hobbyService();
		HobbyResponse created = service.create(1L, new HobbyCreateRequest("기타", "코드 전환 연습"));

		HobbyResponse updated = service.update(1L, created.id(),
				new HobbyUpdateRequest(null, JsonNullable.of(null), null));

		assertThat(updated.goal()).isNull();
	}

	@Test
	void update_archiveThenUnarchive_togglesArchivedFlag() {
		HobbyService service = hobbyService();
		HobbyResponse created = service.create(1L, new HobbyCreateRequest("기타", null));

		HobbyResponse archived = service.update(1L, created.id(),
				new HobbyUpdateRequest(null, JsonNullable.undefined(), true));
		assertThat(archived.archived()).isTrue();

		HobbyResponse restored = service.update(1L, created.id(),
				new HobbyUpdateRequest(null, JsonNullable.undefined(), false));
		assertThat(restored.archived()).isFalse();
	}
}
