package com.rowforge.core;

import net.sf.jsqlparser.statement.create.table.ColumnDefinition;

import java.util.*;

/**
 * Provides deterministic (non-AI) heuristics for data generation:
 * semantic pre-resolution of column names, type-based fallbacks,
 * and deterministic correlation detection from column name patterns.
 */
public class HeuristicResolver {

    /**
     * Pre-resolves columns with well-known semantic names, bypassing the AI entirely.
     * Returns a faker statement if the column name is recognized, or null otherwise.
     */
    public String getSemanticPreResolution(String colNameLower, String dataType) {
        boolean isDateType = dataType.equals("DATE") || dataType.equals("DATETIME") || dataType.equals("TIMESTAMP");
        boolean isIntType = dataType.equals("INT") || dataType.equals("INTEGER") || dataType.equals("BIGINT")
                || dataType.equals("SMALLINT") || dataType.equals("TINYINT");
        boolean isDecimalType = dataType.equals("DECIMAL") || dataType.equals("NUMERIC")
                || dataType.equals("FLOAT") || dataType.equals("DOUBLE") || dataType.equals("REAL");
        boolean isStringType = dataType.equals("VARCHAR") || dataType.equals("CHAR") || dataType.equals("TEXT")
                || dataType.matches(".*TEXT.*") || dataType.equals("STRING") || dataType.equals("CLOB");

        // ── Date columns ─────────────────────────────────────────────────────
        if (isDateType) {
            if (colNameLower.contains("birth") || colNameLower.contains("dob")) {
                return "faker.date().birthday(18, 65)";
            }
        }

        // ── Integer columns ───────────────────────────────────────────────────
        if (isIntType) {
            if (colNameLower.contains("year")) {
                return "faker.number().numberBetween(2020, 2027)";
            }
            if (colNameLower.contains("capacity") || colNameLower.contains("size")) {
                return "faker.number().numberBetween(20, 200)";
            }
            if (colNameLower.contains("credit")) {
                return "faker.number().numberBetween(1, 6)";
            }
            if (colNameLower.contains("age")) {
                return "faker.number().numberBetween(18, 80)";
            }
            if (colNameLower.contains("qty") || colNameLower.contains("quantity")
                    || colNameLower.contains("stock") || colNameLower.contains("count")) {
                return "faker.number().numberBetween(1, 100)";
            }
            if (colNameLower.contains("rating") || colNameLower.contains("score")) {
                return "faker.number().numberBetween(1, 10)";
            }
            if (colNameLower.contains("duration") || colNameLower.contains("minutes")) {
                return "faker.number().numberBetween(5, 180)";
            }
        }

        // ── Decimal columns ───────────────────────────────────────────────────
        if (isDecimalType) {
            if (colNameLower.contains("price") || colNameLower.contains("cost")
                    || colNameLower.contains("amount") || colNameLower.contains("total")
                    || colNameLower.contains("subtotal") || colNameLower.contains("fee")) {
                return "faker.number().randomDouble(2, 1, 9999)";
            }
            if (colNameLower.contains("salary") || colNameLower.contains("wage")
                    || colNameLower.contains("income")) {
                return "faker.number().randomDouble(2, 30000, 150000)";
            }
            if (colNameLower.contains("tax") || colNameLower.contains("discount")) {
                return "faker.number().randomDouble(2, 0, 500)";
            }
            if (colNameLower.contains("rating") || colNameLower.contains("score")) {
                return "faker.number().randomDouble(1, 1, 10)";
            }
            if (colNameLower.contains("lat") || colNameLower.equals("latitude")) {
                return "faker.number().randomDouble(6, -90, 90)";
            }
            if (colNameLower.contains("lon") || colNameLower.contains("lng")
                    || colNameLower.equals("longitude")) {
                return "faker.number().randomDouble(6, -180, 180)";
            }
        }

        // ── String columns ────────────────────────────────────────────────────
        if (isStringType) {
            if (colNameLower.equals("first_name") || colNameLower.equals("firstname")
                    || colNameLower.equals("given_name")) {
                return "faker.name().firstName()";
            }
            if (colNameLower.equals("last_name") || colNameLower.equals("lastname")
                    || colNameLower.equals("surname") || colNameLower.equals("family_name")) {
                return "faker.name().lastName()";
            }
            if (colNameLower.contains("full_name") || colNameLower.equals("fullname")) {
                return "faker.name().fullName()";
            }
            if (colNameLower.contains("username") || colNameLower.contains("login")
                    || colNameLower.contains("handle")) {
                return "faker.internet().username()";
            }
            if (colNameLower.contains("email")) {
                return "faker.internet().emailAddress()";
            }
            if (colNameLower.contains("phone") || colNameLower.contains("mobile")
                    || colNameLower.contains("cell")) {
                return "faker.phoneNumber().phoneNumber()";
            }
            if (colNameLower.contains("street") || colNameLower.equals("address")
                    || colNameLower.equals("address1") || colNameLower.equals("address_line1")) {
                return "faker.address().streetAddress()";
            }
            if (colNameLower.contains("city")) {
                return "faker.address().city()";
            }
            if (colNameLower.contains("country")) {
                return "faker.address().country()";
            }
            if (colNameLower.contains("state") || colNameLower.contains("province")
                    || colNameLower.contains("region")) {
                return "faker.address().state()";
            }
            if (colNameLower.contains("zip") || colNameLower.contains("postal")) {
                return "faker.address().zipCode()";
            }
            if (colNameLower.contains("url") || colNameLower.contains("website")
                    || colNameLower.contains("link") || colNameLower.contains("homepage")) {
                return "faker.internet().url()";
            }
            if (colNameLower.contains("ip_address") || colNameLower.equals("ip")) {
                return "faker.internet().ipV4Address()";
            }
            if (colNameLower.contains("company") || colNameLower.contains("organization")
                    || colNameLower.contains("vendor") || colNameLower.contains("employer")) {
                return "faker.company().name()";
            }
            if (colNameLower.contains("product") || colNameLower.contains("item_name")) {
                return "faker.commerce().productName()";
            }
            if (colNameLower.contains("category") || colNameLower.contains("department")) {
                return "faker.commerce().department()";
            }
            if (colNameLower.contains("currency") || colNameLower.contains("currency_code")) {
                return "faker.options().option(\"USD\", \"EUR\", \"GBP\", \"JPY\", \"CAD\", \"AUD\")";
            }
            if (colNameLower.equals("status") || colNameLower.equals("state")
                    || colNameLower.contains("_status")) {
                return "faker.options().option(\"active\", \"inactive\", \"pending\", \"suspended\")";
            }
            if (colNameLower.contains("gender") || colNameLower.contains("sex")) {
                return "faker.options().option(\"Male\", \"Female\", \"Other\")";
            }
            if (colNameLower.equals("role") || colNameLower.contains("user_role")
                    || colNameLower.contains("_role")) {
                return "faker.options().option(\"admin\", \"user\", \"moderator\", \"viewer\")";
            }
            if (colNameLower.contains("priority")) {
                return "faker.options().option(\"low\", \"medium\", \"high\", \"critical\")";
            }
            if (colNameLower.contains("language") || colNameLower.contains("locale")) {
                return "faker.options().option(\"en\", \"es\", \"fr\", \"de\", \"pt\", \"it\", \"ja\", \"zh\")";
            }
            if (colNameLower.contains("semester") || colNameLower.contains("term")) {
                return "faker.options().option(\"Fall\", \"Spring\", \"Summer\")";
            }
            if (colNameLower.contains("_code") || colNameLower.equals("code")
                    || colNameLower.contains("sku")) {
                return "faker.options().option(\"CS101\", \"MATH201\", \"ENG102\", \"PHY301\", \"BIO110\", \"HIST205\", \"CHEM301\", \"ECON101\", \"PSY202\", \"ART150\", \"MUS100\", \"PHIL210\", \"STAT301\", \"SOC201\", \"POLS101\")";
            }
            if (colNameLower.contains("description") || colNameLower.contains("desc")
                    || colNameLower.contains("summary") || colNameLower.contains("bio")
                    || colNameLower.contains("notes") || colNameLower.contains("content")) {
                return "faker.lorem().sentence()";
            }
            if (colNameLower.contains("name") && !colNameLower.contains("username")
                    && !colNameLower.contains("company") && !colNameLower.contains("product")) {
                return "faker.name().fullName()";
            }
        }

        return null;
    }

    /**
     * Returns a type-appropriate fallback faker statement for a column when the AI-generated
     * statement is missing or fails execution.
     */
    public String getTypeFallbackFaker(ColumnDefinition col) {
        String dataType = col.getColDataType().getDataType().toUpperCase();
        String colNameLower = col.getColumnName().toLowerCase();

        return switch (dataType) {
            case "DATE" -> getDateFallbackByName(colNameLower);
            case "DATETIME", "TIMESTAMP" -> "faker.date().past(365, java.util.concurrent.TimeUnit.DAYS)";
            case "INT", "INTEGER", "BIGINT", "SMALLINT", "TINYINT" -> getIntFallbackByName(colNameLower);
            case "DECIMAL", "NUMERIC", "FLOAT", "DOUBLE", "REAL" -> "faker.number().randomDouble(2, 1, 10000)";
            case "BOOLEAN", "BOOL" -> "faker.bool().bool()";
            case "SERIAL", "BIGSERIAL" -> "faker.number().numberBetween(1, 10000)";
            default -> getStringFallbackByName(colNameLower);
        };
    }

    private String getDateFallbackByName(String colNameLower) {
        if (colNameLower.contains("birth") || colNameLower.contains("dob")) {
            return "faker.date().birthday(18, 65)";
        }
        return "faker.date().past(365, java.util.concurrent.TimeUnit.DAYS)";
    }

    private String getIntFallbackByName(String colNameLower) {
        if (colNameLower.contains("year")) {
            return "faker.number().numberBetween(2020, 2027)";
        }
        if (colNameLower.contains("capacity") || colNameLower.contains("size")) {
            return "faker.number().numberBetween(20, 200)";
        }
        if (colNameLower.contains("credit")) {
            return "faker.number().numberBetween(1, 6)";
        }
        return "faker.number().numberBetween(1, 1000)";
    }

    private String getStringFallbackByName(String colNameLower) {
        if (colNameLower.contains("semester") || colNameLower.contains("term")) {
            return "faker.options().option(\"Fall\", \"Spring\", \"Summer\")";
        }
        if (colNameLower.contains("zip") || colNameLower.contains("postal")) {
            return "faker.address().zipCode()";
        }
        if (colNameLower.contains("code") || colNameLower.contains("sku")) {
            return "faker.options().option(\"CS101\", \"MATH201\", \"ENG102\", \"PHY301\", \"BIO110\", \"HIST205\", \"CHEM301\", \"ECON101\", \"PSY202\", \"ART150\", \"MUS100\", \"PHIL210\", \"STAT301\", \"SOC201\", \"POLS101\")";
        }
        if (colNameLower.contains("title") || colNameLower.contains("subject")) {
            return "faker.options().option(\"Introduction to Computer Science\", \"Linear Algebra\", \"Organic Chemistry\", \"World History\", \"Data Structures\", \"Microeconomics\", \"English Composition\", \"General Physics\", \"Calculus I\", \"Psychology 101\", \"Art Appreciation\", \"Statistics\", \"Philosophy of Mind\", \"Sociology\", \"Music Theory\")";
        }
        if (colNameLower.contains("description") || colNameLower.contains("desc")) {
            return "faker.lorem().sentence()";
        }
        if (colNameLower.contains("name")) {
            return "faker.name().fullName()";
        }
        if (colNameLower.contains("email")) {
            return "faker.internet().emailAddress()";
        }
        if (colNameLower.contains("phone")) {
            return "faker.phoneNumber().phoneNumber()";
        }
        if (colNameLower.contains("address") || colNameLower.contains("street")) {
            return "faker.address().streetAddress()";
        }
        if (colNameLower.contains("city") || colNameLower.contains("location")) {
            return "faker.address().city()";
        }
        if (colNameLower.contains("country")) {
            return "faker.address().country()";
        }
        if (colNameLower.contains("state") || colNameLower.contains("province")) {
            return "faker.address().state()";
        }
        if (colNameLower.contains("zip") || colNameLower.contains("postal")) {
            return "faker.address().zipCode()";
        }
        if (colNameLower.contains("url") || colNameLower.contains("website") || colNameLower.contains("link")) {
            return "faker.internet().url()";
        }
        return "faker.lorem().word()";
    }

    /**
     * Detects common correlation patterns purely from column names, without the LLM.
     * Covers: name→email/username, and paired date columns (created/updated, start/end, order/ship).
     */
    public List<CorrelationGroup> detectDeterministicCorrelations(List<ColumnDefinition> columns) {
        List<CorrelationGroup> correlations = new ArrayList<>();

        Map<String, String> colMap = new LinkedHashMap<>();
        for (ColumnDefinition col : columns) {
            colMap.put(col.getColumnName().toLowerCase(), col.getColumnName());
        }

        // ── Name → email / username ───────────────────────────────────────────
        String firstNameCol = findColByExact(colMap, "first_name", "firstname", "given_name");
        String lastNameCol  = findColByExact(colMap, "last_name", "lastname", "surname", "family_name");
        String emailCol     = findColByContains(colMap, "email");
        String usernameCol  = findColByExact(colMap, "username", "user_name", "login", "handle");

        if (firstNameCol != null && lastNameCol != null && (emailCol != null || usernameCol != null)) {
            Map<String, String> derived = new LinkedHashMap<>();
            if (emailCol != null) {
                derived.put(emailCol, "{" + firstNameCol + "}.{" + lastNameCol + "}@example.com");
            }
            if (usernameCol != null) {
                derived.put(usernameCol, "{" + firstNameCol + "}_{" + lastNameCol + "}");
            }
            correlations.add(new CorrelationGroup("name_derived", List.of(firstNameCol, lastNameCol), derived));
        }

        // ── Paired date columns ───────────────────────────────────────────────
        String createdCol = findColByExact(colMap,
                "created_at", "created_date", "creation_date", "create_date", "created");
        String updatedCol = findColByExact(colMap,
                "updated_at", "updated_date", "modified_at", "modified_date", "last_updated", "updated");
        if (createdCol != null && updatedCol != null) {
            correlations.add(new CorrelationGroup("created_updated_dates",
                    List.of(createdCol),
                    Map.of(updatedCol, "{" + createdCol + "} + 30 days")));
        }

        String startCol = findColByExact(colMap,
                "start_date", "start_time", "start_at", "starts_at", "begin_date", "begins_at");
        String endCol = findColByExact(colMap,
                "end_date", "end_time", "end_at", "finish_date", "expires_at", "expiry_date", "due_date");
        if (startCol != null && endCol != null) {
            correlations.add(new CorrelationGroup("start_end_dates",
                    List.of(startCol),
                    Map.of(endCol, "{" + startCol + "} + 30 days")));
        }

        String orderDateCol = findColByExact(colMap, "order_date", "ordered_at", "order_at", "purchase_date");
        String shipDateCol  = findColByExact(colMap,
                "shipped_date", "shipped_at", "shipping_date", "delivery_date", "delivered_at", "ship_date");
        if (orderDateCol != null && shipDateCol != null) {
            correlations.add(new CorrelationGroup("order_ship_dates",
                    List.of(orderDateCol),
                    Map.of(shipDateCol, "{" + orderDateCol + "} + 5 days")));
        }

        return correlations;
    }

    /**
     * Merges deterministic and LLM-produced correlations.
     * LLM takes precedence: any deterministic group whose derived columns are already
     * covered by the LLM is dropped (or trimmed to only uncovered columns).
     */
    public List<CorrelationGroup> mergeCorrelations(List<CorrelationGroup> deterministic,
                                                     List<CorrelationGroup> fromLlm) {
        if (deterministic.isEmpty()) return fromLlm;
        if (fromLlm.isEmpty()) return deterministic;

        Set<String> llmDerivedCols = new HashSet<>();
        for (CorrelationGroup c : fromLlm) {
            llmDerivedCols.addAll(c.derived().keySet());
        }

        List<CorrelationGroup> merged = new ArrayList<>();
        for (CorrelationGroup det : deterministic) {
            Map<String, String> filteredDerived = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : det.derived().entrySet()) {
                if (!llmDerivedCols.contains(e.getKey())) {
                    filteredDerived.put(e.getKey(), e.getValue());
                }
            }
            if (!filteredDerived.isEmpty()) {
                merged.add(new CorrelationGroup(det.group(), det.base(), filteredDerived));
            }
        }
        merged.addAll(fromLlm);
        return merged;
    }

    private String findColByExact(Map<String, String> colMap, String... names) {
        for (String name : names) {
            if (colMap.containsKey(name)) return colMap.get(name);
        }
        return null;
    }

    private String findColByContains(Map<String, String> colMap, String substring) {
        for (Map.Entry<String, String> e : colMap.entrySet()) {
            if (e.getKey().contains(substring)) return e.getValue();
        }
        return null;
    }
}
