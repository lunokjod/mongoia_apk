package com.mongoia.app;

import android.app.assist.AssistContent;
import android.app.assist.AssistStructure;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.voice.VoiceInteractionSession;

/**
 * Session started by the system when the user invokes the assistant (assistant gesture, lock
 * screen, headset, ...). MongoIA has no session UI: it keeps the assist data the system hands
 * over (screen structure, screenshot) and opens the app's chat, ready to listen.
 */
public class MongoVoiceInteractionSession extends VoiceInteractionSession {

    /* the assist data and the screenshot arrive right after onShow: wait a moment for them */
    private static final long ASSIST_TIMEOUT_MS = 400;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable launch = this::openApp;

    private AssistStructure structure;
    private AssistContent content;
    private Bitmap screenshot;
    private boolean shown;
    private boolean assistDone;
    private boolean screenshotDone;
    private boolean launched;

    public MongoVoiceInteractionSession(Context context) {
        super(context);
    }

    @Override
    public void onPrepareShow(Bundle args, int showFlags) {
        super.onPrepareShow(args, showFlags);
        readArgs(args);
    }

    @Override
    public void onShow(Bundle args, int showFlags) {
        super.onShow(args, showFlags);
        readArgs(args);
        shown = true;
        android.util.Log.i("MongoIA", "assistant session shown, flags=" + showFlags);

        boolean wantAssist = (showFlags & SHOW_WITH_ASSIST) != 0;
        boolean wantShot = (showFlags & SHOW_WITH_SCREENSHOT) != 0;
        if (!wantAssist && !wantShot) {
            openApp();
            return;
        }
        if (!wantAssist) assistDone = true;
        if (!wantShot) screenshotDone = true;
        maybeLaunch();
        handler.postDelayed(launch, ASSIST_TIMEOUT_MS);
    }

    /* Android 10+: the system delivers the assist data of the app on screen */
    @Override
    public void onHandleAssist(AssistState state) {
        if (state != null) {
            hold(state.getAssistStructure(), state.getAssistContent());
        }
        assistDone = true;
        maybeLaunch();
    }

    /* Android 9 and older */
    @Override
    public void onHandleAssist(Bundle data, AssistStructure structure, AssistContent content) {
        hold(structure, content);
        assistDone = true;
        maybeLaunch();
    }

    @Override
    public void onHandleScreenshot(Bitmap bitmap) {
        if (bitmap != null) screenshot = bitmap;
        screenshotDone = true;
        maybeLaunch();
    }

    @Override
    public void onHide() {
        super.onHide();
        handler.removeCallbacks(launch);
    }

    private void readArgs(Bundle args) {
        if (args == null) return;
        try {
            AssistStructure s = args.getParcelable(AssistContext.EXTRA_ASSIST_STRUCTURE);
            AssistContent c = args.getParcelable(AssistContext.EXTRA_ASSIST_CONTENT);
            if (s != null || c != null) {
                hold(s, c);
                assistDone = true;
            }
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "assist args failed: " + e);
        }
    }

    private void hold(AssistStructure s, AssistContent c) {
        if (s != null) structure = s;
        if (c != null) content = c;
    }

    private void maybeLaunch() {
        if (shown && assistDone && screenshotDone) openApp();
    }

    private void openApp() {
        if (launched) return;
        launched = true;
        handler.removeCallbacks(launch);
        try {
            Context ctx = getContext();
            if (structure != null || content != null) {
                AssistContext.store(ctx, structure, content);
            }
            if (screenshot != null) AssistContext.storeScreenshot(ctx, screenshot);

            Intent intent = new Intent(ctx, MainActivity.class);
            intent.setAction(Intent.ACTION_ASSIST);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startAssistantActivity(intent);
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "assistant session launch failed: " + e);
        }
        finish();
    }
}
