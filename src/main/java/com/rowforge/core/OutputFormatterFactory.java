package com.rowforge.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Factory that returns the appropriate {@link OutputFormatter} for a given format name.
 * Supported formats: SQL (default), CSV, JSON.
 */
public class OutputFormatterFactory {

    public OutputFormatter getFormatter(String format) {
        return switch (format.toUpperCase()) {
            case "CSV" -> new CsvFormatter();
            case "JSON" -> new JsonFormatter();
            default -> new SqlFormatter();
        };
    }

    // ── SQL ─────────────────────────────────────────────────────────────────

    private static class SqlFormatter implements OutputFormatter {
        @Override
        public String format(String tableName, List<String> columnNames, List<List<String>> allRows) {
            StringBuilder sb = new StringBuilder();
            String cols = String.join(", ", columnNames);
            for (List<String> row : allRows) {
                sb.append(String.format("INSERT INTO %s (%s) VALUES (%s);%n",
                        tableName, cols, String.join(", ", row)));
            }
            return sb.toString();
        }
    }

    // ── CSV ─────────────────────────────────────────────────────────────────

    private static class CsvFormatter implements OutputFormatter {
        @Override
        public String format(String tableName, List<String> columnNames, List<List<String>> allRows) {
            StringBuilder sb = new StringBuilder();
            sb.append(String.join(",", columnNames)).append("\n");
            for (List<String> row : allRows) {
                List<String> csvRow = new ArrayList<>();
                for (String val : row) {
                    String stripped = isSqlQuoted(val)
                            ? val.substring(1, val.length() - 1).replace("''", "'")
                            : val;
                    csvRow.add("\"" + stripped.replace("\"", "\"\"") + "\"");
                }
                sb.append(String.join(",", csvRow)).append("\n");
            }
            return sb.toString();
        }
    }

    // ── JSON ────────────────────────────────────────────────────────────────

    private static class JsonFormatter implements OutputFormatter {
        @Override
        public String format(String tableName, List<String> columnNames, List<List<String>> allRows) {
            StringBuilder sb = new StringBuilder();
            sb.append("{\n  \"table\": \"").append(tableName).append("\",\n  \"rows\": [\n");
            for (int i = 0; i < allRows.size(); i++) {
                sb.append("    {");
                List<String> row = allRows.get(i);
                for (int j = 0; j < columnNames.size(); j++) {
                    String val = row.get(j);
                    String jsonVal;
                    if (isSqlQuoted(val)) {
                        String inner = val.substring(1, val.length() - 1).replace("''", "'");
                        jsonVal = "\"" + inner.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
                    } else {
                        jsonVal = val;
                    }
                    sb.append("\"").append(columnNames.get(j)).append("\": ").append(jsonVal);
                    if (j < columnNames.size() - 1)
                        sb.append(", ");
                }
                sb.append("}");
                if (i < allRows.size() - 1)
                    sb.append(",");
                sb.append("\n");
            }
            sb.append("  ]\n}");
            return sb.toString();
        }
    }

    private static boolean isSqlQuoted(String val) {
        return val.length() >= 2 && val.charAt(0) == '\'' && val.charAt(val.length() - 1) == '\'';
    }
}
