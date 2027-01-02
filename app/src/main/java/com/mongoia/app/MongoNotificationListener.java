package com.mongoia.app;

import android.content.ComponentName;
import android.content.Context;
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

    /* Asks the system to bind the service again. Needed when the process has just started
       or the system unbound the listener while idle or after an app update: without this
       the instance stays null and the notification tools fail for the whole session. */
    public static void requestRebind(Context ctx) {
        if (ctx == null) return;
        try {
            NotificationListenerService.requestRebind(
                    new ComponentName(ctx, MongoNotificationListener.class));
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "notification listener rebind failed: " + e);
        }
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
