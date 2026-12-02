package com.growit.record.dto;

import com.growit.record.entity.Feeling;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import org.openapitools.jackson.nullable.JsonNullable;

public record RecordCreateRequest(
		@Schema(example = "1") @NotNull(message = "활동 분야를 선택해 주세요") Long hobbyId,
		@Schema(example = "2026-10-28") @NotNull(message = "날짜를 입력해 주세요") LocalDate recordDate,
		@Schema(example = "메트로놈 60에 맞춰 코드 전환 연습") @NotBlank(message = "한 일을 입력해 주세요") String content,
		@Schema(example = "20") @Min(value = 0, message = "연습 시간은 0 이상이어야 해요") Integer minutes,
		@Schema(example = "코드 전환이 느렸다") String difficulty,
		@Schema(example = "PROUD", description = "PROUD(뿌듯함), STUCK(답답함), RELIEVED(개운함), NEUTRAL(잘 모르겠음)") Feeling feeling,
		@Schema(example = "false") Boolean isMilestone,
		@Schema(example = "3", description = "직접 추가한 감정의 id. feeling과 함께 보낼 수 없다") Long customFeelingId,
		/** 나아진 점. 이 키가 있으면(null·빈 문자열 포함) 두 칸 모드(notes_split)로 저장하고, 키가 없으면 옛 한 칸 요청으로 본다. */
		@Schema(example = "속도 60에서 끊기지 않았어요") JsonNullable<String> improvement) {

	/** 기본 감정만 쓰는 요청. */
	public RecordCreateRequest(Long hobbyId, LocalDate recordDate, String content, Integer minutes, String difficulty,
			Feeling feeling, Boolean isMilestone) {
		this(hobbyId, recordDate, content, minutes, difficulty, feeling, isMilestone, null, JsonNullable.undefined());
	}

	/** 옛 요청(improvement 키 없음). */
	public RecordCreateRequest(Long hobbyId, LocalDate recordDate, String content, Integer minutes, String difficulty,
			Feeling feeling, Boolean isMilestone, Long customFeelingId) {
		this(hobbyId, recordDate, content, minutes, difficulty, feeling, isMilestone, customFeelingId, JsonNullable.undefined());
	}
}
