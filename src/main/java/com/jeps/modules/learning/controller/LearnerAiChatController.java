package com.jeps.modules.learning.controller;

import com.jeps.modules.auth.security.AuthenticatedUserIdResolver;
import com.jeps.modules.learning.service.LearnerChatService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/learner/ai-chat")
public class LearnerAiChatController {
    private final LearnerChatService service;

    public LearnerAiChatController(LearnerChatService service) {
        this.service = service;
    }

    private Long user(Authentication auth) {
        return AuthenticatedUserIdResolver.requireId(auth.getPrincipal());
    }

    @GetMapping
    public Map<String, Object> list(Authentication auth, @RequestParam(required = false) Long beforeId) {
        return service.list(user(auth), beforeId);
    }

    @GetMapping("/{id}")
    public Map<String, Object> history(Authentication auth, @PathVariable long id,
                                       @RequestParam(required = false) Long beforeId) {
        return service.history(user(auth), id, beforeId);
    }

    @PostMapping
    public ResponseEntity<?> ask(Authentication auth, @RequestBody Map<String, Object> request) {
        return service.ask(user(auth), request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(Authentication auth, @PathVariable long id) {
        service.delete(user(auth), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/report")
    public ResponseEntity<?> report(Authentication auth, @PathVariable long id,
                                    @RequestBody Map<String, Object> request) {
        service.report(user(auth), id, request);
        return ResponseEntity.noContent().build();
    }
}
