package com.ai.secure_hybrid_rag.controller;

import com.ai.secure_hybrid_rag.ask.AskRequest;
import com.ai.secure_hybrid_rag.ask.AskResponse;
import com.ai.secure_hybrid_rag.security.UserAccess;
import com.ai.secure_hybrid_rag.service.AskService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class AskController {

    private static final int MAX_QUESTION_LENGTH = 1000;

    private final AskService askService;

    public AskController(AskService askService) {
        this.askService = askService;
    }

    @PostMapping("/api/ask")
    public AskResponse ask(@RequestBody AskRequest req, @AuthenticationPrincipal Jwt jwt) {
        if (req.question() == null || req.question().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "question must not be blank");
        }
        if (req.question().length() > MAX_QUESTION_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "question must be at most " + MAX_QUESTION_LENGTH + " characters");
        }

        return askService.ask(req.question().trim(), UserAccess.from(jwt));
    }
}