package com.mongoia.app;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;

import java.util.List;

/** Detection of the device control options: accessibility, notifications and WRITE_SETTINGS. */
public final class DeviceAccess {

    private DeviceAccess() {}

    public static boolean isAccessibilityEnabled(Context ctx) {
        /* the list from AccessibilityManager comes back empty while another automation service
           (uiautomator, adb) is connected and right after the service is re-enabled, so the
           secure setting is checked first */
        if (listedInSettings(ctx)) return true;
        boolean systemSaysEnabled = false;
        boolean systemAnswered = false;
        try {
            AccessibilityManager am =
                    (AccessibilityManager) ctx.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am != null) {
                systemAnswered = true;
                String ourId = new ComponentName(ctx, MongoAccessibilityService.class).flattenToShortString();
                List<AccessibilityServiceInfo> list =
                        am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
                if (list != null) {
                    for (AccessibilityServiceInfo info : list) {
                        if (ourId.equals(info.getId())) {
                            systemSaysEnabled = true;
                            break;
                        }
                        ResolveInfo ri = info.getResolveInfo();
                        if (ri != null && ri.serviceInfo != null) {
                            String riId = new ComponentName(ri.serviceInfo.packageName, ri.serviceInfo.name)
                                    .flattenToShortString();
                            if (ourId.equals(riId)) {
                                systemSaysEnabled = true;
                                break;
                            }
                        }
                    }
                }
                if (!systemSaysEnabled && am.isEnabled() == false) {
                    /* accessibility switched off for the whole device */
                    return false;
                }
            }
        } catch (Exception ignored) {}
        if (systemSaysEnabled) return true;
        /* if the system answered and our service is not there, it is disabled */
        if (systemAnswered) return false;
        /* fallback: if the service is connected in this process, it is active */
        return MongoAccessibilityService.isRunning();
    }

    /* Our service appears in enabled_accessibility_services with accessibility switched on */
    private static boolean listedInSettings(Context ctx) {
        try {
            String flat = Settings.Secure.getString(ctx.getContentResolver(),
                    "enabled_accessibility_services");
            if (flat == null || flat.isEmpty()) return false;
            if (Settings.Secure.getInt(ctx.getContentResolver(), "accessibility_enabled", 0) == 0) return false;
            ComponentName cn = new ComponentName(ctx, MongoAccessibilityService.class);
            String full = cn.flattenToString();
            String shortId = cn.flattenToShortString();
            for (String part : flat.split(":")) {
                if (part.equalsIgnoreCase(full) || part.equalsIgnoreCase(shortId)) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static boolean isNotificationAccessEnabled(Context ctx) {
        ComponentName cn = new ComponentName(ctx, MongoNotificationListener.class);
        if (Build.VERSION.SDK_INT >= 27) {
            try {
                NotificationManager nm =
                        (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) return nm.isNotificationListenerAccessGranted(cn);
            } catch (Exception ignored) {}
        }
        try {
            String flat = Settings.Secure.getString(
                    ctx.getContentResolver(), "enabled_notification_listeners");
            if (flat != null) {
                String full = cn.flattenToString();
                String shortId = cn.flattenToShortString();
                for (String part : flat.split(":")) {
                    if (part.equals(full) || part.equals(shortId)) return true;
                }
            }
        } catch (Exception ignored) {}
        return MongoNotificationListener.get() != null;
    }

    public static boolean canWriteSettings(Context ctx) {
        try {
            return Settings.System.canWrite(ctx);
        } catch (Exception e) {
            return false;
        }
    }
}
