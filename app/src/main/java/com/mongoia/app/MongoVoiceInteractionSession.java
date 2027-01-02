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

    /* The assist data and the screenshot arrive right after onShow: wait a moment for them so
       the app opens with the screen context. When they arrive later, once the app is already
       open, they are stored anyway (the question gets them too) instead of being dropped. */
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
        lateOrLaunch();
    }

    /* Android 9 and older */
    @Override
    public void onHandleAssist(Bundle data, AssistStructure structure, AssistContent content) {
        hold(structure, content);
        assistDone = true;
        lateOrLaunch();
    }

    @Override
    public void onHandleScreenshot(Bitmap bitmap) {
        if (bitmap != null) screenshot = bitmap;
        screenshotDone = true;
        lateOrLaunch();
    }

    @Override
    public void onHide() {
        super.onHide();
        handler.removeCallbacks(launch);
        /* a screenshot that never reached AssistContext is not used anywhere else */
        if (screenshot != null) {
            try {
                screenshot.recycle();
            } catch (Exception ignored) {}
            screenshot = null;
        }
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

    /* The app is launched as soon as the data is there or the wait is over; data that arrives
       after that still goes into AssistContext for the question the user is about to ask. */
    private void lateOrLaunch() {
        boolean alreadyLaunched = launched;
        maybeLaunch();
        if (alreadyLaunched) publish();
    }

    /* Puts the assist data and the screenshot stored so far into AssistContext; the screenshot
       is compressed to a file there, so the bitmap can be recycled. store() is called even when
       no assist data arrived: it checks the protected-apps guard (the package comes from the
       structure, and an unknown one counts as protected) and drops the screenshot too. */
    private void publish() {
        try {
            Context ctx = getContext();
            if (ctx == null) return;
            AssistContext.store(ctx, structure, content);
            if (screenshot != null) {
                Bitmap shot = screenshot;
                screenshot = null;
                AssistContext.storeScreenshot(ctx, shot);
                shot.recycle();
            }
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "assist data store failed: " + e);
        }
    }

    private void openApp() {
        if (launched) return;
        launched = true;
        handler.removeCallbacks(launch);
        try {
            Context ctx = getContext();
            AssistContext.reset();
            publish();

            Intent intent = new Intent(ctx, MainActivity.class);
            intent.setAction(Intent.ACTION_ASSIST);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            /* the assist data of this invocation is already in AssistContext: the activity
               must not clear it when the intent carries none */
            intent.putExtra(AssistContext.EXTRA_ALREADY_STORED, true);
            startAssistantActivity(intent);
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "assistant session launch failed: " + e);
        }
        finish();
    }
}
