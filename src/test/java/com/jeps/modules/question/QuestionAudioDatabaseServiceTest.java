package com.jeps.modules.question;

import com.jeps.modules.question.repository.QuestionAudioFileRepository;
import com.jeps.modules.question.service.QuestionAudioDatabaseService;
import com.jeps.support.AudioFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QuestionAudioDatabaseServiceTest {
    private final QuestionAudioFileRepository repository = mock(QuestionAudioFileRepository.class);
    private final QuestionAudioDatabaseService service = new QuestionAudioDatabaseService(repository);

    @Test
    void rejectsTextRenamedToMp3WithoutSaving() {
        var fake = new MockMultipartFile("audio", "fake.mp3", "audio/mpeg", "<script>alert(1)</script>".getBytes());
        assertThrows(IllegalArgumentException.class, () -> service.store(fake));
        verifyNoInteractions(repository);
    }

    @Test
    void acceptsMp3HeaderAndSavesOriginalBytes() {
        byte[] data = AudioFixtures.header("mp3");
        String url = service.store(new MockMultipartFile("audio", "clip.mp3", "audio/mpeg", data));
        assertTrue(url.startsWith("/audio/questions/"));
        verify(repository).save(org.mockito.ArgumentMatchers.argThat(file ->
                java.util.Arrays.equals(data, file.getAudioData())));
    }
}
