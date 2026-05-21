package com.rowforge.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.sf.jsqlparser.statement.create.table.ColumnDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Handles all interaction with the AI model to produce a {@link GenerationPlan}
 * for a given table schema. Incorporates deterministic pre-resolution and
 * correlation detection via {@link HeuristicResolver} and {@link SchemaAnalyzer}.
 */
public class AiGenerationPlanner {

    private static final Logger logger = LoggerFactory.getLogger(AiGenerationPlanner.class);

    private static final Pattern CHECK_IN_PATTERN = Pattern.compile(
            "CHECK\\s*\\(\\s*\\w+\\s+IN\\s*\\(([^)]+)\\)", Pattern.CASE_INSENSITIVE);

    private final AiPlanner aiPlanner;
    private final ObjectMapper objectMapper;
    private final HeuristicResolver heuristicResolver;
    private final SchemaAnalyzer schemaAnalyzer;
    private final Map<String, GenerationPlan> planCache = new ConcurrentHashMap<>();

    public AiGenerationPlanner(AiPlanner aiPlanner,
                                ObjectMapper objectMapper,
                                HeuristicResolver heuristicResolver,
                                SchemaAnalyzer schemaAnalyzer) {
        this.aiPlanner = aiPlanner;
        this.objectMapper = objectMapper;
        this.heuristicResolver = heuristicResolver;
        this.schemaAnalyzer = schemaAnalyzer;
    }

    /**
     * Returns (or computes and caches) a {@link GenerationPlan} for the given table.
     * Phase 1 pre-resolves deterministic columns; remaining columns are sent to the LLM.
     */
    public GenerationPlan getAIGenerationPlan(String tableName, List<ColumnDefinition> columns) {
        String cacheKey = buildSchemaKey(tableName, columns);
        GenerationPlan cached = planCache.get(cacheKey);
        if (cached != null) {
            logger.debug("AI generation plan cache hit for table '{}'", tableName);
            return cached;
        }

        // Phase 1: Pre-resolve deterministic columns
        Map<String, String> preResolved = new LinkedHashMap<>();
        for (ColumnDefinition col : columns) {
            String colName = col.getColumnName();
            String colNameLower = colName.toLowerCase();
            String dataType = col.getColDataType().getDataType().toUpperCase();

            if (colNameLower.equals("id") || colNameLower.endsWith("_id")
                    || dataType.equals("SERIAL") || dataType.equals("BIGSERIAL")) {
                preResolved.put(colName, "faker.number().numberBetween(1, 10000)");
            } else if (dataType.equals("BOOLEAN") || dataType.equals("BOOL")) {
                preResolved.put(colName, "faker.bool().bool()");
            } else if (dataType.equals("ENUM")) {
                String enumExpr = col.getColDataType().toString();
                List<String> values = schemaAnalyzer.parseEnumValues(enumExpr);
                if (!values.isEmpty()) {
                    String optionArgs = values.stream()
                            .map(v -> "\"" + v + "\"")
                            .reduce((a, b) -> a + ", " + b)
                            .orElse("");
                    preResolved.put(colName, "faker.options().option(" + optionArgs + ")");
                }
            }

            // Parse CHECK (col IN ('val1', 'val2', ...)) constraints
            if (!preResolved.containsKey(colName)) {
                List<String> specs = col.getColumnSpecs();
                if (specs != null && !specs.isEmpty()) {
                    String joinedSpecs = String.join(" ", specs);
                    Matcher checkInMatcher = CHECK_IN_PATTERN.matcher(joinedSpecs);
                    if (checkInMatcher.find()) {
                        List<String> values = schemaAnalyzer.parseEnumValues(checkInMatcher.group(1));
                        if (!values.isEmpty()) {
                            String optionArgs = values.stream()
                                    .map(v -> "\"" + v + "\"")
                                    .reduce((a, b) -> a + ", " + b)
                                    .orElse("");
                            preResolved.put(colName, "faker.options().option(" + optionArgs + ")");
                        }
                    }
                }
            }

            // Phase 1b: Pre-resolve columns with known semantic names
            if (!preResolved.containsKey(colName)) {
                String semanticFaker = heuristicResolver.getSemanticPreResolution(colNameLower, dataType);
                if (semanticFaker != null) {
                    preResolved.put(colName, semanticFaker);
                }
            }
        }

        // Phase 1c: Detect deterministic correlations from well-known column name patterns.
        List<CorrelationGroup> deterministicCorrelations =
                heuristicResolver.detectDeterministicCorrelations(columns);

        try {
            String safeTableName = tableName.replaceAll("[^a-zA-Z0-9_]", "");

            StringBuilder columnsInfo = new StringBuilder();
            for (ColumnDefinition col : columns) {
                if (preResolved.containsKey(col.getColumnName())) {
                    continue;
                }
                String safeColName = col.getColumnName().replaceAll("[^a-zA-Z0-9_]", "");
                String dataType = col.getColDataType().toString().replaceAll("[^a-zA-Z0-9_() ,]", "");
                List<String> specs = col.getColumnSpecs();
                String specsStr = "";
                if (specs != null && !specs.isEmpty()) {
                    specsStr = " " + specs.stream()
                            .map(s -> s.replaceAll("[^a-zA-Z0-9_() ,'\".]", ""))
                            .reduce((a, b) -> a + " " + b)
                            .orElse("");
                }
                columnsInfo.append(String.format("- %s (%s%s)\n", safeColName, dataType, specsStr));
            }

            String response = aiPlanner.getPlan(safeTableName, columnsInfo.toString());

            logger.debug("AI generation plan: {}", response);
            GenerationPlan llmPlan = parseGenerationPlan(response);

            Map<String, String> mergedColumns = new LinkedHashMap<>(preResolved);
            mergedColumns.putAll(llmPlan.columns());
            List<CorrelationGroup> mergedCorrelations =
                    heuristicResolver.mergeCorrelations(deterministicCorrelations, llmPlan.correlations());
            GenerationPlan plan = new GenerationPlan(mergedColumns, mergedCorrelations);
            planCache.put(cacheKey, plan);
            return plan;

        } catch (Exception e) {
            logger.warn("Failed to get AI generation plan, using defaults: {}", e.getMessage());
            GenerationPlan fallback = new GenerationPlan(preResolved, deterministicCorrelations);
            planCache.put(cacheKey, fallback);
            return fallback;
        }
    }

    /**
     * Parses a raw JSON string (from the LLM) into a {@link GenerationPlan}.
     */
    @SuppressWarnings("unchecked")
    public GenerationPlan parseGenerationPlan(String response) {
        try {
            String jsonString = response.trim();
            if (jsonString.contains("```json")) {
                jsonString = jsonString.substring(jsonString.indexOf("```json") + 7, jsonString.lastIndexOf("```"));
            } else if (jsonString.contains("```")) {
                jsonString = jsonString.substring(jsonString.indexOf("```") + 3, jsonString.lastIndexOf("```"));
            }
            jsonString = jsonString.trim();

            Map<String, Object> raw = objectMapper.readValue(jsonString, Map.class);

            Map<String, String> columns;
            Object columnsObj = raw.get("columns");
            if (columnsObj instanceof Map) {
                columns = new HashMap<>();
                for (Map.Entry<String, Object> e : ((Map<String, Object>) columnsObj).entrySet()) {
                    columns.put(e.getKey(), String.valueOf(e.getValue()));
                }
            } else {
                columns = objectMapper.readValue(jsonString, Map.class);
                return new GenerationPlan(columns, List.of());
            }

            List<CorrelationGroup> correlations = new ArrayList<>();
            Object corrObj = raw.get("correlations");
            if (corrObj instanceof List<?> corrList) {
                for (Object item : corrList) {
                    if (item instanceof Map<?, ?> groupMap) {
                        Object groupLabel = groupMap.get("group");
                        String group = groupLabel != null ? String.valueOf(groupLabel) : "unknown";
                        List<String> base = new ArrayList<>();
                        Object baseObj = groupMap.get("base");
                        if (baseObj instanceof List<?> baseList) {
                            for (Object b : baseList)
                                base.add(String.valueOf(b));
                        }
                        Map<String, String> derived = new HashMap<>();
                        Object derivedObj = groupMap.get("derived");
                        if (derivedObj instanceof Map<?, ?> derivedMap) {
                            for (Map.Entry<?, ?> e : derivedMap.entrySet()) {
                                derived.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                            }
                        }
                        if (!base.isEmpty()) {
                            correlations.add(new CorrelationGroup(group, base, derived));
                        }
                    }
                }
            }

            return new GenerationPlan(columns, correlations);
        } catch (Exception e) {
            logger.error("Failed to parse AI generation plan: {}", e.getMessage());
            return new GenerationPlan(new HashMap<>(), List.of());
        }
    }

    private String buildSchemaKey(String tableName, List<ColumnDefinition> columns) {
        StringBuilder sb = new StringBuilder(tableName);
        for (ColumnDefinition col : columns) {
            sb.append('|').append(col.getColumnName())
              .append(':').append(col.getColDataType().toString());
            List<String> specs = col.getColumnSpecs();
            if (specs != null && !specs.isEmpty()) {
                sb.append(':').append(String.join(" ", specs));
            }
        }
        return sb.toString();
    }
}
