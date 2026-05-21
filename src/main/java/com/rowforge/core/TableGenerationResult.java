package com.rowforge.core;

import java.util.List;
import java.util.Map;

public record TableGenerationResult(String output, List<String> pkValues, List<Map<String, String>> rowData) {}
