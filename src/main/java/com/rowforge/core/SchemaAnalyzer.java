package com.rowforge.core;

import net.sf.jsqlparser.statement.create.table.ColumnDefinition;
import net.sf.jsqlparser.statement.create.table.CreateTable;
import net.sf.jsqlparser.statement.create.table.ForeignKeyIndex;
import net.sf.jsqlparser.statement.create.table.Index;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Responsible for all DDL parsing and schema analysis:
 * FK extraction, topological sorting, PK/UNIQUE constraint detection, and ENUM parsing.
 */
public class SchemaAnalyzer {

    private static final Logger logger = LoggerFactory.getLogger(SchemaAnalyzer.class);
    private static final Pattern ENUM_VALUES_PATTERN = Pattern.compile(
            "'([^']*)'", Pattern.CASE_INSENSITIVE);

    /**
     * Extracts all FOREIGN KEY relationships from the given set of CREATE TABLE statements.
     */
    public List<ForeignKeyRef> extractForeignKeys(Map<String, CreateTable> tables) {
        List<ForeignKeyRef> fks = new ArrayList<>();
        for (Map.Entry<String, CreateTable> entry : tables.entrySet()) {
            String childTable = entry.getKey();
            CreateTable ct = entry.getValue();
            List<Index> indexes = ct.getIndexes();
            if (indexes == null) continue;

            for (Index idx : indexes) {
                if (idx instanceof ForeignKeyIndex fki) {
                    String parentTable = fki.getTable().getName();
                    List<String> localCols = fki.getColumnsNames();
                    List<String> refCols = fki.getReferencedColumnNames();
                    if (localCols != null && refCols != null) {
                        for (int i = 0; i < Math.min(localCols.size(), refCols.size()); i++) {
                            fks.add(new ForeignKeyRef(childTable, localCols.get(i), parentTable, refCols.get(i)));
                        }
                    }
                }
            }
        }
        return fks;
    }

    /**
     * Topologically sorts tables so parents come before children (Kahn's algorithm).
     * Handles cycles gracefully by appending remaining tables at the end.
     */
    public List<String> topologicalSort(Set<String> tableNames, List<ForeignKeyRef> foreignKeys) {
        Map<String, Set<String>> adjacency = new LinkedHashMap<>();
        Map<String, Integer> inDegree = new LinkedHashMap<>();
        for (String name : tableNames) {
            adjacency.put(name, new LinkedHashSet<>());
            inDegree.put(name, 0);
        }

        for (ForeignKeyRef fk : foreignKeys) {
            if (adjacency.containsKey(fk.parentTable()) && adjacency.containsKey(fk.childTable())) {
                if (adjacency.get(fk.parentTable()).add(fk.childTable())) {
                    inDegree.merge(fk.childTable(), 1, Integer::sum);
                }
            }
        }

        Deque<String> queue = new ArrayDeque<>();
        for (Map.Entry<String, Integer> e : inDegree.entrySet()) {
            if (e.getValue() == 0) queue.add(e.getKey());
        }

        List<String> sorted = new ArrayList<>();
        while (!queue.isEmpty()) {
            String current = queue.poll();
            sorted.add(current);
            for (String child : adjacency.get(current)) {
                int newDegree = inDegree.merge(child, -1, Integer::sum);
                if (newDegree == 0) queue.add(child);
            }
        }

        if (sorted.size() != tableNames.size()) {
            for (String name : tableNames) {
                if (!sorted.contains(name)) sorted.add(name);
            }
            logger.warn("Cyclic FK references detected; some referential integrity may be lost.");
        }

        return sorted;
    }

    /**
     * Detects the primary key column from the table's indexes/constraints or column specs.
     * Falls back to a column named exactly "id" if no explicit PK is found.
     */
    public String detectPrimaryKeyColumn(CreateTable createTable) {
        List<Index> indexes = createTable.getIndexes();
        if (indexes != null) {
            for (Index idx : indexes) {
                if (idx.getType() != null && idx.getType().toUpperCase().contains("PRIMARY KEY")) {
                    List<String> cols = idx.getColumnsNames();
                    if (cols != null && cols.size() == 1) {
                        return cols.get(0);
                    }
                }
            }
        }

        List<ColumnDefinition> columns = createTable.getColumnDefinitions();
        if (columns != null) {
            for (ColumnDefinition col : columns) {
                List<String> specs = col.getColumnSpecs();
                if (specs != null) {
                    String joined = String.join(" ", specs).toUpperCase();
                    if (joined.contains("PRIMARY KEY")) {
                        return col.getColumnName();
                    }
                }
                String dataType = col.getColDataType().getDataType().toUpperCase();
                if (dataType.equals("SERIAL") || dataType.equals("BIGSERIAL")) {
                    return col.getColumnName();
                }
            }
        }

        if (columns != null) {
            for (ColumnDefinition col : columns) {
                if (col.getColumnName().equalsIgnoreCase("id")) {
                    return col.getColumnName();
                }
            }
        }

        return null;
    }

    /**
     * Detects columns with UNIQUE constraints from table-level indexes and column-level specs.
     * Excludes the primary key column.
     */
    public Set<String> detectUniqueColumns(CreateTable createTable) {
        Set<String> uniqueCols = new LinkedHashSet<>();

        List<Index> indexes = createTable.getIndexes();
        if (indexes != null) {
            for (Index idx : indexes) {
                if (idx.getType() != null && idx.getType().toUpperCase().contains("UNIQUE")
                        && !(idx instanceof ForeignKeyIndex)) {
                    List<String> cols = idx.getColumnsNames();
                    if (cols != null && cols.size() == 1) {
                        uniqueCols.add(cols.get(0));
                    }
                }
            }
        }

        List<ColumnDefinition> columns = createTable.getColumnDefinitions();
        if (columns != null) {
            for (ColumnDefinition col : columns) {
                List<String> specs = col.getColumnSpecs();
                if (specs != null) {
                    String joined = String.join(" ", specs).toUpperCase();
                    if (joined.contains("UNIQUE")) {
                        uniqueCols.add(col.getColumnName());
                    }
                }
            }
        }

        return uniqueCols;
    }

    /**
     * Detects composite (multi-column) PRIMARY KEY and UNIQUE constraints.
     * Returns a list of column-name lists, one per composite constraint.
     */
    public List<List<String>> detectCompositeUniqueGroups(CreateTable createTable) {
        List<List<String>> groups = new ArrayList<>();
        List<Index> indexes = createTable.getIndexes();
        if (indexes == null) return groups;

        for (Index idx : indexes) {
            if (idx instanceof ForeignKeyIndex) continue;
            String type = idx.getType();
            if (type == null) continue;
            String upperType = type.toUpperCase();
            if (upperType.contains("PRIMARY") || upperType.contains("UNIQUE")) {
                List<String> cols = idx.getColumnsNames();
                if (cols != null && cols.size() > 1) {
                    groups.add(new ArrayList<>(cols));
                }
            }
        }
        return groups;
    }

    /**
     * Parses single-quoted values from an ENUM or CHECK IN expression.
     */
    public List<String> parseEnumValues(String enumExpr) {
        List<String> values = new ArrayList<>();
        Matcher m = ENUM_VALUES_PATTERN.matcher(enumExpr);
        while (m.find()) {
            values.add(m.group(1));
        }
        return values;
    }
}
