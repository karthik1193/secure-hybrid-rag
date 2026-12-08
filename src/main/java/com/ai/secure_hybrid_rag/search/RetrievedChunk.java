package com.ai.secure_hybrid_rag.search;

import java.util.UUID;

public record RetrievedChunk(UUID chunkId, String title, int chunkIndex, String content,
                             String department, short clearanceLevel, double similarity) { }
