package com.rowforge.core;

import java.util.List;
import java.util.Map;

public record GenerationPlan(Map<String, String> columns, List<CorrelationGroup> correlations) {}
