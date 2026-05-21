package com.rowforge.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Evaluates the custom template expression language used in correlation groups.
 * Handles placeholder substitution, conditionals (IF/THEN/ELSE), date offsets, and arithmetic.
 */
public class ExpressionEvaluator {

    private static final Logger logger = LoggerFactory.getLogger(ExpressionEvaluator.class);

    private static final DateTimeFormatter DATETIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final DateTimeFormatter FLEXIBLE_DATETIME_FORMATTER = new DateTimeFormatterBuilder()
            .appendPattern("yyyy-MM-dd HH:mm:ss")
            .optionalStart().appendFraction(java.time.temporal.ChronoField.NANO_OF_SECOND, 0, 9, true).optionalEnd()
            .toFormatter();

    private static final Pattern DATE_OFFSET_PATTERN = Pattern.compile(
            "(.+?)\\s*\\+\\s*(\\d+)\\s+(days?|hours?|minutes?)", Pattern.CASE_INSENSITIVE);

    private static final Pattern IF_THEN_PATTERN = Pattern.compile(
            "IF\\s+\\{?(\\w+)\\}?\\s*==\\s*'([^']*)'\\s+THEN\\s+(.*?)(?:\\s+ELSE\\s+(.*))?",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern MULTI_IF_SEPARATOR = Pattern.compile("\\s*\\|\\|\\s*");

    private static final Pattern ARITHMETIC_INDICATOR = Pattern.compile(
            "[+\\-*/]|ROUND\\s*\\(", Pattern.CASE_INSENSITIVE);

    private static final Pattern DATE_LIKE_PATTERN = Pattern.compile(
            "^\\d{4}-\\d{2}-\\d{2}");

    /**
     * Substitutes {@code {column_name}} placeholders in a template string with values from context.
     */
    public String applyTemplate(String template, Map<String, String> context) {
        String result = template;
        for (Map.Entry<String, String> entry : context.entrySet()) {
            result = result.replace("{" + entry.getKey() + "}", entry.getValue());
        }
        return result;
    }

    /**
     * Evaluates a derived expression after placeholder substitution.
     * Handles conditionals (IF/THEN/ELSE), date offsets, NULL, true/false, arithmetic, and plain values.
     */
    public String evaluateDerivedExpression(String expr) {
        if (expr == null || expr.isBlank()) return "NULL";
        String trimmed = expr.trim();

        if ("NULL".equalsIgnoreCase(trimmed)) return "NULL";
        if ("true".equalsIgnoreCase(trimmed)) return "true";
        if ("false".equalsIgnoreCase(trimmed)) return "false";

        // Multi-conditional: "IF ... THEN ... || IF ... THEN ... ELSE ..."
        if (trimmed.toUpperCase().startsWith("IF ") && trimmed.contains("||")) {
            return evaluateMultiConditional(trimmed);
        }

        // Single conditional: "IF {col} == 'val' THEN result ELSE fallback"
        if (trimmed.toUpperCase().startsWith("IF ")) {
            return evaluateSingleConditional(trimmed);
        }

        // Date offset: "2025-03-20 14:30:00 + 3 days"
        Matcher dateOffsetMatcher = DATE_OFFSET_PATTERN.matcher(trimmed);
        if (dateOffsetMatcher.matches()) {
            return evaluateDateOffset(dateOffsetMatcher.group(1).trim(),
                    Integer.parseInt(dateOffsetMatcher.group(2)),
                    dateOffsetMatcher.group(3).trim());
        }

        // Arithmetic: "29.99 * 3", "ROUND(100 * 0.21, 2)", "100 + 21"
        if (looksArithmetic(trimmed)) {
            try {
                double result = evaluateArithmetic(trimmed);
                if (result == Math.floor(result) && !Double.isInfinite(result)) {
                    return String.valueOf((long) result);
                }
                return String.valueOf(result);
            } catch (Exception e) {
                logger.debug("Arithmetic evaluation failed for '{}': {}", trimmed, e.getMessage());
            }
        }

        return trimmed;
    }

    private String evaluateMultiConditional(String expr) {
        String[] branches = MULTI_IF_SEPARATOR.split(expr);
        for (String branch : branches) {
            branch = branch.trim();
            if (branch.toUpperCase().startsWith("IF ")) {
                String result = evaluateSingleConditional(branch);
                if (result != null) {
                    return result;
                }
            } else {
                return evaluateDerivedExpression(branch);
            }
        }
        return "NULL";
    }

    private String evaluateSingleConditional(String expr) {
        Matcher m = IF_THEN_PATTERN.matcher(expr.trim());
        if (!m.matches()) {
            logger.debug("Could not parse conditional expression: {}", expr);
            return null;
        }

        String stripped = expr.trim();
        if (stripped.toUpperCase().startsWith("IF ")) stripped = stripped.substring(3).trim();

        int eqIdx = stripped.indexOf("==");
        if (eqIdx < 0) return null;

        String leftSide = stripped.substring(0, eqIdx).trim();
        String rest = stripped.substring(eqIdx + 2).trim();

        if (!rest.startsWith("'")) return null;
        int closeQuote = rest.indexOf("'", 1);
        if (closeQuote < 0) return null;
        String expectedValue = rest.substring(1, closeQuote);

        String afterQuote = rest.substring(closeQuote + 1).trim();
        if (!afterQuote.toUpperCase().startsWith("THEN ")) return null;
        String thenPart = afterQuote.substring(5).trim();

        String thenResult;
        String elseResult = null;
        int elseIdx = findTopLevelElse(thenPart);
        if (elseIdx >= 0) {
            thenResult = thenPart.substring(0, elseIdx).trim();
            elseResult = thenPart.substring(elseIdx + 4).trim();
        } else {
            thenResult = thenPart;
        }

        boolean conditionMet = leftSide.equals(expectedValue);
        if (conditionMet) {
            return evaluateDerivedExpression(thenResult);
        } else if (elseResult != null) {
            return evaluateDerivedExpression(elseResult);
        }
        return null;
    }

    private int findTopLevelElse(String s) {
        String upper = s.toUpperCase();
        int depth = 0;
        for (int i = 0; i < upper.length() - 5; i++) {
            if (upper.startsWith("IF ", i)) depth++;
            if (depth == 0 && (i == 0 || s.charAt(i - 1) == ' ') && upper.startsWith("ELSE", i)) {
                int afterElse = i + 4;
                if (afterElse >= upper.length() || s.charAt(afterElse) == ' ') {
                    return i;
                }
            }
            if (upper.startsWith("THEN ", i) && depth > 0) depth--;
        }
        return -1;
    }

    private String evaluateDateOffset(String dateStr, int amount, String unit) {
        try {
            LocalDateTime base;
            try {
                base = LocalDateTime.parse(dateStr, FLEXIBLE_DATETIME_FORMATTER);
            } catch (Exception e1) {
                base = LocalDate.parse(dateStr, DateTimeFormatter.ofPattern("yyyy-MM-dd")).atStartOfDay();
            }
            String unitLower = unit.toLowerCase();
            LocalDateTime result = switch (unitLower.replaceAll("s$", "")) {
                case "hour" -> base.plus(amount, ChronoUnit.HOURS);
                case "minute" -> base.plus(amount, ChronoUnit.MINUTES);
                default -> base.plus(amount, ChronoUnit.DAYS);
            };
            return result.format(DATETIME_FORMATTER);
        } catch (Exception e) {
            logger.warn("Failed to evaluate date offset '{}' + {} {}: {}", dateStr, amount, unit, e.getMessage());
            return dateStr;
        }
    }

    private boolean looksArithmetic(String expr) {
        if (DATE_LIKE_PATTERN.matcher(expr).find()) {
            return false;
        }
        return ARITHMETIC_INDICATOR.matcher(expr).find() && expr.matches(".*\\d.*");
    }

    /**
     * Evaluates arithmetic expressions with +, -, *, /, parentheses, and ROUND(expr, decimals).
     * Uses a simple recursive-descent parser.
     */
    public double evaluateArithmetic(String expr) {
        String normalized = expr.trim();
        double[] result = parseAddSub(normalized, new int[]{0});
        return result[0];
    }

    private double[] parseAddSub(String expr, int[] pos) {
        double[] left = parseMulDiv(expr, pos);
        while (pos[0] < expr.length()) {
            skipSpaces(expr, pos);
            if (pos[0] >= expr.length()) break;
            char op = expr.charAt(pos[0]);
            if (op == '+' || op == '-') {
                pos[0]++;
                double[] right = parseMulDiv(expr, pos);
                left[0] = (op == '+') ? left[0] + right[0] : left[0] - right[0];
            } else {
                break;
            }
        }
        return left;
    }

    private double[] parseMulDiv(String expr, int[] pos) {
        double[] left = parseUnary(expr, pos);
        while (pos[0] < expr.length()) {
            skipSpaces(expr, pos);
            if (pos[0] >= expr.length()) break;
            char op = expr.charAt(pos[0]);
            if (op == '*' || op == '/') {
                pos[0]++;
                double[] right = parseUnary(expr, pos);
                left[0] = (op == '*') ? left[0] * right[0] : left[0] / right[0];
            } else {
                break;
            }
        }
        return left;
    }

    private double[] parseUnary(String expr, int[] pos) {
        skipSpaces(expr, pos);
        if (pos[0] < expr.length() && expr.charAt(pos[0]) == '-') {
            pos[0]++;
            double[] val = parseAtom(expr, pos);
            val[0] = -val[0];
            return val;
        }
        return parseAtom(expr, pos);
    }

    private double[] parseAtom(String expr, int[] pos) {
        skipSpaces(expr, pos);
        if (pos[0] >= expr.length()) {
            throw new IllegalArgumentException("Unexpected end of arithmetic expression");
        }

        // ROUND(expr, decimals)
        if (expr.length() - pos[0] >= 5 && expr.substring(pos[0], pos[0] + 5).equalsIgnoreCase("ROUND")) {
            pos[0] += 5;
            skipSpaces(expr, pos);
            if (pos[0] < expr.length() && expr.charAt(pos[0]) == '(') {
                pos[0]++;
                double[] inner = parseAddSub(expr, pos);
                skipSpaces(expr, pos);
                if (pos[0] < expr.length() && expr.charAt(pos[0]) == ',') {
                    pos[0]++;
                    double[] decimals = parseAddSub(expr, pos);
                    skipSpaces(expr, pos);
                    if (pos[0] < expr.length() && expr.charAt(pos[0]) == ')') {
                        pos[0]++;
                    }
                    double factor = Math.pow(10, (int) decimals[0]);
                    inner[0] = Math.round(inner[0] * factor) / factor;
                    return inner;
                }
                skipSpaces(expr, pos);
                if (pos[0] < expr.length() && expr.charAt(pos[0]) == ')') {
                    pos[0]++;
                }
                inner[0] = Math.round(inner[0]);
                return inner;
            }
        }

        // Parenthesized sub-expression
        if (expr.charAt(pos[0]) == '(') {
            pos[0]++;
            double[] val = parseAddSub(expr, pos);
            skipSpaces(expr, pos);
            if (pos[0] < expr.length() && expr.charAt(pos[0]) == ')') {
                pos[0]++;
            }
            return val;
        }

        // Number literal
        int start = pos[0];
        while (pos[0] < expr.length() && (Character.isDigit(expr.charAt(pos[0])) || expr.charAt(pos[0]) == '.')) {
            pos[0]++;
        }
        if (pos[0] == start) {
            throw new IllegalArgumentException("Expected number at position " + pos[0] + " in: " + expr);
        }
        return new double[]{Double.parseDouble(expr.substring(start, pos[0]))};
    }

    private void skipSpaces(String expr, int[] pos) {
        while (pos[0] < expr.length() && expr.charAt(pos[0]) == ' ') {
            pos[0]++;
        }
    }
}
