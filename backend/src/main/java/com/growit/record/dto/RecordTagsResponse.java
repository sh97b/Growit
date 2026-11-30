package com.growit.record.dto;

import java.util.List;

public record RecordTagsResponse(List<String> tags, String tagsSource) {
}
