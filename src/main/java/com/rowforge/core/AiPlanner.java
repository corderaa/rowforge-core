package com.rowforge.core;

/**
 * Strategy interface for obtaining an AI-generated data generation plan.
 * Implementations are responsible for constructing the prompt and calling the LLM.
 */
public interface AiPlanner {
    /**
     * @param tableName   sanitized table name
     * @param columnsInfo formatted column list (one line per column: "- name (TYPE specs)")
     * @return raw JSON string representing the generation plan
     */
    String getPlan(String tableName, String columnsInfo);
}
