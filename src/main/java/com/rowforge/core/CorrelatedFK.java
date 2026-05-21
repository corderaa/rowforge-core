package com.rowforge.core;

import java.util.List;
import java.util.Map;

public record CorrelatedFK(String fkColumn, String correlatingColumn, Map<String, List<String>> groupedValues) {}
