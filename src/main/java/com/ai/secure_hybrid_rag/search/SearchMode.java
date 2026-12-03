package com.ai.secure_hybrid_rag.search;

import java.util.Locale;

public enum SearchMode {
    /** Embedding similarity only (meaning). */
    VECTOR,
    /** Postgres full-text search only (exact words, stemmed). */
    KEYWORD,
    /** Both, fused with Reciprocal Rank Fusion. */
    HYBRID;

    /** Parses "vector" / "keyword" / "hybrid", case-insensitive. Throws IllegalArgumentException otherwise. */
    public static SearchMode parse(String value) {
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
