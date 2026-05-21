package com.rowforge.core;

import java.util.List;

public interface OutputFormatter {
    String format(String tableName, List<String> columnNames, List<List<String>> allRows);
}
