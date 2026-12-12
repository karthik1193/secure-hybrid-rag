package com.ai.secure_hybrid_rag.controller;

import com.ai.secure_hybrid_rag.search.RetrievedChunk;
import com.ai.secure_hybrid_rag.security.UserAccess;
import com.ai.secure_hybrid_rag.service.AuditService;
import com.ai.secure_hybrid_rag.service.SearchService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/search")
public class SearchController {

    private static final int MAX_K = 20;
    private static final int MAX_QUERY_LENGTH = 1000;

    private final SearchService searchService;
    private final AuditService auditService;

    public SearchController(SearchService searchService, AuditService auditService) {
        this.searchService = searchService;
        this.auditService = auditService;
    }

    @GetMapping
    public List<RetrievedChunk> search(
            @RequestParam String q,
            @RequestParam(defaultValue = "5") int k,
            @RequestParam(defaultValue = "vector") String mode,
            // Only used by mode=hybrid. rerank=false returns the RRF order, so the eval can compare both.
            @RequestParam(defaultValue = "true") boolean rerank,
            @AuthenticationPrincipal Jwt jwt) {

        UserAccess user =  UserAccess.from(jwt);
        String query = q.trim();
        if (query.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "q must not be blank");
        }
        // Every query is embedded, so cap its size: a huge q is slow to embed and never a real question.
        if (query.length() > MAX_QUERY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "q must be at most " + MAX_QUERY_LENGTH + " characters");
        }
        if (k < 1 || k > MAX_K) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "k must be between 1 and " + MAX_K);
        }

        List<RetrievedChunk> results = switch (mode) {
            case "vector" -> searchService.search(query, k, user);
            case "keyword" ->  searchService.keywordSearch(query, k, user);
            case "hybrid" -> searchService.hybridSearch(query, k, rerank, user);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "mode must be one of: vector, keyword or hybrid");
        };
        auditService.record(user, mode, results);
        return results;
    }
}
