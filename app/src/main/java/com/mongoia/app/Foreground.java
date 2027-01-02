package com.mongoia.app;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

/**
 * Bringing MongoIA back to the foreground from the background. Android blocks a background app
 * from starting its own activity unless a background activity launch (BAL) exemption applies, so
 * this goes through the bound assistant service (the system binds it with
 * BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS) when MongoIA is the phone's digital assistant, or with
 * the "Display over other apps" permission when it is not (AOSP: BAL_ALLOW_SAW_PERMISSION).
 */
public final class Foreground {

    /** Answer of the app_foreground tool when no exemption applies. */
    static final String NEEDS_PERMISSION = "Error: MongoIA cannot come back to the foreground: it "
            + "must be the phone's digital assistant or have the 'Display over other apps' "
            + "permission (both are granted in Settings).";

    private Foreground() {}

    /** Whether one of the two exemptions is in place. */
    static boolean canComeToFront(boolean assistantBound, boolean overlayGranted) {
        return assistantBound || overlayGranted;
    }

    /* Settings.canDrawOverlays is the "Display over other apps" permission (SYSTEM_ALERT_WINDOW) */
    static boolean overlayGranted(Context ctx) {
        if (ctx == null) return false;
        try {
            return Settings.canDrawOverlays(ctx);
        } catch (Exception e) {
            return false;
        }
    }

    static boolean canComeToFront(Context ctx) {
        return canComeToFront(MongoVoiceInteractionService.isBound(), overlayGranted(ctx));
    }

    /** Brings MainActivity back to the front; false when no exemption applies. */
    static boolean bringToFront(Context ctx) {
        if (MongoVoiceInteractionService.bringToFront()) {
            android.util.Log.i("MongoIA", "bringToFront: assistant service");
            return true;
        }
        if (ctx == null || !overlayGranted(ctx)) return false;
        try {
            Intent intent = new Intent(ctx, MainActivity.class);
            intent.setAction(Intent.ACTION_MAIN);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ctx.startActivity(intent);
            android.util.Log.i("MongoIA", "bringToFront: overlay permission");
            return true;
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "bringToFront failed: " + e);
            return false;
        }
    }

    /** Opens the system screen where the user grants "Display over other apps" to MongoIA. */
    static boolean openOverlaySettings(Context ctx) {
        if (ctx == null) return false;
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + ctx.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            return true;
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "overlay settings failed: " + e);
            return false;
        }
    }
}
