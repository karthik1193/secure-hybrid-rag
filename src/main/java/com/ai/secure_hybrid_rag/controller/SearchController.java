package com.ai.secure_hybrid_rag.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.ai.secure_hybrid_rag.search.SearchHit;
import com.ai.secure_hybrid_rag.search.SearchMode;
import com.ai.secure_hybrid_rag.search.SearchService;

/**
 * Search over chunks: vector, keyword or hybrid (default). Thin on purpose: validate, then delegate.
 * No department/clearance filtering yet: every caller sees every chunk until phase 5 (RLS).
 */
@RestController
@RequestMapping("/api/search")
public class SearchController {

	private static final int MAX_K = 20;
	private static final int MAX_QUERY_LENGTH = 1000;

	private final SearchService searchService;

	SearchController(SearchService searchService) {
		this.searchService = searchService;
	}

	@GetMapping
	public List<SearchHit> search(
			@RequestParam String q,
			@RequestParam(defaultValue = "5") int k,
			@RequestParam(defaultValue = "hybrid") String mode) {

		String query = q.trim();
		if (query.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "q must not be blank");
		}
		// Caps embedding cost per request: a huge q would be slow to embed and is never a real question.
		if (query.length() > MAX_QUERY_LENGTH) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"q must be at most " + MAX_QUERY_LENGTH + " characters");
		}
		if (k < 1 || k > MAX_K) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "k must be between 1 and " + MAX_K);
		}

		SearchMode searchMode;
		try {
			searchMode = SearchMode.parse(mode);
		} catch (IllegalArgumentException e) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "mode must be vector, keyword or hybrid");
		}

		return searchService.search(query, k, searchMode);
	}
}
