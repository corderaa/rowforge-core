package com.rowforge.core;

public record ForeignKeyRef(String childTable, String childColumn, String parentTable, String parentColumn) {}
