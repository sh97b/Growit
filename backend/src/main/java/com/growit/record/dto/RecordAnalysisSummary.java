package com.growit.record.dto;

import java.util.List;

public record RecordAnalysisSummary(String title, List<String> tags, RecordNextActionBrief nextAction) {

	public RecordAnalysisSummary(String title, List<String> tags) {
		this(title, tags, null);
	}
}
