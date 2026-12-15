package com.ai.secure_hybrid_rag.ask;

import java.util.UUID;

public record Citation (int n, UUID chunkId, String title, int chunkIndex){
}
