package com.rowforge.core;

import net.datafaker.Faker;
import net.sf.jsqlparser.statement.create.table.ColumnDefinition;
import net.sf.jsqlparser.statement.create.table.CreateTable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Core engine that generates data for a single table.
 * Orchestrates schema analysis, AI planning, expression evaluation, and output formatting
 * to produce realistic, constraint-respecting fake data.
 */
public class TableDataGenerator {

    private static final Logger logger = LoggerFactory.getLogger(TableDataGenerator.class);

    private final SchemaAnalyzer schemaAnalyzer;
    private final AiGenerationPlanner planner;
    private final ExpressionEvaluator expressionEvaluator;
    private final HeuristicResolver heuristicResolver;
    private final OutputFormatterFactory formatterFactory;

    public TableDataGenerator(SchemaAnalyzer schemaAnalyzer,
                               AiGenerationPlanner planner,
                               ExpressionEvaluator expressionEvaluator,
                               HeuristicResolver heuristicResolver,
                               OutputFormatterFactory formatterFactory) {
        this.schemaAnalyzer = schemaAnalyzer;
        this.planner = planner;
        this.expressionEvaluator = expressionEvaluator;
        this.heuristicResolver = heuristicResolver;
        this.formatterFactory = formatterFactory;
    }

    /**
     * Convenience method for single-table generation without FK pools.
     */
    public String generateForTable(CreateTable createTable, int rows, String format,
                                    Map<String, List<String>> fkValuePools) {
        TableGenerationResult result = generateRowsForTable(createTable, rows, format,
                fkValuePools, Map.of());
        return result.output();
    }

    /**
     * Generates rows for a single table, honouring FK pools, correlated FK pools,
     * PK uniqueness, UNIQUE constraints, and composite UNIQUE groups.
     */
    public TableGenerationResult generateRowsForTable(CreateTable createTable, int rows, String format,
                                                       Map<String, List<String>> fkValuePools,
                                                       Map<String, CorrelatedFK> correlatedFKPools) {
        Faker faker = new Faker();
        Random random = new Random();
        String tableName = createTable.getTable().getName();
        List<ColumnDefinition> columns = createTable.getColumnDefinitions();

        if (columns == null || columns.isEmpty()) {
            throw new IllegalArgumentException("Table '" + tableName + "' has no column definitions.");
        }

        List<String> columnNames = columns.stream()
                .map(ColumnDefinition::getColumnName)
                .toList();

        String pkColumn = schemaAnalyzer.detectPrimaryKeyColumn(createTable);
        Set<String> uniqueColumns = schemaAnalyzer.detectUniqueColumns(createTable);
        List<List<String>> compositeUniqueGroups = schemaAnalyzer.detectCompositeUniqueGroups(createTable);

        List<Set<String>> usedCompositeTuples = new ArrayList<>();
        for (int g = 0; g < compositeUniqueGroups.size(); g++) {
            usedCompositeTuples.add(new LinkedHashSet<>());
        }

        GenerationPlan plan = planner.getAIGenerationPlan(tableName, columns);

        Map<String, ColumnDefinition> columnMap = new LinkedHashMap<>();
        for (ColumnDefinition col : columns) {
            columnMap.put(col.getColumnName(), col);
        }

        Map<String, Set<String>> usedUniqueValues = new LinkedHashMap<>();
        for (String uc : uniqueColumns) {
            usedUniqueValues.put(uc, new LinkedHashSet<>());
        }

        List<List<String>> allRows = new ArrayList<>();
        List<String> pkValues = new ArrayList<>();
        List<Map<String, String>> allRowData = new ArrayList<>();

        for (int i = 0; i < rows; i++) {
            Map<String, String> rowContext = null;
            int compositeRetries = 0;
            boolean compositeDuplicate;

            do {
                compositeDuplicate = false;

                // Step 1: Pre-generate default faker values for ALL columns
                rowContext = new LinkedHashMap<>();
                for (ColumnDefinition col : columns) {
                    String colName = col.getColumnName();
                    if (pkColumn != null && colName.equals(pkColumn)) {
                        rowContext.put(colName, String.valueOf(i + 1));
                    } else if (fkValuePools.containsKey(colName)) {
                        List<String> parentPKs = fkValuePools.get(colName);
                        String fkValue = parentPKs.get(random.nextInt(parentPKs.size()));
                        rowContext.put(colName, fkValue);
                    } else if (colName.toLowerCase().endsWith("_id")) {
                        rowContext.put(colName, String.valueOf(i + 1));
                    } else {
                        String typeFallback = heuristicResolver.getTypeFallbackFaker(col);
                        String fakerStmt = plan.columns().getOrDefault(colName, typeFallback);

                        if (uniqueColumns.contains(colName)) {
                            String strVal = generateUniqueValue(faker, fakerStmt, typeFallback, col,
                                    usedUniqueValues.get(colName), i);
                            rowContext.put(colName, strVal);
                        } else {
                            Object rawVal = executeFakerStatement(faker, fakerStmt);
                            if (rawVal == null) {
                                rawVal = executeFakerStatement(faker, typeFallback);
                            }
                            String strVal = rawVal != null ? rawVal.toString() : "";
                            String dataType = col.getColDataType().getDataType().toUpperCase();
                            strVal = formatValueForType(strVal, dataType);
                            rowContext.put(colName, strVal);
                        }
                    }
                }

                // Step 1b: Apply correlated FK fixes
                for (CorrelatedFK corr : correlatedFKPools.values()) {
                    String correlatingVal = rowContext.get(corr.correlatingColumn());
                    if (correlatingVal != null) {
                        List<String> filtered = corr.groupedValues().get(correlatingVal);
                        if (filtered != null && !filtered.isEmpty()) {
                            rowContext.put(corr.fkColumn(), filtered.get(random.nextInt(filtered.size())));
                        }
                    }
                }

                // Step 1c: Check composite uniqueness
                for (int g = 0; g < compositeUniqueGroups.size(); g++) {
                    List<String> group = compositeUniqueGroups.get(g);
                    StringBuilder key = new StringBuilder();
                    for (String col : group) {
                        if (key.length() > 0) key.append("||");
                        key.append(rowContext.getOrDefault(col, ""));
                    }
                    if (usedCompositeTuples.get(g).contains(key.toString())) {
                        compositeDuplicate = true;
                        break;
                    }
                }

                compositeRetries++;
            } while (compositeDuplicate && compositeRetries < 100);

            // Register composite tuples
            for (int g = 0; g < compositeUniqueGroups.size(); g++) {
                List<String> group = compositeUniqueGroups.get(g);
                StringBuilder key = new StringBuilder();
                for (String col : group) {
                    if (key.length() > 0) key.append("||");
                    key.append(rowContext.getOrDefault(col, ""));
                }
                usedCompositeTuples.get(g).add(key.toString());
            }

            // Step 2: Apply correlations
            for (CorrelationGroup corr : plan.correlations()) {
                for (Map.Entry<String, String> derived : corr.derived().entrySet()) {
                    String colName = derived.getKey();
                    if (columnMap.containsKey(colName)) {
                        String derivedVal = expressionEvaluator.applyTemplate(derived.getValue(), rowContext);
                        derivedVal = expressionEvaluator.evaluateDerivedExpression(derivedVal);
                        rowContext.put(colName, derivedVal);
                    }
                }
            }

            if (pkColumn != null) {
                pkValues.add(rowContext.get(pkColumn));
            }

            allRowData.add(new LinkedHashMap<>(rowContext));

            // Step 3: Build the full row in column order with proper quoting
            List<String> rowValues = new ArrayList<>();
            for (ColumnDefinition col : columns) {
                String colName = col.getColumnName();
                String val = rowContext.get(colName);
                if (val == null || "NULL".equalsIgnoreCase(val)) {
                    rowValues.add("NULL");
                } else if (isSqlFunctionExpression(val)) {
                    rowValues.add(val);
                } else {
                    String typeName = col.getColDataType().getDataType().toUpperCase();
                    val = formatValueForType(val, typeName);
                    boolean needsQuotes = isStringType(typeName) || isDateType(typeName);
                    rowValues.add(needsQuotes ? quote(val) : val);
                }
            }
            allRows.add(rowValues);
        }

        String tableOutput = formatterFactory.getFormatter(format).format(tableName, columnNames, allRows);
        return new TableGenerationResult(tableOutput, pkValues, allRowData);
    }

    private String generateUniqueValue(Faker faker, String fakerStmt, String typeFallback,
                                        ColumnDefinition col, Set<String> usedValues, int rowIndex) {
        String dataType = col.getColDataType().getDataType().toUpperCase();
        int maxAttempts = 50;

        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            Object rawVal = executeFakerStatement(faker, fakerStmt);
            if (rawVal == null) {
                rawVal = executeFakerStatement(faker, typeFallback);
            }
            String strVal = rawVal != null ? rawVal.toString() : "";
            strVal = formatValueForType(strVal, dataType);

            if (!usedValues.contains(strVal)) {
                usedValues.add(strVal);
                return strVal;
            }
        }

        Object rawVal = executeFakerStatement(faker, fakerStmt);
        if (rawVal == null) {
            rawVal = executeFakerStatement(faker, typeFallback);
        }
        String strVal = rawVal != null ? rawVal.toString() : "val";
        strVal = formatValueForType(strVal, dataType);
        String uniqueVal = strVal + "_" + (rowIndex + 1);
        usedValues.add(uniqueVal);
        return uniqueVal;
    }

    Object executeFakerStatement(Faker faker, String statement) {
        try {
            if (statement == null || statement.isBlank()) {
                return faker.lorem().word();
            }

            String chain = statement.trim();
            if (chain.startsWith("faker.")) {
                chain = chain.substring("faker.".length());
            }

            chain = chain.replaceAll("(past|future)\\(0\\s*,", "$1(1,");

            List<MethodCall> calls = parseMethodChain(chain, statement);
            if (calls.isEmpty()) {
                throw new IllegalArgumentException("Invalid faker statement syntax: " + statement);
            }

            Object current = faker;
            for (MethodCall call : calls) {
                Object[] args = parseArguments(call.argsStr());
                Method method = findCompatibleMethod(current.getClass(), call.methodName(), args);
                if (method == null) {
                    throw new NoSuchMethodException(current.getClass().getName() + "." + call.methodName());
                }
                Object[] coercedArgs = coerceArgumentsForMethod(method, args);
                current = method.invoke(current, coercedArgs);
            }

            return current;
        } catch (Exception e) {
            logger.debug("Error executing Faker statement '{}': {}", statement, e.getMessage());
            return null;
        }
    }

    private record MethodCall(String methodName, String argsStr) {}

    private List<MethodCall> parseMethodChain(String chain, String originalStatement) {
        List<MethodCall> calls = new ArrayList<>();
        int i = 0;
        int len = chain.length();
        while (i < len) {
            if (chain.charAt(i) == '.') i++;
            if (i >= len) break;

            int nameStart = i;
            while (i < len && (Character.isLetterOrDigit(chain.charAt(i)) || chain.charAt(i) == '_'))
                i++;
            String methodName = chain.substring(nameStart, i);
            if (i >= len || chain.charAt(i) != '(') {
                calls.add(new MethodCall(methodName, ""));
                continue;
            }

            i++; // skip opening '('
            int argsStart = i;
            int depth = 1;
            while (i < len && depth > 0) {
                char c = chain.charAt(i);
                if (c == '(') depth++;
                else if (c == ')') depth--;
                i++;
            }
            if (depth != 0) {
                throw new IllegalArgumentException("Unmatched parentheses in faker statement: " + originalStatement);
            }
            String argsStr = chain.substring(argsStart, i - 1);
            calls.add(new MethodCall(methodName, argsStr));
        }
        return calls;
    }

    private Object[] parseArguments(String argsStr) {
        if (argsStr == null || argsStr.isBlank()) {
            return new Object[0];
        }
        List<String> argParts = splitArguments(argsStr);
        Object[] args = new Object[argParts.size()];
        for (int i = 0; i < argParts.size(); i++) {
            args[i] = parseArgument(argParts.get(i));
        }
        return args;
    }

    private List<String> splitArguments(String argsStr) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;

        for (int i = 0; i < argsStr.length(); i++) {
            char c = argsStr.charAt(i);
            if (c == '\'' && !inDoubleQuote) {
                inSingleQuote = !inSingleQuote;
            } else if (c == '"' && !inSingleQuote) {
                inDoubleQuote = !inDoubleQuote;
            } else if (c == '(' && !inSingleQuote && !inDoubleQuote) {
                depth++;
            } else if (c == ')' && !inSingleQuote && !inDoubleQuote && depth > 0) {
                depth--;
            }

            if (c == ',' && depth == 0 && !inSingleQuote && !inDoubleQuote) {
                parts.add(current.toString().trim());
                current.setLength(0);
                continue;
            }
            current.append(c);
        }

        if (!current.isEmpty()) {
            parts.add(current.toString().trim());
        }
        return parts;
    }

    private Object parseArgument(String arg) {
        String trimmed = arg == null ? "" : arg.trim();
        if (trimmed.isEmpty()) return "";

        if ((trimmed.startsWith("\"") && trimmed.endsWith("\""))
                || (trimmed.startsWith("'") && trimmed.endsWith("'"))) {
            return trimmed.substring(1, trimmed.length() - 1);
        }

        if ("true".equalsIgnoreCase(trimmed) || "false".equalsIgnoreCase(trimmed)) {
            return Boolean.parseBoolean(trimmed);
        }

        try { return Integer.parseInt(trimmed); } catch (NumberFormatException ignored) {}
        try { return Long.parseLong(trimmed); } catch (NumberFormatException ignored) {}
        try { return Double.parseDouble(trimmed); } catch (NumberFormatException ignored) {}

        if (trimmed.contains("(") && trimmed.endsWith(")")) {
            Object staticResult = resolveStaticMethodCall(trimmed);
            if (staticResult != null) return staticResult;
        }

        Object enumOrStaticField = resolveEnumOrStaticField(trimmed);
        if (enumOrStaticField != null) return enumOrStaticField;

        return trimmed;
    }

    private Object resolveStaticMethodCall(String expr) {
        int parenIdx = expr.indexOf('(');
        if (parenIdx <= 0) return null;

        String qualifiedMethod = expr.substring(0, parenIdx);
        String argsStr = expr.substring(parenIdx + 1, expr.length() - 1);

        int lastDot = qualifiedMethod.lastIndexOf('.');
        if (lastDot <= 0) return null;

        String className = qualifiedMethod.substring(0, lastDot);
        String methodName = qualifiedMethod.substring(lastDot + 1);

        try {
            Class<?> clazz = Class.forName(className);
            Object[] args = parseArguments(argsStr);
            Method method = findCompatibleMethod(clazz, methodName, args);
            if (method != null && java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
                Object[] coercedArgs = coerceArgumentsForMethod(method, args);
                return method.invoke(null, coercedArgs);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private Object resolveEnumOrStaticField(String value) {
        int lastDot = value.lastIndexOf('.');
        if (lastDot <= 0 || lastDot == value.length() - 1) return null;

        String className = value.substring(0, lastDot);
        String fieldName = value.substring(lastDot + 1);
        try {
            Class<?> clazz = Class.forName(className);
            if (clazz.isEnum()) {
                @SuppressWarnings({"rawtypes", "unchecked"})
                Object enumValue = Enum.valueOf((Class<? extends Enum>) clazz.asSubclass(Enum.class), fieldName);
                return enumValue;
            }
            Field field = clazz.getField(fieldName);
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                return field.get(null);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private Method findCompatibleMethod(Class<?> clazz, String methodName, Object[] args) {
        for (Method method : clazz.getMethods()) {
            if (!method.getName().equals(methodName) || method.getParameterCount() != args.length) continue;

            Class<?>[] paramTypes = method.getParameterTypes();
            boolean compatible = true;
            for (int i = 0; i < paramTypes.length; i++) {
                if (!isArgumentCompatible(paramTypes[i], args[i])) { compatible = false; break; }
            }
            if (compatible) return method;
        }

        for (Method method : clazz.getMethods()) {
            if (!method.getName().equals(methodName) || !method.isVarArgs()) continue;
            Class<?>[] paramTypes = method.getParameterTypes();
            int fixedCount = paramTypes.length - 1;
            if (args.length < fixedCount) continue;

            boolean compatible = true;
            for (int i = 0; i < fixedCount; i++) {
                if (!isArgumentCompatible(paramTypes[i], args[i])) { compatible = false; break; }
            }
            if (!compatible) continue;

            Class<?> componentType = paramTypes[fixedCount].getComponentType();
            for (int i = fixedCount; i < args.length; i++) {
                if (!isArgumentCompatible(componentType, args[i])) { compatible = false; break; }
            }
            if (compatible) return method;
        }
        return null;
    }

    private boolean isArgumentCompatible(Class<?> paramType, Object arg) {
        if (arg == null) return !paramType.isPrimitive();

        Class<?> argType = arg.getClass();
        if (paramType.isAssignableFrom(argType)) return true;

        if (paramType.isPrimitive()) {
            return switch (paramType.getName()) {
                case "int", "long", "double", "float", "short", "byte" -> arg instanceof Number;
                case "boolean" -> arg instanceof Boolean;
                case "char" -> arg instanceof Character || (arg instanceof String s && s.length() == 1);
                default -> false;
            };
        }

        return paramType.isEnum() && arg instanceof String;
    }

    private Object[] coerceArgumentsForMethod(Method method, Object[] args) {
        Class<?>[] paramTypes = method.getParameterTypes();
        if (!method.isVarArgs()) {
            Object[] coerced = new Object[args.length];
            for (int i = 0; i < args.length; i++) {
                coerced[i] = coerceArgument(paramTypes[i], args[i]);
            }
            return coerced;
        }

        int fixedCount = paramTypes.length - 1;
        Object[] coerced = new Object[paramTypes.length];
        for (int i = 0; i < fixedCount; i++) {
            coerced[i] = coerceArgument(paramTypes[i], args[i]);
        }

        Class<?> componentType = paramTypes[fixedCount].getComponentType();
        Object varargArray = Array.newInstance(componentType, args.length - fixedCount);
        for (int i = fixedCount; i < args.length; i++) {
            Array.set(varargArray, i - fixedCount, coerceArgument(componentType, args[i]));
        }
        coerced[fixedCount] = varargArray;
        return coerced;
    }

    private Object coerceArgument(Class<?> targetType, Object arg) {
        if (arg == null) return null;
        if (targetType.isAssignableFrom(arg.getClass())) return arg;

        if (targetType.isPrimitive()) {
            if (arg instanceof Number number) {
                return switch (targetType.getName()) {
                    case "int" -> number.intValue();
                    case "long" -> number.longValue();
                    case "double" -> number.doubleValue();
                    case "float" -> number.floatValue();
                    case "short" -> number.shortValue();
                    case "byte" -> number.byteValue();
                    default -> arg;
                };
            }
            if (targetType == char.class && arg instanceof String s && s.length() == 1) {
                return s.charAt(0);
            }
            return arg;
        }

        if (targetType.isEnum() && arg instanceof String s) {
            @SuppressWarnings({"rawtypes", "unchecked"})
            Object enumValue = Enum.valueOf((Class<? extends Enum>) targetType.asSubclass(Enum.class), s);
            return enumValue;
        }

        return arg;
    }

    // ── Value formatting helpers ─────────────────────────────────────────────

    String formatValueForType(String value, String dataType) {
        if (value == null || value.isEmpty()) return value;
        if ("DATE".equals(dataType)) {
            try {
                if (value.contains(" ")) {
                    return value.substring(0, value.indexOf(' '));
                }
                try {
                    LocalDate parsed = LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE);
                    return parsed.toString();
                } catch (Exception ignored) {}
                try {
                    java.util.Date d = new java.text.SimpleDateFormat(
                            "EEE MMM dd HH:mm:ss zzz yyyy", java.util.Locale.ENGLISH).parse(value);
                    return d.toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString();
                } catch (Exception ignored) {}
            } catch (Exception ignored) {}
        }
        return value;
    }

    private boolean isStringType(String sqlType) {
        return sqlType.matches("VARCHAR|CHAR|TEXT|STRING|LONGTEXT|MEDIUMTEXT|CLOB|.*TEXT.*");
    }

    private boolean isDateType(String sqlType) {
        return sqlType.matches("DATE|DATETIME|TIMESTAMP|TIME");
    }

    private boolean isSqlFunctionExpression(String val) {
        return false;
    }

    private String quote(String value) {
        return "'" + value.replace("'", "''") + "'";
    }
}
