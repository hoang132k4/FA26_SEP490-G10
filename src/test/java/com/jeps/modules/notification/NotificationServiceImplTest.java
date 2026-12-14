package com.jeps.modules.notification;

import com.jeps.modules.notification.entity.Notification;
import com.jeps.modules.notification.repository.NotificationRepository;
import com.jeps.modules.notification.service.impl.NotificationServiceImpl;
import com.jeps.modules.user.entity.User;
import com.jeps.modules.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceImplTest {
    @Mock private NotificationRepository notificationRepository;
    @Mock private UserRepository userRepository;

    @Test
    void createsUnreadNotificationForTheSpecifiedUser() {
        User user = new User();
        user.setId(5L);
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        NotificationServiceImpl notificationService =
                new NotificationServiceImpl(notificationRepository, userRepository);

        notificationService.createUserNotification(
                5L,
                "Đã cộng 5 JEPS Coin vào ví",
                "Phần thưởng được cộng do: Hoàn thành bài học.",
                "COIN",
                "bi-coin",
                "text-warning",
                "/coins");

        ArgumentCaptor<Notification> notificationCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(notificationCaptor.capture());
        Notification savedNotification = notificationCaptor.getValue();
        assertEquals(user, savedNotification.getUser());
        assertEquals("COIN", savedNotification.getType());
        assertEquals("/coins", savedNotification.getTargetUrl());
        assertFalse(savedNotification.isRead());
    }
}
