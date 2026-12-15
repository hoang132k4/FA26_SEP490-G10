package com.jeps.modules.notification.service;

import com.jeps.modules.notification.entity.Notification;

import java.util.List;

public interface NotificationService {

    List<Notification> getRecentNotifications(Long userId);

    long getUnreadCount(Long userId);

    void createUserNotification(
            Long userId, String title, String content, String type,
            String icon, String iconColor, String targetUrl);

    void markAsRead(Long notificationId);

    default void markAsRead(Long notificationId, Long userId) {
        markAsRead(notificationId);
    }

    void markAllAsRead(Long userId);

    void resetUnreadForDemo();

    void initSampleNotificationsIfEmpty();
}
