package com.mongoia.app;

import android.service.notification.NotificationListenerService;

/**
 * Notification access service: allows reading and clearing the active notifications.
 * The user must enable it in Settings > Notifications > Notification access.
 */
public class MongoNotificationListener extends NotificationListenerService {

    private static volatile MongoNotificationListener instance;

    public static MongoNotificationListener get() {
        return instance;
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
        android.util.Log.i("MongoIA", "Notification listener connected");
    }

    @Override
    public void onListenerDisconnected() {
        instance = null;
        super.onListenerDisconnected();
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }
}
