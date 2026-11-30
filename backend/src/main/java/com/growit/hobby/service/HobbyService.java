package com.growit.hobby.service;

import com.growit.common.exception.ApiException;
import com.growit.common.exception.ErrorCode;
import com.growit.hobby.dto.HobbyCreateRequest;
import com.growit.hobby.dto.HobbyResponse;
import com.growit.hobby.dto.HobbyUpdateRequest;
import com.growit.hobby.entity.Hobby;
import com.growit.hobby.repository.HobbyRepository;
import com.growit.record.repository.ActivityRecordRepository;
import com.growit.roadmap.repository.RoadmapItemBlockRepository;
import com.growit.roadmap.repository.RoadmapItemRepository;
import com.growit.roadmap.repository.RoadmapRepository;
import com.growit.roadmap.repository.RoadmapStepRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class HobbyService {

	private final HobbyRepository hobbyRepository;
	private final ActivityRecordRepository activityRecordRepository;
	private final RoadmapRepository roadmapRepository;
	private final RoadmapStepRepository roadmapStepRepository;
	private final RoadmapItemRepository roadmapItemRepository;
	private final RoadmapItemBlockRepository roadmapItemBlockRepository;

	public HobbyService(HobbyRepository hobbyRepository, ActivityRecordRepository activityRecordRepository,
			RoadmapRepository roadmapRepository, RoadmapStepRepository roadmapStepRepository,
			RoadmapItemRepository roadmapItemRepository, RoadmapItemBlockRepository roadmapItemBlockRepository) {
		this.hobbyRepository = hobbyRepository;
		this.activityRecordRepository = activityRecordRepository;
		this.roadmapRepository = roadmapRepository;
		this.roadmapStepRepository = roadmapStepRepository;
		this.roadmapItemRepository = roadmapItemRepository;
		this.roadmapItemBlockRepository = roadmapItemBlockRepository;
	}

	public List<HobbyResponse> list(Long userId, boolean includeArchived) {
		List<Hobby> hobbies = includeArchived
				? hobbyRepository.findByUserIdOrderByIdAsc(userId)
				: hobbyRepository.findByUserIdAndArchivedAtIsNullOrderByIdAsc(userId);
		return hobbies.stream().map(this::toResponse).toList();
	}

	@Transactional
	public HobbyResponse create(Long userId, HobbyCreateRequest request) {
		String name = request.name().trim();
		if (hobbyRepository.existsByUserIdAndName(userId, name)) {
			throw new ApiException(ErrorCode.HOBBY_NAME_TAKEN, "이미 사용 중인 분야 이름이에요");
		}
		Hobby hobby = new Hobby(userId, name, request.goal());
		hobbyRepository.save(hobby);
		return toResponse(hobby);
	}

	@Transactional
	public HobbyResponse update(Long userId, Long hobbyId, HobbyUpdateRequest request) {
		Hobby hobby = findOwned(userId, hobbyId);

		if (request.name() != null) {
			String name = request.name().trim();
			if (name.isBlank()) {
				throw new ApiException(ErrorCode.VALIDATION_ERROR, "분야 이름을 입력해 주세요");
			}
			if (!name.equals(hobby.getName()) && hobbyRepository.existsByUserIdAndName(userId, name)) {
				throw new ApiException(ErrorCode.HOBBY_NAME_TAKEN, "이미 사용 중인 분야 이름이에요");
			}
			hobby.setName(name);
		}
		if (request.goal() != null && request.goal().isPresent()) {
			String newGoal = request.goal().get();
			hobby.setGoal(newGoal);
			// 사용 중인 로드맵의 목표 문장도 같은 값으로 맞춘다(단계는 그대로, AI 호출 없음). 목표를 비우면 로드맵은 건드리지 않는다.
			if (newGoal != null && !newGoal.isBlank()) {
				roadmapRepository.findFirstByHobbyIdAndUserIdAndState(hobbyId, userId, com.growit.roadmap.entity.RoadmapState.ACTIVE)
						.ifPresent(roadmap -> roadmap.changeGoalText(newGoal.trim()));
			}
		}
		if (request.archived() != null) {
			// 보관된 분야는 RecordService가 새 기록을 거절하는 기준이 된다.
			if (request.archived()) {
				hobby.archive(LocalDateTime.now());
			} else {
				hobby.unarchive();
			}
		}
		return toResponse(hobby);
	}

	/** 기록이 하나라도 있으면 거절해서, 쓴 기록이 분야 삭제로 함께 사라지지 않게 한다. */
	@Transactional
	public void delete(Long userId, Long hobbyId) {
		Hobby hobby = findOwned(userId, hobbyId);
		if (activityRecordRepository.existsByHobbyId(hobby.getId())) {
			throw new ApiException(ErrorCode.HOBBY_HAS_RECORDS, "기록이 있는 분야는 삭제할 수 없어요");
		}
		// 로드맵(항목 → 단계 → 로드맵) 순서로 먼저 지워야 외래 키에 걸리지 않는다.
		roadmapItemBlockRepository.deleteByHobbyId(hobby.getId());
		roadmapItemRepository.deleteByHobbyId(hobby.getId());
		roadmapStepRepository.deleteByHobbyId(hobby.getId());
		roadmapRepository.deleteByHobbyId(hobby.getId());
		hobbyRepository.delete(hobby);
	}

	private Hobby findOwned(Long userId, Long hobbyId) {
		return hobbyRepository.findByIdAndUserId(hobbyId, userId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "활동 분야를 찾을 수 없어요"));
	}

	private HobbyResponse toResponse(Hobby hobby) {
		long recordCount = activityRecordRepository.countByHobbyId(hobby.getId());
		return new HobbyResponse(hobby.getId(), hobby.getName(), hobby.getGoal(), recordCount, hobby.isArchived());
	}
}
