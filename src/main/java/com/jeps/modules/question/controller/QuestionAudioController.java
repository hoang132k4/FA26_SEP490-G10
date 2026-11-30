package com.jeps.modules.question.controller;

import com.jeps.modules.question.repository.QuestionAudioFileRepository;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/audio/questions")
public class QuestionAudioController {

    private final QuestionAudioFileRepository repository;

    public QuestionAudioController(QuestionAudioFileRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/{id}")
    public ResponseEntity<ByteArrayResource> read(@PathVariable UUID id) {
        return repository.findById(id.toString())
                .map(audio -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(audio.getContentType()))
                        .contentLength(audio.getAudioData().length)
                        .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS))
                        .body(new ByteArrayResource(audio.getAudioData())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
