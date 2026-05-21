package com.rowforge.core;

import java.util.List;
import java.util.Map;

public record CorrelationGroup(String group, List<String> base, Map<String, String> derived) {}
