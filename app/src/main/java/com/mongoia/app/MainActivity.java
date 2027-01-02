package com.mongoia.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.opengl.GLSurfaceView;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    /* the running activity, so the tools can send the app to the background or close it */
    private static java.lang.ref.WeakReference<MainActivity> current;

    private static final int REQ_AUDIO = 1001;
    private static final int REQ_LOC = 1002;
    private static final int REQ_IMAGES = 1003;
    private static final int REQ_SPEECH = 1004;
    private static final int REQ_PICK_FILE = 1006;
    private static final int REQ_PICK_PHOTO = 1007;

    /* files picked with the clip (or its screenshot) that travel with the next question:
       {name, absolute path, mime} */
    private final java.util.List<String[]> pendingAttachments = new java.util.ArrayList<>();

    private GLSurfaceView surface;
    private FrameLayout rootView;
    private View overlay;          /* full screen settings / protected apps / ask_user view */
    /* pending ask_user question: the tools thread waits on it until the user answers or cancels */
    private java.util.concurrent.CompletableFuture<String[]> questionAnswer;
    private View chatPanel;        /* log + answer */
    private View inputBar;         /* the "Pregunta a MongoIA..." row */
    private WaveformView waveform; /* the wave of the file being cast, above the input row */
    private boolean waveformPumping;
    private String waveformPath;
    private Thread waveformThread;
    private View attachAnchor;     /* the input box the clip popup opens above */
    private android.widget.PopupWindow attachPopup;
    private LinearLayout todoPanel; /* pending task list (set_todo_list), above the input bar */
    private String[] todoTasks = new String[0];
    private boolean[] todoDone = new boolean[0];
    private boolean todoCollapsed;  /* "hide" on the panel: only its header line is shown */
    private View versionLabel;     /* build label shown for a few seconds at start */

    private static final long VERSION_LABEL_MS = 10000;
    private ImageButton settingsButton;
    private float swipeStartX, swipeStartY;
    private long swipeStartTime;
    private int swipeStartScroll;
    /* a swipe must be a decided movement: slower than this it is a drag (scroll) */
    private static final int SWIPE_MIN_DP_PER_SECOND = 500;
    private TextView logText;
    private android.widget.ScrollView logScroll;
    private EditText input;
    private ImageButton sendBtn;    /* blue arrow = send; red square while an answer is coming */
    private boolean requestActive;  /* an answer from the LLM is in flight (stop button shown) */
    private final android.text.SpannableStringBuilder logContent = new android.text.SpannableStringBuilder();
    private final java.util.List<FadeSpan> fadeSpans = new java.util.ArrayList<>();
    /* spannable the fade spans were last added to (the TextView's own text or logContent) */
    private android.text.Spannable fadeHost;
    private int fadeHash = -1;
    /* radius of the log text drop shadow (the FadeSpan scales its alpha with the text) */
    private float textShadowRadius;

    /* image of the log (thumbnail): drawn with its own alpha so it fades like the text lines */
    private static final class FadeImageSpan extends android.text.style.ImageSpan {
        private int alpha = 255;

        FadeImageSpan(Context ctx, android.graphics.Bitmap bmp) {
            super(ctx, bmp);
        }

        void setAlpha(int value) {
            alpha = Math.max(0, Math.min(255, value));
        }

        @Override
        public void draw(android.graphics.Canvas canvas, CharSequence text, int start, int end,
                         float x, int top, int y, int bottom, android.graphics.Paint paint) {
            android.graphics.drawable.Drawable d = getDrawable();
            if (d != null) d.setAlpha(alpha);
            super.draw(canvas, text, start, end, x, top, y, bottom, paint);
        }
    }

    /* foreground colour span used only to fade the text lines near the waveform */
    private static final class FadeSpan extends android.text.style.ForegroundColorSpan {
        /* the log text has a black drop shadow; it keeps its own alpha when the text colour
           fades, so it is scaled here with the same factor (otherwise the faded lines stay
           black over the waveform) */
        private final float shadowRadius;

        FadeSpan(int color, float shadowRadius) {
            super(color);
            this.shadowRadius = shadowRadius;
        }

        @Override
        public void updateDrawState(android.text.TextPaint ds) {
            super.updateDrawState(ds);
            if (shadowRadius <= 0f) return;
            int a = Color.alpha(getForegroundColor());
            ds.setShadowLayer(shadowRadius, 0f, 0f, Color.argb(a, 0, 0, 0));
        }
    }
    private int streamStart = -1;
    /* last partial Markdown received, so identical updates are not rendered twice */
    private String lastStreamMd = null;
    /* last Markdown actually rendered, and when: partial updates arrive many times per second,
       so the answer is re-rendered at most every STREAM_RENDER_MS (the last one always wins) */
    private String lastRenderedMd = null;
    private long lastStreamRenderAt = 0;
    private String pendingStreamMd = null;
    private boolean streamRenderScheduled = false;
    /* true while the chat has new content that must be scrolled to the bottom as soon as the
       TextView has laid it out (or the chat is shown again) */
    private boolean scrollToBottomPending = false;
    /* true while restoreChatLog() is rebuilding the log from the session: the entries are not
       recorded again */
    private boolean restoringLog = false;
    private static final long STREAM_RENDER_MS = 120;
    /* the chat log on screen keeps only its last MAX_LOG_CHARS characters */
    private static final int MAX_LOG_CHARS = 20000;
    /* increments on every new question and on every session change: callbacks of an older
       request (still in flight) are dropped instead of writing into the new conversation */
    private int requestGen = 0;

    private SpeechRecognizer recognizer;
    private boolean listening;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private final java.util.concurrent.atomic.AtomicInteger speechQueue =
            new java.util.concurrent.atomic.AtomicInteger();
    private final AudioScope audioScope = new AudioScope();
    private volatile String locationStr = "";
    /* the read of the last known location started by fetchLocation(); the chat thread waits
       for it when it builds the reminder of the message */
    private volatile java.util.concurrent.CompletableFuture<String> pendingLocation;
    private final StringBuilder speechPending = new StringBuilder();
    private int speechProcessed = 0;
    /* the user touched to talk: the voice stops and the rest of this answer is not spoken */
    private boolean speechSuppressed;
    private int utteranceSeq = 0;
    private final android.os.Handler uiHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable pendingRecord;

    static {
        System.loadLibrary("mongoia");
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(withUiLocale(newBase));
    }

    /* The language chosen in Settings drives both voice recognition and the UI locale
       (ca / es / fr / it / pt / de; English otherwise) */
    private static Context withUiLocale(Context base) {
        try {
            Locale locale = UiLocale.of(base);
            Locale.setDefault(locale);
            Configuration config = new Configuration(base.getResources().getConfiguration());
            config.setLocale(locale);
            return base.createConfigurationContext(config);
        } catch (Exception e) {
            return base;
        }
    }

    /* The synthesizer speaks the language of Settings (the one the STT and the UI use): the
       exact locale first, then the language alone if the engine has no voice for that region,
       then Spanish for Catalan (as before); with none the engine default is kept.
       The order of the candidates is in SpeechLang.ttsFallbacks(). */
    private void applyTtsLanguage() {
        String lang = new SharedPreferencesHelper(this).getString("lang", "ca-ES");
        Locale loc = null;
        int r = TextToSpeech.LANG_NOT_SUPPORTED;
        for (Locale candidate : SpeechLang.ttsFallbacks(lang)) {
            loc = candidate;
            r = tts.setLanguage(candidate);
            if (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED) {
                break;
            }
        }
        android.util.Log.i("MongoIA", "TTS language " + lang + " -> " + loc + " ("
                + (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED
                        ? "not available, engine default" : "ok") + ")");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        rootView = root;

        surface = new GLSurfaceView(this);
        surface.setEGLContextClientVersion(2);
        surface.setRenderer(new GLRenderer());
        /* Continuous on purpose: the figure is always moving (the idle dance in the shader is
           driven by uTime and the frame uses real dt, so it runs at the same speed at any frame
           rate). The GL thread only draws while the activity is resumed: onPause() calls
           surface.onPause() and onResume() calls surface.onResume(), so nothing is rendered in
           the background or with the screen off. */
        surface.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        root.addView(surface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // long-press on the 3D drawing = record while held
        surface.setOnTouchListener(holdToRecordListener(true));
        surface.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> applyTextFade());

        LinearLayout textBox = new LinearLayout(this);
        textBox.setOrientation(LinearLayout.VERTICAL);
        /* the chat keeps the space above the bottom bar (task list + input row), so the bar
           takes real space and the chat grows or shrinks with it; the top padding leaves room
           for the settings button */
        textBox.setPadding(32, dp(56), 32, dp(8));

        logScroll = new android.widget.ScrollView(this);
        /* the scrollbar is drawn by the GL renderer so the waveform passes over it */
        logScroll.setVerticalScrollBarEnabled(false);
        logScroll.setFillViewport(true);
        /* long-press on the chat text (or the log area) = voice recording */
        View.OnTouchListener recordOnLog = holdToRecordListener(false);
        logScroll.setOnTouchListener(recordOnLog);

        /* the chat starts at the bottom (above the input bar) and grows upwards to fill the screen */
        LinearLayout logHolder = new LinearLayout(this);
        logHolder.setOrientation(LinearLayout.VERTICAL);
        logHolder.setGravity(Gravity.BOTTOM);
        logHolder.setOnTouchListener(recordOnLog);

        logText = new TextView(this);
        logText.setTextSize(20);
        try {
            logText.setTypeface(android.graphics.Typeface.createFromAsset(getAssets(), "ubuntu_regular.ttf"));
        } catch (Exception ignored) {}
        logText.setTextColor(Color.WHITE);
        logText.setLineSpacing(dp(4), 1.0f);
        logText.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        textShadowRadius = dp(3);
        logText.setShadowLayer(textShadowRadius, 0f, 0f, Color.BLACK);
        logText.setOnTouchListener(recordOnLog);
        logHolder.addView(logText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        logScroll.addView(logHolder, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View.OnLayoutChangeListener fadeOnLayout = (v, l, t, r, b, ol, ot, or, ob) -> {
            applyTextFade();
            updateScrollBar();
            /* the chat has just been laid out (starts, text grown, shown again): scroll */
            if (scrollToBottomPending) applyScrollToBottom();
        };
        logScroll.addOnLayoutChangeListener(fadeOnLayout);
        logText.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (scrollToBottomPending) applyScrollToBottom();
        });
        logScroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> {
            applyTextFade();
            updateScrollBar();
        });
        textBox.addView(logScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.VERTICAL);

        /* the pending task list (set_todo_list / update_todo_list) sits just above the input bar */
        todoPanel = new LinearLayout(this);
        todoPanel.setOrientation(LinearLayout.VERTICAL);
        todoPanel.setPadding(16, 8, 16, 0);
        todoPanel.setVisibility(View.GONE);
        bottomBar.addView(todoPanel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        /* the waveform of the cast file: it sits just above the text box (or at the bottom
           edge while the text box is hidden) and only shows while MongoIA is casting */
        waveform = new WaveformView(this);
        waveform.setPadding(0, 0, 0, dp(4));
        bottomBar.addView(waveform, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(16, 16, 16, 16);

        input = new EditText(this);
        input.setHint(getString(R.string.input_hint));
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(Color.parseColor("#888888"));
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(3);
        android.graphics.drawable.GradientDrawable box = new android.graphics.drawable.GradientDrawable();
        box.setColor(Color.parseColor("#1E1E1E"));
        box.setCornerRadius(dp(20));
        box.setStroke(dp(1), Color.parseColor("#444444"));
        input.setBackground(box);

        // container for the input box with the send icon inside
        FrameLayout inputBox = new FrameLayout(this);
        inputBox.setBackground(box);
        input.setBackgroundColor(Color.TRANSPARENT);
        FrameLayout.LayoutParams inLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inLp.setMargins(dp(44), 0, dp(44), 0);
        inputBox.addView(input, inLp);
        /* holding on the text box also records (a short tap still focuses and types) */
        inputBox.setOnTouchListener(recordOnLog);
        input.setOnTouchListener(recordOnLog);

        /* the clip on the left of the text box: attach a file, a photo or a screenshot */
        ImageButton attachBtn = new ImageButton(this);
        attachBtn.setImageResource(R.drawable.ic_attach);
        attachBtn.setContentDescription(getString(R.string.attach));
        attachBtn.setBackgroundColor(Color.TRANSPARENT);
        attachBtn.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        attachBtn.setColorFilter(Color.parseColor("#AAAAAA"));
        FrameLayout.LayoutParams attachLp = new FrameLayout.LayoutParams(dp(40), dp(40),
                Gravity.START | Gravity.CENTER_VERTICAL);
        attachLp.setMargins(dp(4), 0, 0, 0);
        inputBox.addView(attachBtn, attachLp);
        attachBtn.setOnClickListener(v -> showAttachMenu());
        attachAnchor = inputBox;

        sendBtn = new ImageButton(this);
        sendBtn.setImageResource(android.R.drawable.ic_menu_send);
        sendBtn.setContentDescription(getString(R.string.send));
        sendBtn.setBackgroundColor(Color.TRANSPARENT);
        sendBtn.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        sendBtn.setColorFilter(Color.parseColor("#7FB3FF"));
        FrameLayout.LayoutParams sendLp = new FrameLayout.LayoutParams(dp(40), dp(40),
                Gravity.END | Gravity.CENTER_VERTICAL);
        sendLp.setMargins(0, 0, dp(4), 0);
        inputBox.addView(sendBtn, sendLp);
        sendBtn.setOnClickListener(v -> {
            if (requestActive) {
                stopResponse();
            } else {
                send();
            }
        });

        row.addView(inputBox, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bottomBar.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        /* the chat takes the whole height left above the bottom bar: the task list and the
           input row are not drawn over the chat but push its bottom edge up */
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        /* with the chat hidden the bottom bar (the waveform) rests on the bottom edge */
        column.setGravity(Gravity.BOTTOM);
        column.addView(textBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        column.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        /* small build label at the very bottom centre: hidden after 10 s or as soon as the
           chat panel (text box) is opened */
        TextView version = new TextView(this);
        version.setText("MongoIA Android Assistant v" + BuildConfig.VERSION_NAME);
        version.setTextColor(Color.parseColor("#888888"));
        version.setTextSize(10);
        version.setSingleLine(true);
        FrameLayout.LayoutParams vLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        vLp.setMargins(0, 0, 0, dp(12));
        root.addView(version, vLp);
        versionLabel = version;
        version.postDelayed(this::hideVersionLabel, VERSION_LABEL_MS);

        inputBar = row;
        chatPanel = textBox;
        /* everything starts hidden: only the waveform is on screen */
        row.setVisibility(View.GONE);
        textBox.setVisibility(View.GONE);

        ImageButton settings = new ImageButton(this);
        settings.setImageResource(R.drawable.ic_gear);
        settings.setColorFilter(Color.parseColor("#CCCCCC"));
        settings.setContentDescription(getString(R.string.settings));
        settings.setBackgroundColor(Color.TRANSPARENT);
        settings.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(48), dp(48),
                Gravity.TOP | Gravity.END);
        lp.setMargins(0, 16, 16, 0);
        root.addView(settings, lp);
        settingsButton = settings;
        /* hidden until a swipe down in the top half of the window */
        settingsButton.setVisibility(View.INVISIBLE);

        setContentView(root);
        current = new java.lang.ref.WeakReference<>(this);

        tts = new TextToSpeech(this, status -> {
            android.util.Log.i("MongoIA", "TTS init: " + status);
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                applyTtsLanguage();
                tts.setSpeechRate(1.0f);
                tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                    @Override public void onStart(String utteranceId) {}
                    @Override public void onDone(String utteranceId) { speechFinished(); }
                    @Override public void onError(String utteranceId) { speechFinished(); }
                });
            }
        });

        settings.setOnClickListener(v -> showSettings());
        requestLocation();
        /* decrypt the API key in the background: opening Settings or sending a question must not
           pay the Keystore key generation on the main thread */
        SecretStore.warmUp(this);
        PhoneTools.setImageListener((bytes, caption) ->
                runOnUiThread(() -> appendImageThumbnail(bytes, caption)));
        PhoneTools.setQuestionListener(this::askUser);
        PhoneTools.setFormulaListener(this::showFormula);
        PhoneTools.setFileShareListener(this::onFileShared);
        PhoneTools.setTodoListener((tasks, done) ->
                runOnUiThread(() -> {
                    if (todoPanel != null) todoPanel.post(() -> showTodoList(tasks, done));
                }));
        /* the conversation goes on from where it was: the last session is resumed both in the
           model's history and on the chat log, with its own task list (only Back starts a new
           one, and then the tasks are gone) */
        restoreChatLog(Sessions.resumeLast(this));
        PhoneTools.syncTodoList();
        handleAssistIntent(getIntent());
        handleShareIntent(getIntent());
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleAssistIntent(intent);
        handleShareIntent(intent);
    }

    /* Files and text shared from other apps (the system share sheet → MongoIA): a shared file
       is copied into the chat cache, shown as its card and sent to the assistant with its path;
       shared text goes into the text box so the user can add a question before sending. */
    private void handleShareIntent(android.content.Intent intent) {
        if (intent == null || !android.content.Intent.ACTION_SEND.equals(intent.getAction())) return;
        android.net.Uri stream = intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM);
        CharSequence text = intent.getCharSequenceExtra(android.content.Intent.EXTRA_TEXT);
        String type = intent.getType();
        /* consumed: a configuration change or a restart must not share it again */
        intent.setAction(android.content.Intent.ACTION_MAIN);
        setChatVisible(true);
        if (stream != null) {
            shareFileToAssistant(stream, type, text);
        } else if (text != null && text.toString().trim().length() > 0) {
            String shared = text.toString().trim();
            String cur = input.getText().toString().trim();
            input.setText(cur.isEmpty() ? shared : cur + " " + shared);
            input.setSelection(input.getText().length());
            input.requestFocus();
        }
    }

    private void shareFileToAssistant(android.net.Uri source, String type, CharSequence caption) {
        PhoneTools.SharedReceipt r = PhoneTools.receiveShared(this, source, type);
        if (r.error != null) {
            appendLog(getString(R.string.error_prefix) + r.error);
            return;
        }
        /* like a file attached with the clip: the card in the chat and the file waits for the
           next question (it travels in the hidden meta line of the message) */
        addPendingAttachment(r);
        String extra = caption == null ? "" : caption.toString().trim();
        if (!extra.isEmpty()) {
            String cur = input.getText().toString().trim();
            input.setText(cur.isEmpty() ? extra : cur + " " + extra);
            input.setSelection(input.getText().length());
        }
        input.requestFocus();
    }

    private void dismissAttachPopup() {
        if (attachPopup != null) {
            attachPopup.dismiss();
            attachPopup = null;
        }
    }

    /* The clip menu: a small popup above the input bar with two rows (icon + label) in the
       bar's grey. Tapping outside closes it without choosing anything. What is picked becomes
       a card in the chat and travels with the next question (its path goes in the message so
       the model can open it). */
    private void showAttachMenu() {
        if (attachPopup != null && attachPopup.isShowing()) {
            dismissAttachPopup();
            return;
        }
        if (attachAnchor == null) return;

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Color.parseColor("#1E1E1E"));
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), Color.parseColor("#444444"));
        menu.setBackground(bg);
        menu.setPadding(dp(6), dp(6), dp(6), dp(6));
        menu.setClipToOutline(true);

        addAttachRow(menu, R.drawable.ic_file, getString(R.string.attach_file), () -> pickFile(false));
        addAttachRow(menu, R.drawable.ic_file_image, getString(R.string.attach_photo), () -> pickFile(true));

        final android.widget.PopupWindow popup = new android.widget.PopupWindow(menu,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setFocusable(true);
        popup.setElevation(dp(8));
        popup.setOnDismissListener(() -> {
            if (attachPopup == popup) attachPopup = null;
        });
        attachPopup = popup;

        menu.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int mh = menu.getMeasuredHeight();
        /* the popup sits just above the input bar, aligned with its left edge */
        popup.showAsDropDown(attachAnchor, 0, -(attachAnchor.getHeight() + mh + dp(6)));
    }

    /* one row of the clip popup: [icon] [label] in light grey, ripple on touch */
    private void addAttachRow(LinearLayout menu, int iconRes, String label, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(20), dp(10));
        row.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF), null, null));

        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(Color.parseColor("#CCCCCC"));
        row.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));

        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(Color.parseColor("#CCCCCC"));
        text.setTextSize(16);
        text.setPadding(dp(12), 0, 0, 0);
        row.addView(text);

        row.setOnClickListener(v -> {
            dismissAttachPopup();
            action.run();
        });
        menu.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void pickFile(boolean photo) {
        android.content.Intent i;
        if (photo) {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                i = new android.content.Intent(android.provider.MediaStore.ACTION_PICK_IMAGES);
            } else {
                i = new android.content.Intent(android.content.Intent.ACTION_GET_CONTENT)
                        .addCategory(android.content.Intent.CATEGORY_OPENABLE)
                        .setType("image/*");
            }
        } else {
            i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(android.content.Intent.CATEGORY_OPENABLE)
                    .setType("*/*");
        }
        try {
            startActivityForResult(i, photo ? REQ_PICK_PHOTO : REQ_PICK_FILE);
        } catch (Exception e) {
            appendLog(getString(R.string.error_prefix) + e.getClass().getSimpleName());
        }
    }

    /* a file chosen with the clip: copied to the chat cache (same as a shared file), shown as
       its card and kept for the next question */
    private void attachPickedUri(android.net.Uri uri, String type) {
        String mime = type;
        if (mime == null) {
            try {
                mime = getContentResolver().getType(uri);
            } catch (Exception ignored) {}
        }
        PhoneTools.SharedReceipt r = PhoneTools.receiveShared(this, uri, mime);
        if (r.error != null) {
            appendLog(getString(R.string.error_prefix) + r.error);
            return;
        }
        addPendingAttachment(r);
    }

    private void addPendingAttachment(PhoneTools.SharedReceipt r) {
        appendFileCard(r.name, r.mime, r.uri.toString());
        String path = new java.io.File(SharedFileProvider.dir(this), r.name).getAbsolutePath();
        pendingAttachments.add(new String[]{r.name, path, r.mime});
    }

    /* Invoked as the phone's digital assistant: show the chat, take the assist data the system
       hands over (screen texts, screenshot) and start listening */
    private void handleAssistIntent(android.content.Intent intent) {
        if (intent == null || !android.content.Intent.ACTION_ASSIST.equals(intent.getAction())) return;
        android.util.Log.i("MongoIA", "assistant invoked");
        try {
            android.app.assist.AssistStructure structure =
                    intent.getParcelableExtra(AssistContext.EXTRA_ASSIST_STRUCTURE);
            android.app.assist.AssistContent content =
                    intent.getParcelableExtra(AssistContext.EXTRA_ASSIST_CONTENT);
            if (structure != null || content != null) {
                /* the intent brings the screen itself: it replaces any previous one */
                AssistContext.reset();
                AssistContext.store(this, structure, content);
            } else if (!intent.getBooleanExtra(AssistContext.EXTRA_ALREADY_STORED, false)) {
                /* an invocation without data must not inherit the screen of an older one; the
                   voice interaction session stores its own data and marks the intent */
                AssistContext.reset();
            }
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "assist data failed: " + e);
        }
        /* the intent is consumed: the next invocation starts it over */
        intent.setAction(android.content.Intent.ACTION_MAIN);
        if (android.os.Build.VERSION.SDK_INT < 27) {
            /* showWhenLocked / turnScreenOn in the manifest are API 27+ */
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        setChatVisible(true);
        /* invoked to talk: the voice is silenced right away, not 350 ms later */
        silenceSpeechForUser();
        /* the assistant is ready to listen as soon as it opens */
        uiHandler.postDelayed(this::startRecording, 350);
    }

    /* Thumbnail inside the chat log; tapping it opens the image file in the phone's viewer */
    private void appendImageThumbnail(byte[] data, String caption) {
        try {
            android.graphics.Bitmap thumb = thumbnailBitmap(data);
            if (thumb == null) return;
            final android.net.Uri uri = saveShownImage(data);
            drawImageThumb(thumb, uri, caption);
            if (uri != null) {
                try {
                    String file = uri.getLastPathSegment();
                    logRecord(new org.json.JSONObject().put("t", "img")
                            .put("f", file == null ? "" : file)
                            .put("c", caption == null ? "" : caption));
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    /* the bitmap of an image scaled down to 200x110 dp at most, or null when it cannot be read */
    private android.graphics.Bitmap thumbnailBitmap(byte[] data) {
        android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

        int maxH = dp(110);
        int maxW = dp(200);
        int sample = 1;
        while ((bounds.outHeight / sample) > maxH * 2 || (bounds.outWidth / sample) > maxW * 2) {
            sample *= 2;
        }
        android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
        opts.inSampleSize = sample;
        android.graphics.Bitmap bmp =
                android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        if (bmp == null) return null;

        float scale = Math.min(1f, Math.min((float) maxW / bmp.getWidth(), (float) maxH / bmp.getHeight()));
        int w = Math.max(1, Math.round(bmp.getWidth() * scale));
        int h = Math.max(1, Math.round(bmp.getHeight() * scale));
        return android.graphics.Bitmap.createScaledBitmap(bmp, w, h, true);
    }

    /* a thumbnail on its own centred line, tappable to open the image file */
    private void drawImageThumb(android.graphics.Bitmap thumb, final android.net.Uri uri, String caption) {
        logContent.append('\n');
        int start = logContent.length();
        logContent.append(" ");
        logContent.setSpan(new FadeImageSpan(this, thumb),
                start, start + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (uri != null) {
            logContent.setSpan(new android.text.style.ClickableSpan() {
                @Override public void onClick(View widget) {
                    openImageFile(uri);
                }
                @Override public void updateDrawState(android.text.TextPaint ds) {
                    ds.setUnderlineText(false);
                }
            }, start, start + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        logContent.append('\n');
        /* the thumbnail sits alone on its line: centre it (paragraph span over the whole line) */
        logContent.setSpan(new android.text.style.AlignmentSpan.Standard(
                        android.text.Layout.Alignment.ALIGN_CENTER),
                start, logContent.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (caption != null && !caption.trim().isEmpty()) logContent.append(caption.trim()).append('\n');
        refreshLogIfLive();
        scrollLogToBottom();
    }

    /* Called from the tools thread (show_formula): draws the formula and adds it to the chat */
    private String showFormula(String latex) {
        android.graphics.Bitmap bmp;
        try {
            int maxW = Math.max(dp(120),
                    getResources().getDisplayMetrics().widthPixels - 2 * 32 - dp(8));
            bmp = Formula.render(latex, dp(21), maxW, dp(300), Color.parseColor("#EAF2FF"));
        } catch (Exception e) {
            return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
        }
        runOnUiThread(() -> {
            appendFormula(bmp);
            logRecord(logEntry("formula", "s", latex));
        });
        return null;
    }

    /* a formula drawn by Formula.render (transparent background): centred on its own line;
       tapping it opens a PNG with a dark backing so it shows in any viewer */
    private void appendFormula(android.graphics.Bitmap bmp) {
        try {
            android.graphics.Bitmap full = android.graphics.Bitmap.createBitmap(
                    bmp.getWidth(), bmp.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(full);
            canvas.drawColor(Color.parseColor("#101418"));
            canvas.drawBitmap(bmp, 0f, 0f, null);
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            full.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bos);
            final android.net.Uri uri = saveShownImage(bos.toByteArray());

            logContent.append('\n');
            int start = logContent.length();
            logContent.append(" ");
            logContent.setSpan(new FadeImageSpan(this, bmp), start, start + 1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (uri != null) {
                logContent.setSpan(new android.text.style.ClickableSpan() {
                    @Override public void onClick(View widget) {
                        openImageFile(uri);
                    }
                    @Override public void updateDrawState(android.text.TextPaint ds) {
                        ds.setUnderlineText(false);
                    }
                }, start, start + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            logContent.append('\n');
            logContent.setSpan(new android.text.style.AlignmentSpan.Standard(
                            android.text.Layout.Alignment.ALIGN_CENTER),
                    start, logContent.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            refreshLogIfLive();
            scrollLogToBottom();
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "formula not added: " + e);
        }
    }

    /* Called from the tools thread (show_file): the file is already copied to cacheDir/shared */
    private void onFileShared(String name, String mime, String uri) {
        runOnUiThread(() -> appendFileCard(name, mime, uri));
    }

    /* A file offered in the chat (show_file): a tile like the ones of a file explorer — the icon
       of the file type (by extension, with its colour) on top and the name with its extension
       underneath, centred; tapping any of it opens the system dialog to choose the app */
    private void appendFileCard(String name, String mime, String uriStr) {
        try {
            final android.net.Uri uri = android.net.Uri.parse(uriStr);
            final String displayName = name == null || name.trim().isEmpty() ? "file" : name.trim();
            final String openMime = mime;
            FileTypes.Kind kind = FileTypes.kindOf(displayName);
            int iconSize = dp(44);
            android.graphics.Bitmap icon = null;
            android.graphics.drawable.Drawable d = getDrawable(FileTypes.iconOf(kind));
            if (d != null) {
                d = d.mutate();
                d.setTint(FileTypes.colorOf(kind));
                d.setBounds(0, 0, iconSize, iconSize);
                icon = android.graphics.Bitmap.createBitmap(iconSize, iconSize,
                        android.graphics.Bitmap.Config.ARGB_8888);
                d.draw(new android.graphics.Canvas(icon));
            }
            logContent.append('\n');
            int start = logContent.length();
            logContent.append(" ");
            if (icon != null) {
                logContent.setSpan(new FadeImageSpan(this, icon), start, start + 1,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            logContent.append('\n');
            int nameStart = logContent.length();
            logContent.append(displayName);
            int nameEnd = logContent.length();
            logContent.setSpan(new android.text.style.ForegroundColorSpan(
                    Color.parseColor("#BFD8FF")), start, nameEnd,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            logContent.setSpan(new android.text.style.RelativeSizeSpan(0.85f),
                    nameStart, nameEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            logContent.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    nameStart, nameEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            logContent.setSpan(new android.text.style.ClickableSpan() {
                @Override public void onClick(View widget) {
                    openFileWithChooser(uri, openMime, displayName);
                }
                @Override public void updateDrawState(android.text.TextPaint ds) {
                    ds.setUnderlineText(false);
                }
            }, start, nameEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            logContent.setSpan(new android.text.style.AlignmentSpan.Standard(
                            android.text.Layout.Alignment.ALIGN_CENTER),
                    start, nameEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            logContent.append('\n');
            try {
                logRecord(new org.json.JSONObject().put("t", "file")
                        .put("n", displayName)
                        .put("m", mime == null ? "" : mime)
                        .put("u", uriStr == null ? "" : uriStr));
            } catch (Exception ignored) {}
            refreshLogIfLive();
            scrollLogToBottom();
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "file card not added: " + e);
        }
    }

    /* Every message added to the chat (the question, the streamed answer, a tool line, a file
       card, a formula, an image), and the chat being shown again, ends at the newest line: the
       scroll goes all the way down so the new text is on screen, even when the user had scrolled
       up. The scroll is applied once the TextView has laid the new text out: before that the
       view still has the old height and fullScroll() stops short of the bottom. */
    private void scrollLogToBottom() {
        if (logScroll == null) return;
        scrollToBottomPending = true;
        logScroll.post(() -> {
            if (logScroll == null) return;
            /* layout pending (the chat is hidden or not laid out yet): the layout listener of
               logText does the scroll once the text has its size */
            if (logText.isLayoutRequested() || logScroll.isLayoutRequested()
                    || logScroll.getHeight() == 0) return;
            applyScrollToBottom();
        });
    }

    /* consumes the pending flag and scrolls (posted, so it never runs inside a layout pass) */
    private void applyScrollToBottom() {
        if (logScroll == null || !scrollToBottomPending) return;
        scrollToBottomPending = false;
        logScroll.post(() -> {
            if (logScroll != null) logScroll.fullScroll(View.FOCUS_DOWN);
        });
    }

    /* the chooser intent that shows the system dialog to pick an app for the file */
    static android.content.Intent fileChooserIntent(android.net.Uri uri, String mime, String name) {
        android.content.Intent view = new android.content.Intent(android.content.Intent.ACTION_VIEW)
                .setDataAndType(uri, mime == null || mime.isEmpty() ? "*/*" : mime)
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        return android.content.Intent.createChooser(view, name)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                        | android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    /* the system dialog to choose an app for the file */
    private void openFileWithChooser(android.net.Uri uri, String mime, String name) {
        /* a card of a restored session points at a copy in cacheDir/shared that may have been
           pruned meanwhile: opening it could only fail inside the other app */
        String path = uri == null ? null : uri.getLastPathSegment();
        if (uri != null && SharedFileProvider.AUTHORITY.equals(uri.getAuthority())
                && (path == null || !new java.io.File(SharedFileProvider.dir(this), path).isFile())) {
            appendLog(getString(R.string.file_open_failed));
            return;
        }
        try {
            startActivity(fileChooserIntent(uri, mime, name));
        } catch (Exception e) {
            appendLog(getString(R.string.file_open_failed));
        }
    }

    /* Keeps the image in cacheDir/shown (served by SharedImageProvider) and prunes the old ones */
    private android.net.Uri saveShownImage(byte[] data) {
        try {
            java.io.File dir = SharedImageProvider.dir(this);
            String ext = ".png";
            String mime = PhoneTools.detectImageMime(data);
            if (mime != null) {
                if (mime.contains("jpeg")) ext = ".jpg";
                else if (mime.contains("gif")) ext = ".gif";
                else if (mime.contains("webp")) ext = ".webp";
            }
            java.io.File f = new java.io.File(dir, "img_" + System.currentTimeMillis() + ext);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
                fos.write(data);
            }
            /* keep the last 30 images */
            java.io.File[] files = dir.listFiles();
            if (files != null && files.length > 30) {
                java.util.Arrays.sort(files, java.util.Comparator.comparingLong(java.io.File::lastModified));
                for (int i = 0; i < files.length - 30; i++) files[i].delete();
            }
            return SharedImageProvider.uriFor(f);
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "could not save the shown image: " + e);
            return null;
        }
    }

    private void openImageFile(android.net.Uri uri) {
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW)
                .setDataAndType(uri, "image/*")
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception e) {
            appendLog(getString(R.string.image_open_failed));
        }
    }

    /* Permission to read images (screenshots / photos) for the analyze_image and show_image
       tools: it is asked when a tool needs a local image, never at app start. */
    private void requestImagePermission() {
        String perm = android.os.Build.VERSION.SDK_INT >= 33
                ? "android.permission.READ_MEDIA_IMAGES"
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{perm}, REQ_IMAGES);
        }
    }

    /** Called from the tools thread when a local image has to be read. */
    static void requestImagesPermission() {
        java.lang.ref.WeakReference<MainActivity> ref = current;
        final MainActivity a = ref != null ? ref.get() : null;
        if (a == null) return;
        a.runOnUiThread(a::requestImagePermission);
    }

    /* --------------------------- Location --------------------------- */

    private void requestLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            fetchLocation();
        } else {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
        }
    }

    /* how long the chat thread waits for the location read before sending the question */
    private static final long LOCATION_WAIT_MS = 400;

    /* getLastKnownLocation is not guaranteed to be instant (it goes through the location
       service and, with GPS, can take a while), so the read runs on its own thread; the
       caller gets the value back through locationForQuestion() when it needs it */
    private void fetchLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                        != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        final java.util.concurrent.CompletableFuture<String> f =
                new java.util.concurrent.CompletableFuture<>();
        pendingLocation = f;
        Thread t = new Thread(() -> {
            String loc = readLocation();
            if (loc != null && !loc.isEmpty()) locationStr = loc;
            f.complete(locationStr);
        }, "mongoia-location");
        t.setDaemon(true);
        t.start();
    }

    /* blocking read, only called from the thread started by fetchLocation() */
    private String readLocation() {
        try {
            android.location.LocationManager lm =
                    (android.location.LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return null;
            android.location.Location loc = null;
            for (String p : new String[]{android.location.LocationManager.GPS_PROVIDER,
                    android.location.LocationManager.NETWORK_PROVIDER}) {
                try {
                    android.location.Location l = lm.getLastKnownLocation(p);
                    if (l != null && (loc == null || l.getTime() > loc.getTime())) loc = l;
                } catch (SecurityException ignored) {}
            }
            if (loc != null) {
                return String.format(Locale.US, "%.3f, %.3f",
                        loc.getLatitude(), loc.getLongitude());
            }
        } catch (Exception ignored) {}
        return null;
    }

    /* Location for the question being sent. Called on the chat thread (not the UI thread):
       waits at most LOCATION_WAIT_MS for the read started by fetchLocation() and falls back
       to the last value known. */
    private String locationForQuestion() {
        java.util.concurrent.CompletableFuture<String> f = pendingLocation;
        if (f == null) return locationStr;
        try {
            return f.get(LOCATION_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            return locationStr;
        }
    }

    private void styleDialogButton(android.widget.Button b, String textColor, String bgColor) {
        if (b == null) return;
        b.setTextColor(Color.parseColor(textColor));
        b.setAllCaps(false);
        b.setTextSize(15);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Color.parseColor(bgColor));
        g.setCornerRadius(dp(12));
        g.setStroke(dp(1), Color.parseColor("#444444"));
        b.setBackground(g);
        b.setPadding(dp(20), dp(10), dp(20), dp(10));
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    /* --------------------------- Settings --------------------------- */

    private void showSettings() {
        SharedPreferencesHelper prefs = new SharedPreferencesHelper(this);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(16), dp(20), dp(16));
        box.setBackgroundColor(Color.BLACK);

        box.addView(overlayHeader(getString(R.string.settings), this::closeOverlay));

        TextView keyLabel = new TextView(this);
        keyLabel.setText(getString(R.string.settings_api_key));
        keyLabel.setTextColor(Color.parseColor("#AAAAAA"));
        keyLabel.setTextSize(14);
        keyLabel.setPadding(0, dp(20), 0, 0);
        box.addView(keyLabel);

        final EditText keyField = new EditText(this);
        keyField.setHint("sk-...");
        keyField.setHintTextColor(Color.parseColor("#666666"));
        keyField.setTextColor(Color.WHITE);
        keyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyField.setText(SecretStore.getApiKey(this));
        android.graphics.drawable.GradientDrawable kbg = new android.graphics.drawable.GradientDrawable();
        kbg.setColor(Color.parseColor("#2A2A2A"));
        kbg.setCornerRadius(dp(12));
        kbg.setStroke(dp(1), Color.parseColor("#444444"));
        keyField.setBackground(kbg);
        keyField.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(keyField);

        TextView langLabel = new TextView(this);
        langLabel.setText(getString(R.string.settings_language));
        langLabel.setTextColor(Color.parseColor("#AAAAAA"));
        langLabel.setTextSize(14);
        langLabel.setPadding(0, dp(20), 0, dp(4));
        box.addView(langLabel);

        final String[] langCodes = {"ca-ES", "es-ES", "en-US", "fr-FR", "it-IT", "pt-PT", "de-DE"};
        /* language endonyms so every option is readable in any UI language */
        final String[] langNames = {"Català", "Español", "English", "Français", "Italiano", "Português", "Deutsch"};
        String cur = prefs.getString("lang", "ca-ES");
        int curIdx = 0;
        for (int i = 0; i < langCodes.length; i++) {
            if (langCodes[i].equals(cur)) { curIdx = i; break; }
        }
        final int[] selected = {curIdx};

        final android.widget.Spinner spinner = new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_item, langNames) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextColor(Color.WHITE);
                tv.setTextSize(16);
                return tv;
            }
            @Override
            public View getDropDownView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(position, convertView, parent);
                tv.setTextColor(Color.WHITE);
                tv.setBackgroundColor(Color.parseColor("#2A2A2A"));
                tv.setPadding(dp(16), dp(12), dp(16), dp(12));
                return tv;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(curIdx);
        android.graphics.drawable.GradientDrawable sbg = new android.graphics.drawable.GradientDrawable();
        sbg.setColor(Color.parseColor("#2A2A2A"));
        sbg.setCornerRadius(dp(12));
        sbg.setStroke(dp(1), Color.parseColor("#444444"));
        spinner.setBackground(sbg);
        spinner.setPadding(dp(12), dp(8), dp(12), dp(8));
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                selected[0] = pos;
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) {}
        });
        box.addView(spinner);

        TextView nameLabel = new TextView(this);
        nameLabel.setText(getString(R.string.settings_assistant_name));
        nameLabel.setTextColor(Color.parseColor("#AAAAAA"));
        nameLabel.setTextSize(14);
        nameLabel.setPadding(0, dp(20), 0, dp(4));
        box.addView(nameLabel);

        final EditText nameField = new EditText(this);
        nameField.setHint(DeepSeekClient.DEFAULT_ASSISTANT_NAME);
        nameField.setHintTextColor(Color.parseColor("#666666"));
        nameField.setTextColor(Color.WHITE);
        nameField.setInputType(InputType.TYPE_CLASS_TEXT);
        nameField.setSingleLine(true);
        nameField.setText(prefs.getString(DeepSeekClient.PREF_ASSISTANT_NAME, ""));
        android.graphics.drawable.GradientDrawable nbg = new android.graphics.drawable.GradientDrawable();
        nbg.setColor(Color.parseColor("#2A2A2A"));
        nbg.setCornerRadius(dp(12));
        nbg.setStroke(dp(1), Color.parseColor("#444444"));
        nameField.setBackground(nbg);
        nameField.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(nameField);

        TextView roundsLabel = new TextView(this);
        roundsLabel.setText(getString(R.string.settings_max_tool_rounds));
        roundsLabel.setTextColor(Color.parseColor("#AAAAAA"));
        roundsLabel.setTextSize(14);
        roundsLabel.setPadding(0, dp(20), 0, dp(4));
        box.addView(roundsLabel);

        final EditText roundsField = new EditText(this);
        roundsField.setHint(String.valueOf(DeepSeekClient.DEFAULT_MAX_TOOL_ROUNDS));
        roundsField.setHintTextColor(Color.parseColor("#666666"));
        roundsField.setTextColor(Color.WHITE);
        roundsField.setInputType(InputType.TYPE_CLASS_NUMBER);
        roundsField.setText(prefs.getString(DeepSeekClient.PREF_MAX_TOOL_ROUNDS, ""));
        android.graphics.drawable.GradientDrawable rbg = new android.graphics.drawable.GradientDrawable();
        rbg.setColor(Color.parseColor("#2A2A2A"));
        rbg.setCornerRadius(dp(12));
        rbg.setStroke(dp(1), Color.parseColor("#444444"));
        roundsField.setBackground(rbg);
        roundsField.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(roundsField);

        LinearLayout agentRow = settingsToggleRow(getString(R.string.settings_agent),
                getString(R.string.settings_agent_desc), PhoneTools.agentEnabled(this));
        box.addView(agentRow);
        final ToggleSwitch agentSwitch = (ToggleSwitch) agentRow.getTag();

        LinearLayout assistantRow = settingsToggleRow(getString(R.string.settings_assistant),
                getString(R.string.settings_assistant_desc), PhoneTools.assistantEnabled(this));
        box.addView(assistantRow);
        final ToggleSwitch assistantSwitch = (ToggleSwitch) assistantRow.getTag();

        /* Assistant needs Agent: with Agent off the Assistant switch is off and disabled */
        final Runnable syncAssistant = () -> {
            boolean agentOn = agentSwitch.isChecked();
            if (!agentOn) assistantSwitch.setChecked(false);
            assistantSwitch.setEnabled(agentOn);
        };
        syncAssistant.run();
        agentSwitch.setOnChangeListener((v, checked) -> syncAssistant.run());

        Button protectedBtn = new Button(this);
        protectedBtn.setText(getString(R.string.settings_protected_apps));
        styleDialogButton(protectedBtn, "#7FB3FF", "#2A2A2A");
        LinearLayout.LayoutParams pbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbp.setMargins(0, dp(24), 0, 0);
        protectedBtn.setOnClickListener(v -> showProtectedApps());
        box.addView(protectedBtn, pbp);

        /* ROLE_ASSISTANT: same as Settings > Apps > Default apps > Digital assistant app */
        Button assistantBtn = new Button(this);
        assistantBtn.setText(getString(R.string.settings_assistant_role));
        styleDialogButton(assistantBtn, "#7FB3FF", "#2A2A2A");
        LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abp.setMargins(0, dp(12), 0, 0);
        assistantBtn.setOnClickListener(v -> requestAssistantRole());
        box.addView(assistantBtn, abp);

        /* SYSTEM_ALERT_WINDOW: lets MongoIA come back to the foreground even when it is not the
           digital assistant (Settings > Special app access > Display over other apps) */
        Button overlayBtn = new Button(this);
        overlayBtn.setText(getString(R.string.settings_overlay_permission));
        styleDialogButton(overlayBtn, "#7FB3FF", "#2A2A2A");
        LinearLayout.LayoutParams obp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        obp.setMargins(0, dp(12), 0, 0);
        overlayBtn.setOnClickListener(v -> requestOverlayPermission());
        box.addView(overlayBtn, obp);

        Button foregroundBtn = new Button(this);
        foregroundBtn.setText(getString(R.string.settings_foreground_test));
        styleDialogButton(foregroundBtn, "#7FB3FF", "#2A2A2A");
        LinearLayout.LayoutParams fbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fbp.setMargins(0, dp(12), 0, 0);
        foregroundBtn.setOnClickListener(v -> foregroundSelfTest());
        box.addView(foregroundBtn, fbp);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, dp(16), 0, 0);

        Button saveBtn = new Button(this);
        saveBtn.setText(getString(R.string.save));
        styleDialogButton(saveBtn, "#7FB3FF", "#2A2A2A");
        saveBtn.setOnClickListener(v -> {
            SecretStore.putApiKey(this, keyField.getText().toString().trim());
            prefs.putString(DeepSeekClient.PREF_ASSISTANT_NAME,
                    nameField.getText().toString().trim());
            String rounds = roundsField.getText().toString().trim();
            /* stored clamped, so the field keeps showing the value that is really used */
            if (!rounds.isEmpty()) rounds = String.valueOf(DeepSeekClient.parseToolRounds(rounds));
            prefs.putString(DeepSeekClient.PREF_MAX_TOOL_ROUNDS, rounds);
            boolean agentOn = agentSwitch.isChecked();
            prefs.putBoolean(PhoneTools.PREF_AGENT, agentOn);
            prefs.putBoolean(PhoneTools.PREF_ASSISTANT, agentOn && assistantSwitch.isChecked());
            /* the loaded tools belong to the old options: start the list clean */
            PhoneTools.resetSession();
            String oldLang = prefs.getString("lang", "ca-ES");
            String newLang = langCodes[selected[0]];
            prefs.putString("lang", newLang);
            closeOverlay();
            /* the UI locale is applied in attachBaseContext: recreate to switch it */
            if (!newLang.equals(oldLang)) recreate();
        });
        buttons.addView(saveBtn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button cancelBtn = new Button(this);
        cancelBtn.setText(getString(R.string.cancel));
        styleDialogButton(cancelBtn, "#CCCCCC", "#2A2A2A");
        cancelBtn.setOnClickListener(v -> closeOverlay());
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cancelLp.setMargins(dp(12), 0, 0, 0);
        buttons.addView(cancelBtn, cancelLp);
        box.addView(buttons);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.BLACK);
        scroll.addView(box);
        openOverlay(scroll);
    }

    /* one Settings row: [title + description] [hand-drawn toggle]; the ToggleSwitch is kept in the row's tag */
    private LinearLayout settingsToggleRow(String title, String desc, boolean on) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(20), 0, 0);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(16);
        texts.addView(titleView);

        TextView descView = new TextView(this);
        descView.setText(desc);
        descView.setTextColor(Color.parseColor("#AAAAAA"));
        descView.setTextSize(12);
        descView.setPadding(0, dp(2), 0, 0);
        texts.addView(descView);

        ToggleSwitch sw = new ToggleSwitch(this);
        sw.setChecked(on);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(52), dp(30));
        slp.setMargins(dp(12), 0, 0, 0);
        row.addView(sw, slp);
        row.setTag(sw);
        return row;
    }

    /*
     * Make MongoIA the digital assistant (ROLE_ASSISTANT).
     *
     * The role cannot be requested with RoleManager.createRequestRoleIntent(): Android's
     * PermissionController defines it with requestable="false" (roles.xml), so its dialog says
     * "Role is not requestable" and closes at once without granting anything — the button used to
     * blink and do nothing. The only way in is the system screen where the assistant is chosen,
     * so this opens it (Assist & voice input / Digital assistant app) and says what to pick.
     */
    private void requestAssistantRole() {
        /* RoleManager is API 29: on older Android only the system screen exists */
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            try {
                android.app.role.RoleManager rm = getSystemService(android.app.role.RoleManager.class);
                if (rm != null && rm.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)) {
                    notifyUser(getString(R.string.role_already));
                    closeOverlay();
                    return;
                }
            } catch (Exception ignored) {}
        }
        if (openAssistantSettings()) {
            notifyUser(getString(R.string.role_open_settings));
        } else {
            notifyUser(getString(R.string.role_unavailable));
        }
        closeOverlay();
    }

    /* The system screen where the digital assistant is chosen; false when none can be opened */
    private boolean openAssistantSettings() {
        android.content.Intent[] tries = {
                new android.content.Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS),
                new android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
                new android.content.Intent(android.provider.Settings.ACTION_SETTINGS)
        };
        for (android.content.Intent i : tries) {
            try {
                if (i.resolveActivity(getPackageManager()) == null) continue;
                i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                android.util.Log.i("MongoIA", "assistant settings opened: " + i.getAction());
                return true;
            } catch (Exception e) {
                android.util.Log.i("MongoIA", "assistant settings " + i.getAction() + " failed: " + e);
            }
        }
        return false;
    }

    /*
     * Feedback for the actions of the Settings panel that leave the app (system permissions, the
     * assistant role): the chat log is hidden behind the panel and behind the system screen, so
     * the message is also shown as a toast.
     */
    private void notifyUser(String text) {
        appendLog(text);
        try {
            android.widget.Toast.makeText(getApplicationContext(), text, android.widget.Toast.LENGTH_LONG).show();
        } catch (Exception ignored) {}
    }

    /* SYSTEM_ALERT_WINDOW ("Display over other apps"): the other way MongoIA has to come back to
       the foreground from the background, without being the digital assistant */
    private void requestOverlayPermission() {
        if (Foreground.overlayGranted(this)) {
            notifyUser(getString(R.string.overlay_already));
            closeOverlay();
            return;
        }
        if (!Foreground.openOverlaySettings(this)) {
            appendLog(getString(R.string.overlay_open_failed));
        }
    }

    /* Settings self-test: hides the app and brings it back a moment later, so the exemption
       (assistant role or overlay permission) can be checked on the phone */
    private void foregroundSelfTest() {
        android.util.Log.i("MongoIA", "foreground self-test: canComeToFront="
                + Foreground.canComeToFront(this));
        if (!Foreground.canComeToFront(this)) {
            notifyUser(getString(R.string.foreground_needs_permission));
            closeOverlay();
            return;
        }
        closeOverlay();
        moveTaskToBack(true);
        uiHandler.postDelayed(() -> {
            if (!Foreground.bringToFront(this)) notifyUser(getString(R.string.foreground_failed));
        }, 1500);
    }

    /* ------------------------- full screen overlays ------------------------- */

    private void openOverlay(View content) {
        closeOverlay();
        FrameLayout o = new FrameLayout(this);
        o.setBackgroundColor(Color.BLACK);
        /* consume the touches so nothing behind reacts */
        o.setClickable(true);
        o.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rootView.addView(o, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay = o;
    }

    private void closeOverlay() {
        if (overlay != null) {
            rootView.removeView(overlay);
            overlay = null;
        }
        cancelQuestion();
    }

    private void cancelQuestion() {
        java.util.concurrent.CompletableFuture<String[]> f = questionAnswer;
        questionAnswer = null;
        if (f != null) f.complete(null);
    }

    /* Called from the tools thread (ask_user): shows the question and waits for the answer */
    private String[] askUser(String question, String[] options, boolean multiple) {
        java.util.concurrent.CompletableFuture<String[]> f = new java.util.concurrent.CompletableFuture<>();
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                f.complete(null);
                return;
            }
            showQuestionOverlay(question, options, multiple, f);
        });
        try {
            return f.get();
        } catch (Exception e) {
            return null;
        }
    }

    /* ask_user dialog: the question and one element per option (buttons for a single choice,
       checkboxes for a multiple choice) or a text field when there are no options */
    private void showQuestionOverlay(String question, String[] options, boolean multiple,
                                     java.util.concurrent.CompletableFuture<String[]> answer) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(16), dp(20), dp(16));
        box.setBackgroundColor(Color.BLACK);
        box.addView(overlayHeader(getString(R.string.ask_title), this::closeOverlay));

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(16), 0, dp(8));
        scroll.addView(body);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView q = new TextView(this);
        q.setText(question);
        q.setTextColor(Color.WHITE);
        q.setTextSize(20);
        q.setPadding(0, 0, 0, dp(12));
        body.addView(q);

        if (options.length > 0 && !multiple) {
            /* single choice: one button per option; tapping it answers at once */
            for (final String option : options) {
                Button b = new Button(this);
                b.setText(option);
                styleDialogButton(b, "#EAF2FF", "#2A2A2A");
                b.setOnClickListener(v -> finishQuestion(new String[]{option}));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, dp(10), 0, 0);
                body.addView(b, lp);
            }
            addQuestionButtons(box, null);
            openQuestion(box, answer);
            return;
        }

        if (options.length > 0) {
            /* multiple choice: checkboxes and a confirm button */
            final List<android.widget.CheckBox> checks = new ArrayList<>();
            for (String option : options) {
                android.widget.CheckBox cb = new android.widget.CheckBox(this);
                cb.setText(option);
                cb.setTextColor(Color.WHITE);
                cb.setTextSize(17);
                cb.setPadding(dp(4), dp(10), dp(4), dp(10));
                checks.add(cb);
                body.addView(cb);
            }
            final Button confirm = addQuestionButtons(box, () -> {
                List<String> chosen = new ArrayList<>();
                for (android.widget.CheckBox cb : checks) {
                    if (cb.isChecked()) chosen.add(cb.getText().toString());
                }
                finishQuestion(chosen.toArray(new String[0]));
            });
            confirm.setEnabled(false);
            confirm.setAlpha(0.4f);
            for (android.widget.CheckBox cb : checks) {
                cb.setOnCheckedChangeListener((b, on) -> {
                    boolean ready = anyChecked(checks);
                    confirm.setEnabled(ready);
                    confirm.setAlpha(ready ? 1f : 0.4f);
                });
            }
            openQuestion(box, answer);
            return;
        }

        /* no options: the user writes the answer */
        EditText field = new EditText(this);
        field.setHint(getString(R.string.ask_hint));
        field.setHintTextColor(Color.parseColor("#666666"));
        field.setTextColor(Color.WHITE);
        field.setTextSize(17);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Color.parseColor("#2A2A2A"));
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.parseColor("#444444"));
        field.setBackground(bg);
        field.setPadding(dp(12), dp(10), dp(12), dp(10));
        body.addView(field);
        final Button confirm = addQuestionButtons(box, () -> {
            String text = field.getText().toString().trim();
            if (!text.isEmpty()) finishQuestion(new String[]{text});
        });
        confirm.setEnabled(false);
        confirm.setAlpha(0.4f);
        field.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                boolean ready = s.toString().trim().length() > 0;
                confirm.setEnabled(ready);
                confirm.setAlpha(ready ? 1f : 0.4f);
            }
        });
        openQuestion(box, answer);
    }

    /* shows the question overlay and only then arms it: openOverlay() closes the previous
       overlay (cancelling a question that was still waiting), so the new future must be
       attached after that */
    private void openQuestion(LinearLayout box, java.util.concurrent.CompletableFuture<String[]> answer) {
        openOverlay(box);
        questionAnswer = answer;
    }

    /* bottom row of the question dialog: Answer (only when there is something to confirm) and Cancel */
    private Button addQuestionButtons(LinearLayout box, Runnable onConfirm) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(16), 0, 0);

        Button confirm = null;
        if (onConfirm != null) {
            confirm = new Button(this);
            confirm.setText(getString(R.string.ask_answer));
            styleDialogButton(confirm, "#7FB3FF", "#2A2A2A");
            confirm.setOnClickListener(v -> onConfirm.run());
            row.addView(confirm, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        Button cancel = new Button(this);
        cancel.setText(getString(R.string.cancel));
        styleDialogButton(cancel, "#CCCCCC", "#2A2A2A");
        cancel.setOnClickListener(v -> closeOverlay());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (confirm != null) clp.setMargins(dp(12), 0, 0, 0);
        row.addView(cancel, clp);

        box.addView(row);
        return confirm;
    }

    private static boolean anyChecked(List<android.widget.CheckBox> checks) {
        for (android.widget.CheckBox cb : checks) {
            if (cb.isChecked()) return true;
        }
        return false;
    }

    private void finishQuestion(String[] answer) {
        java.util.concurrent.CompletableFuture<String[]> f = questionAnswer;
        questionAnswer = null;
        closeOverlay();
        if (f != null) f.complete(answer);
    }

    /* back arrow button + title, used by the full screen views */
    private LinearLayout overlayHeader(String title, Runnable onBack) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        Button back = new Button(this);
        back.setText("\u2039 " + getString(R.string.back));
        styleDialogButton(back, "#7FB3FF", "#2A2A2A");
        back.setOnClickListener(v -> onBack.run());
        head.addView(back);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(20);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setTextColor(Color.WHITE);
        t.setPadding(dp(16), 0, 0, 0);
        head.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return head;
    }

    /* List of installed apps with a switch each: ON = the assistant cannot see or touch it.
       The list is loaded in a background thread so the UI never freezes. */
    private void showProtectedApps() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.setBackgroundColor(Color.BLACK);
        box.addView(overlayHeader(getString(R.string.settings_protected_apps), this::closeOverlay));

        TextView desc = new TextView(this);
        desc.setText(getString(R.string.settings_protected_apps_desc));
        desc.setTextColor(Color.parseColor("#AAAAAA"));
        desc.setTextSize(13);
        desc.setPadding(0, dp(10), 0, dp(10));
        box.addView(desc);

        /* filter box: only the apps whose label or package contains every typed word stay listed */
        LinearLayout filterBox = new LinearLayout(this);
        filterBox.setOrientation(LinearLayout.HORIZONTAL);
        filterBox.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable fbg = new android.graphics.drawable.GradientDrawable();
        fbg.setColor(Color.parseColor("#2A2A2A"));
        fbg.setCornerRadius(dp(12));
        fbg.setStroke(dp(1), Color.parseColor("#444444"));
        filterBox.setBackground(fbg);
        filterBox.setPadding(dp(12), dp(4), dp(6), dp(4));

        final EditText filterField = new EditText(this);
        filterField.setHint(getString(R.string.settings_protected_filter));
        filterField.setHintTextColor(Color.parseColor("#666666"));
        filterField.setTextColor(Color.WHITE);
        filterField.setInputType(InputType.TYPE_CLASS_TEXT);
        filterField.setSingleLine(true);
        filterField.setBackgroundColor(Color.TRANSPARENT);
        filterField.setPadding(0, dp(8), 0, dp(8));
        filterBox.addView(filterField, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView clearFilter = new TextView(this);
        clearFilter.setText("\u2715");
        clearFilter.setTextColor(Color.parseColor("#AAAAAA"));
        clearFilter.setTextSize(18);
        clearFilter.setPadding(dp(10), dp(6), dp(10), dp(6));
        clearFilter.setContentDescription(getString(R.string.settings_protected_filter_clear));
        clearFilter.setVisibility(View.GONE);
        clearFilter.setOnClickListener(v -> filterField.setText(""));
        filterBox.addView(clearFilter);

        box.addView(filterBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        /* "Protect all": switches every row of the list on/off */
        LinearLayout allRow = new LinearLayout(this);
        allRow.setOrientation(LinearLayout.HORIZONTAL);
        allRow.setGravity(Gravity.CENTER_VERTICAL);
        allRow.setPadding(0, dp(6), 0, dp(10));

        final ToggleSwitch allToggle = new ToggleSwitch(this);
        allToggle.setChecked(ProtectedApps.isDefaultProtected(this));
        TextView allLabel = new TextView(this);
        allLabel.setText(getString(R.string.settings_protect_all));
        allLabel.setTextColor(Color.WHITE);
        allLabel.setTextSize(16);
        allLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        allLabel.setPadding(dp(12), 0, 0, 0);
        allRow.addView(allToggle, new LinearLayout.LayoutParams(dp(52), dp(30)));
        allRow.addView(allLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(allRow);

        final java.util.List<ToggleSwitch> rowSwitches = new java.util.ArrayList<>();
        final java.util.List<String> rowPkgs = new java.util.ArrayList<>();
        final java.util.List<View> rowViews = new java.util.ArrayList<>();
        final java.util.List<String> rowNames = new java.util.ArrayList<>();
        final java.util.List<String> rowIds = new java.util.ArrayList<>();

        final Runnable applyFilter = () -> {
            String q = filterField.getText().toString();
            clearFilter.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
            for (int i = 0; i < rowViews.size(); i++) {
                rowViews.get(i).setVisibility(
                        ProtectedApps.matchesFilter(q, rowNames.get(i), rowIds.get(i))
                                ? View.VISIBLE : View.GONE);
            }
        };
        filterField.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                applyFilter.run();
            }
        });
        allToggle.setOnChangeListener((v, checked) -> {
            ProtectedApps.setAll(this, checked);
            for (ToggleSwitch sw : rowSwitches) sw.setChecked(checked);
            android.util.Log.i("MongoIA", "protect all -> " + checked);
            /* the protection changed: start a clean conversation so the model does not
               rely on what was said about the apps before */
            startNewSession();
        });

        final android.widget.ProgressBar progress = new android.widget.ProgressBar(this);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        plp.setMargins(0, dp(24), 0, 0);
        box.addView(progress, plp);

        final android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.setVisibility(View.GONE);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        openOverlay(box);

        final android.content.pm.PackageManager pm = getPackageManager();
        new Thread(() -> {
            final class Row {
                String pkg, label;
                android.graphics.drawable.Drawable icon;
            }
            android.content.Intent main = new android.content.Intent(android.content.Intent.ACTION_MAIN);
            main.addCategory(android.content.Intent.CATEGORY_LAUNCHER);
            java.util.List<android.content.pm.ResolveInfo> apps = pm.queryIntentActivities(main, 0);
            final java.util.List<Row> rows = new java.util.ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (android.content.pm.ResolveInfo ri : apps) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(getPackageName())) continue;
                if (!seen.add(pkg)) continue;
                Row r = new Row();
                r.pkg = pkg;
                CharSequence lbl = ri.loadLabel(pm);
                r.label = lbl != null ? lbl.toString() : pkg;
                r.icon = ri.loadIcon(pm);
                rows.add(r);
            }
            rows.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.label, b.label));

            runOnUiThread(() -> {
                if (overlay == null) return;   /* the view was closed meanwhile */
                for (int i = 0; i < rows.size(); i++) {
                    Row r = rows.get(i);
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(0, dp(8), 0, dp(8));

                    /* [toggle] [icon] [name] */
                    final ToggleSwitch sw = new ToggleSwitch(this);
                    sw.setChecked(ProtectedApps.isProtected(this, r.pkg));
                    rowSwitches.add(sw);
                    rowPkgs.add(r.pkg);
                    final String pkg = r.pkg;
                    sw.setOnChangeListener((v, checked) -> {
                        ProtectedApps.set(this, pkg, checked);
                        /* "Protect all" is on only while every app is protected */
                        boolean all = true;
                        for (ToggleSwitch s : rowSwitches) {
                            if (!s.isChecked()) { all = false; break; }
                        }
                        if (all) ProtectedApps.setAll(this, true);
                        allToggle.setChecked(all);
                        android.util.Log.i("MongoIA", "protected app " + pkg + " -> " + checked);
                        /* the protection changed: new session, so the log cannot mislead the model */
                        startNewSession();
                    });
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(52), dp(30));
                    tlp.setMargins(0, 0, dp(12), 0);
                    row.addView(sw, tlp);

                    android.widget.ImageView icon = new android.widget.ImageView(this);
                    icon.setImageDrawable(r.icon);
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(36), dp(36));
                    ilp.setMargins(0, 0, dp(12), 0);
                    row.addView(icon, ilp);

                    TextView name = new TextView(this);
                    name.setText(r.label);
                    name.setTextColor(Color.WHITE);
                    name.setTextSize(15);
                    name.setSingleLine(true);
                    name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    row.addView(name, new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    list.addView(row, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    rowViews.add(row);
                    rowNames.add(r.label);
                    rowIds.add(r.pkg);
                }
                /* the general switch follows the real state of the list, not the stored default */
                allToggle.setChecked(ProtectedApps.areAllProtected(this, rowPkgs));
                applyFilter.run();   /* text typed while the list was loading */
                progress.setVisibility(View.GONE);
                scroll.setVisibility(View.VISIBLE);
            });
        }, "protected-apps").start();
    }

    /* ----------------------------- Chat ----------------------------- */

    /* Drops the oldest part of the log once it goes over MAX_LOG_CHARS: a very long
       conversation must not grow the TextView (and its layout) without bound. */
    private void trimLog() {
        int excess = logContent.length() - MAX_LOG_CHARS;
        if (excess <= 0) return;
        /* cut at the next line break so no line is left half cut */
        int cut = excess;
        while (cut < logContent.length() && logContent.charAt(cut) != '\n') cut++;
        if (cut >= logContent.length()) cut = excess;
        else cut++;
        logContent.delete(0, cut);
        if (streamStart >= 0) streamStart = Math.max(0, streamStart - cut);
    }

    private void refreshLog() {
        trimLog();
        fadeHash = -1;
        /* the spans live in whichever spannable was the TextView's text: remove them from there */
        if (fadeHost != null) {
            for (FadeSpan sp : fadeSpans) fadeHost.removeSpan(sp);
        }
        fadeSpans.clear();
        fadeHost = null;
        logText.setText(logContent);
        logText.post(() -> {
            applyTextFade();
            updateScrollBar();
        });
        scrollLogToBottom();
    }

    /*
     * The text fades out while it crosses the waveform band in the middle of the view and
     * gets its colour back when it moves away (scrolling or resizing the view).
     */
    /*
     * Scroll position and thumb size for the indicator drawn (by the renderer, under the
     * waveform lines) at the right edge of the chat log.
     *
     * The renderer covers the whole window, so the thumb has to be placed in the band the
     * ScrollView of the log occupies on screen: with the raw fractions it started at the very
     * top of the window when the log was at the top (it "hit the ceiling") and sank under the
     * input bar at the bottom. Now top/bottom of the log are translated to the renderer's
     * 0..1 height and the thumb only moves inside that band.
     */
    private void updateScrollBar() {
        if (logScroll == null || surface == null) return;
        /* nothing to show while the chat (and its log) is hidden */
        if (chatPanel == null || chatPanel.getVisibility() != View.VISIBLE) {
            surface.queueEvent(() -> GLRenderer.setScroll(0f, 1f));
            return;
        }
        View content = logScroll.getChildAt(0);
        int contentH = content != null ? content.getHeight() : 0;
        int viewH = logScroll.getHeight();
        int surfH = surface.getHeight();
        /* span 1 = the shader draws no indicator */
        float p = 0f, sp = 1f;
        if (viewH > 0 && contentH > viewH && surfH > 0) {
            float span = (float) viewH / (float) contentH;      /* visible part of the log */
            int range = contentH - viewH;
            float pos = range > 0 ? (float) logScroll.getScrollY() / (float) range : 0f;
            int[] s = new int[2];
            int[] l = new int[2];
            surface.getLocationOnScreen(s);
            logScroll.getLocationOnScreen(l);
            /* renderer height 1 = top of the surface, 0 = its bottom */
            float band = (float) viewH / (float) surfH;
            float top = 1f - (l[1] - s[1]) / (float) surfH;
            float thumbH = span * band;
            if (band > 0f && thumbH > 0f) {
                float thumbTop = top - pos * (band - thumbH);
                p = 1f - thumbTop;
                sp = thumbH;
                /* a thumb as tall as the whole band means nothing to scroll: hide it */
                if (sp >= 0.999f) { p = 0f; sp = 1f; }
            }
        }
        final float fp = p, fsp = sp;
        surface.queueEvent(() -> GLRenderer.setScroll(fp, fsp));
    }

    private void applyTextFade() {
        if (surface == null) return;
        android.text.Layout layout = logText.getLayout();
        if (layout == null) return;
        int h = surface.getHeight();
        if (h <= 0) return;

        int[] lt = new int[2];
        logText.getLocationOnScreen(lt);
        int[] sf = new int[2];
        surface.getLocationOnScreen(sf);
        float centre = sf[1] + h * 0.5f;   /* centre of the waveform band, on screen */
        float band = h * 0.22f;            /* shaded area: above and below the lines */

        int count = layout.getLineCount();
        FadeImageSpan[] images = logContent.getSpans(0, logContent.length(), FadeImageSpan.class);
        float[] alphas = new float[count];
        int hash = 17 * 31 + logContent.length() + images.length;
        for (int i = 0; i < count; i++) {
            float mid = lt[1] + (layout.getLineTop(i) + layout.getLineBottom(i)) * 0.5f;
            float d = Math.abs(mid - centre);
            /* 0 on the waveform band, back to full opacity once it is band*0.75 away */
            float a = Math.min(1f, Math.max(0f, (d - band * 0.25f) / (band * 0.75f)));
            a = a * a * (3f - 2f * a);
            alphas[i] = a;
            hash = hash * 31 + Math.round(a * 255f);
        }
        if (hash == fadeHash) return;
        fadeHash = hash;

        /* the fade only changes colours (a CharacterStyle, resolved by the TextView on every
           draw), so the spans go on the TextView's own text and the view is just invalidated:
           setText would copy the whole log and re-layout it on every scroll step */
        CharSequence current = logText.getText();
        android.text.Spannable target =
                current instanceof android.text.Spannable ? (android.text.Spannable) current : null;
        android.text.Spannable dest = target != null ? target : logContent;

        if (fadeHost != null) {
            for (FadeSpan sp : fadeSpans) fadeHost.removeSpan(sp);
        }
        fadeSpans.clear();
        fadeHost = dest;
        for (int i = 0; i < count; i++) {
            if (alphas[i] >= 0.999f) continue;
            int start = layout.getLineStart(i);
            int end = layout.getLineEnd(i);
            if (end <= start) continue;
            int base = baseColorAt(start, end);
            int color = (base & 0x00FFFFFF) | (Math.round(alphas[i] * 255f) << 24);
            FadeSpan span = new FadeSpan(color, textShadowRadius);
            dest.setSpan(span, start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            fadeSpans.add(span);
        }
        /* the background boxes (inline code, code blocks) fade with the text they hold; a block
           that spans several lines takes the opacity of the most faded one */
        for (FadeBgSpan bg : logContent.getSpans(0, logContent.length(), FadeBgSpan.class)) {
            int at = logContent.getSpanStart(bg);
            int to = logContent.getSpanEnd(bg);
            if (at < 0) continue;
            int from = layout.getLineForOffset(Math.min(at, logContent.length() - 1));
            int until = layout.getLineForOffset(
                    Math.max(at, Math.min(to - 1, logContent.length() - 1)));
            float a = 1f;
            for (int l = from; l <= until && l < count; l++) {
                if (l >= 0) a = Math.min(a, alphas[l]);
            }
            bg.setAlpha(a);
        }
        /* the images of the log follow the opacity of the line they sit on */
        for (FadeImageSpan img : images) {
            int at = logContent.getSpanStart(img);
            int line = at >= 0 ? layout.getLineForOffset(Math.min(at, logContent.length() - 1)) : -1;
            float a = (line >= 0 && line < count) ? alphas[line] : 1f;
            img.setAlpha(Math.round(a * 255f));
        }
        if (target != null) logText.invalidate();
        else logText.setText(logContent);
    }

    /* colour of a range without counting the fade spans (question grey, otherwise white) */
    private int baseColorAt(int start, int end) {
        android.text.style.ForegroundColorSpan[] spans =
                logContent.getSpans(start, end, android.text.style.ForegroundColorSpan.class);
        for (android.text.style.ForegroundColorSpan sp : spans) {
            if (sp instanceof FadeSpan) continue;
            /* a layout line ends with its newline, so the span of the text does not cover
               the whole line: any overlap counts (otherwise questions lost their yellow) */
            int s = logContent.getSpanStart(sp);
            int e = logContent.getSpanEnd(sp);
            if (s < end && e > start) return sp.getForegroundColor();
        }
        return Color.WHITE;
    }

    /* The chat log on screen is saved with the session (Sessions.Session.log) so a restored
       conversation looks the same: these helpers record every visible entry. While the log is
       being rebuilt from them (restoreChatLog) nothing is recorded. */
    private void logRecord(org.json.JSONObject entry) {
        if (restoringLog || entry == null) return;
        Sessions.logAdd(entry);
    }

    private static org.json.JSONObject logEntry(String type, String key, String value) {
        try {
            return new org.json.JSONObject().put("t", type).put(key, value == null ? "" : value);
        } catch (Exception e) {
            return null;
        }
    }

    private void refreshLogIfLive() {
        if (!restoringLog) refreshLog();
    }

    private void appendLog(String line) {
        logRecord(logEntry("line", "s", line));
        logContent.append(line).append('\n');
        refreshLogIfLive();
    }

    /* while a file of the phone is being cast its waveform is drawn above the input row; the
       peaks are decoded off the UI thread and the playhead follows the Chromecast's position */
    private void pumpWaveform() {
        if (!waveformPumping) return;
        final android.content.Context app = getApplicationContext();
        final java.io.File file = CastController.castFileNow();
        if (file == null) {
            waveformPath = null;
            if (waveform.getVisibility() != View.GONE) {
                waveform.setVisibility(View.GONE);
                waveform.setPeaks(null);
            }
        } else if (!file.getAbsolutePath().equals(waveformPath)) {
            waveformPath = file.getAbsolutePath();
            new Thread(() -> {
                final float[] peaks = Waveform.peaks(file);
                runOnUiThread(() -> {
                    if (!waveformPumping || !file.getAbsolutePath().equals(waveformPath)) return;
                    waveform.setPeaks(peaks);
                    waveform.setProgress(0f);
                    waveform.setVisibility(peaks == null ? View.GONE : View.VISIBLE);
                    startWaveformPoller(app);
                });
            }, "mongoia-waveform").start();
        }
        uiHandler.postDelayed(this::pumpWaveform, 1000);
    }

    private void startWaveformPoller(android.content.Context app) {
        if (waveformThread != null && waveformThread.isAlive()) return;
        waveformThread = new Thread(() -> {
            while (waveformPath != null) {
                final long[] progress = CastController.progress(app);
                if (progress != null && progress[1] > 0) {
                    runOnUiThread(() -> {
                        if (waveformPath != null) {
                            waveform.setProgress(progress[0] / (float) progress[1]);
                        }
                    });
                }
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "mongoia-waveform-progress");
        waveformThread.setDaemon(true);
        waveformThread.start();
    }

    /* one very small white line per tool call, in words a non-technical user understands
       (ToolChat); search_tool and internal lookups are not shown */
    private void appendToolCall(String name, String arguments) {
        String line = ToolChat.describe(this, name, arguments);
        if (line == null || line.isEmpty()) return;
        try {
            logRecord(new org.json.JSONObject().put("t", "tool")
                    .put("n", name == null ? "" : name)
                    .put("a", arguments == null ? "" : arguments));
        } catch (Exception ignored) {}
        appendSmallLine(line, 0);
        refreshLogIfLive();
    }

    /* the tool-call and prompt lines are printed at 55 % of the chat size; SmallLineSpan trims
       their line box to the small text, or a one-line entry would take most of a full line */
    private static final float SMALL_LINE_TEXT = 0.55f;

    private void appendSmallLine(String line, int color) {
        int start = logContent.length();
        logContent.append(line).append('\n');
        int end = logContent.length();
        logContent.setSpan(new android.text.style.RelativeSizeSpan(SMALL_LINE_TEXT),
                start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        logContent.setSpan(new SmallLineSpan(Math.round(dp(4) * 0.85f)),
                start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (color != 0) {
            logContent.setSpan(new android.text.style.ForegroundColorSpan(color),
                    start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    /*
     * One very small blue-grey line every time the system prompt changes: the layers it is made
     * of, its size and a short fingerprint, so the chat tells which prompt the model is running.
     * It is saved with the session like the tool lines.
     */
    private String promptLine(DeepSeekClient.PromptInfo info) {
        StringBuilder layers = new StringBuilder(getString(info.agentEnabled
                ? R.string.prompt_layer_main : R.string.prompt_layer_chat_only));
        layers.append(" + ").append(getString(R.string.prompt_layer_android, info.androidVersion));
        if (info.appPackage != null && !info.appPackage.isEmpty()) {
            layers.append(" + ").append(info.appLabel != null ? info.appLabel : info.appPackage)
                    .append(" (").append(info.appPackage).append(')');
        }
        if (!info.language.isEmpty()) layers.append(" + ").append(info.language);
        String size = String.format(java.util.Locale.US, "%.1f kB", info.chars / 1024f);
        return getString(R.string.prompt_log_line, layers.toString(), size, info.fingerprint);
    }

    private void appendPromptLine(String line, String fingerprint, boolean record) {
        if (line == null || line.isEmpty()) return;
        if (record) {
            try {
                logRecord(new org.json.JSONObject().put("t", "prompt").put("s", line)
                        .put("h", fingerprint == null ? "" : fingerprint));
            } catch (Exception ignored) {}
        }
        appendSmallLine(line, Color.parseColor("#8FA9C4"));
        refreshLogIfLive();
    }

    /* question in grey, answer in white with rendered Markdown */
    private void appendQuestion(String q) {
        logRecord(logEntry("q", "s", q));
        logContent.append('\n');
        int start = logContent.length();
        logContent.append(q);
        logContent.setSpan(new android.text.style.ForegroundColorSpan(Color.parseColor("#FFD54F")),
                start, logContent.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        logContent.append('\n');
        refreshLogIfLive();
    }

    /* The chat of the resumed session (restart / update): the saved chat log is replayed entry
       by entry (questions, answers, tool lines, file cards, images, formulas) so the
       conversation looks exactly as it was; sessions saved by older versions have no log and
       are rebuilt from their messages. */
    private void restoreChatLog(Sessions.Session s) {
        logContent.clear();
        if (s == null) return;
        restoringLog = true;
        try {
            List<JSONObject> entries = new ArrayList<>();
            if (s.log != null) {
                for (int i = 0; i < s.log.length(); i++) {
                    JSONObject e = s.log.optJSONObject(i);
                    if (e != null) entries.add(e);
                }
            }
            if (!entries.isEmpty()) {
                for (JSONObject e : entries) {
                    switch (e.optString("t", "")) {
                        case "q":
                            appendQuestion(e.optString("s", ""));
                            break;
                        case "a": {
                            String md = e.optString("s", "");
                            if (!md.isEmpty()) {
                                logContent.append(Markdown.render(md));
                                logContent.append('\n');
                            }
                            break;
                        }
                        case "line":
                            appendLog(e.optString("s", ""));
                            break;
                        case "tool":
                            appendToolCall(e.optString("n", ""), e.optString("a", ""));
                            break;
                        case "prompt":
                            appendPromptLine(e.optString("s", ""), e.optString("h", ""), false);
                            break;
                        case "file":
                            appendFileCard(e.optString("n", ""), e.optString("m", ""),
                                    e.optString("u", ""));
                            break;
                        case "img":
                            restoreImageEntry(e);
                            break;
                        case "formula":
                            showFormula(e.optString("s", ""));
                            break;
                        default:
                            break;
                    }
                }
            } else {
                restoreChatLogFromMessages(s);
            }
        } finally {
            restoringLog = false;
        }
        if (logContent.length() == 0) return;
        refreshLog();
    }

    /* a thumbnail of the saved log: its file is in cacheDir/shown (pruned old ones may be gone;
       the caption is kept as a line then) */
    private void restoreImageEntry(JSONObject e) {
        try {
            String file = e.optString("f", "");
            String caption = e.optString("c", "");
            if (file.isEmpty()) return;
            java.io.File f = new java.io.File(SharedImageProvider.dir(this), file);
            if (!f.isFile()) {
                if (!caption.trim().isEmpty()) appendLog(caption.trim());
                return;
            }
            byte[] data;
            try (java.io.FileInputStream fis = new java.io.FileInputStream(f)) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
                data = bos.toByteArray();
            }
            android.graphics.Bitmap thumb = thumbnailBitmap(data);
            if (thumb == null) return;
            drawImageThumb(thumb, SharedImageProvider.uriFor(f), caption);
        } catch (Exception ignored) {}
    }

    /* sessions saved before the chat log existed: only the questions and answers on disk */
    private void restoreChatLogFromMessages(Sessions.Session s) {
        for (int i = 0; i < s.messages.length(); i++) {
            org.json.JSONObject m = s.messages.optJSONObject(i);
            if (m == null) continue;
            String role = m.optString("role", "");
            if (!"user".equals(role) && !"assistant".equals(role)) continue;
            String content = m.optString("content", "");
            if ("user".equals(role)) content = Sessions.stripMeta(content);
            content = content.trim();
            if (content.isEmpty()) continue;
            if ("user".equals(role)) {
                logContent.append('\n');
                int start = logContent.length();
                logContent.append(content);
                logContent.setSpan(new android.text.style.ForegroundColorSpan(
                        Color.parseColor("#FFD54F")), start, logContent.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                logContent.append('\n');
            } else {
                logContent.append(Markdown.render(content));
                logContent.append('\n');
            }
        }
    }

    /* streaming answer: replaces the trailing part with the rendered Markdown, at most every
       STREAM_RENDER_MS (the partial updates arrive many times per second and each one used to
       re-render the whole answer and re-set the whole log) */
    private void renderStreamAnswer(String md) {
        /* the same text can arrive twice (throttled partial + final flush) */
        if (md == null || md.equals(lastStreamMd)) return;
        lastStreamMd = md;
        long wait = STREAM_RENDER_MS - (android.os.SystemClock.uptimeMillis() - lastStreamRenderAt);
        if (wait <= 0) {
            streamRenderNow(md);
            return;
        }
        pendingStreamMd = md;
        if (!streamRenderScheduled) {
            streamRenderScheduled = true;
            logText.postDelayed(streamRenderFlush, wait);
        }
    }

    private final Runnable streamRenderFlush = () -> {
        streamRenderScheduled = false;
        String md = pendingStreamMd;
        pendingStreamMd = null;
        if (md != null) streamRenderNow(md);
    };

    private void streamRenderNow(String md) {
        if (md.equals(lastRenderedMd)) return;
        lastRenderedMd = md;
        lastStreamRenderAt = android.os.SystemClock.uptimeMillis();
        if (streamStart < 0) streamStart = logContent.length();
        if (streamStart > logContent.length()) streamStart = logContent.length();
        logContent.delete(streamStart, logContent.length());
        logContent.append(Markdown.render(md));
        refreshLog();
    }

    /* drops a partial render still waiting for its moment and forgets the streamed text */
    private void resetStreamRender() {
        if (streamRenderScheduled) {
            logText.removeCallbacks(streamRenderFlush);
            streamRenderScheduled = false;
        }
        pendingStreamMd = null;
        lastRenderedMd = null;
    }

    private void clearStreamAnswer() {
        resetStreamRender();
        lastStreamMd = null;
        if (streamStart < 0) return;
        if (streamStart > logContent.length()) streamStart = logContent.length();
        logContent.delete(streamStart, logContent.length());
        streamStart = -1;
        refreshLog();
    }

    private void endStreamAnswer(String md) {
        resetStreamRender();
        lastStreamMd = null;
        if (streamStart < 0) streamStart = logContent.length();
        if (streamStart > logContent.length()) streamStart = logContent.length();
        logContent.delete(streamStart, logContent.length());
        logContent.append(Markdown.render(md));
        logContent.append('\n');
        streamStart = -1;
        if (md != null && !md.isEmpty()) {
            logRecord(logEntry("a", "s", md));
            /* the turn was committed before the answer came to the screen: save the chat log
               with the answer too */
            Sessions.saveActive(this);
        }
        refreshLog();
    }

    private void send() {
        send(false);
    }

    private void send(boolean fromVoice) {
        String typed = input.getText().toString().trim();
        boolean hasFiles = !pendingAttachments.isEmpty();
        if (typed.isEmpty() && !hasFiles) return;
        input.setText("");
        /* the attached files travel in the hidden meta line of the user message, never in the
           visible question: the chat shows only what the user typed (or "Attached file") */
        String attached = "";
        if (hasFiles) {
            StringBuilder sb = new StringBuilder();
            for (String[] a : pendingAttachments) {
                if (sb.length() > 0) sb.append("; ");
                sb.append(a[0]).append(" (").append(a[2]).append(", path: ").append(a[1]).append(")");
            }
            attached = sb.toString();
            pendingAttachments.clear();
        }
        ask(typed, typed.isEmpty() ? getString(R.string.attached_file) : typed, attached, fromVoice);
    }

    /* sends a question to the model: `q` is what the model receives, `shown` what the chat
       prints and `attached` the files attached to it ("name (mime, path: ...); ...") */
    private void ask(final String q, String shown, String attached, boolean fromVoice) {
        appendQuestion(shown);

        /* a new question is asked: its answer is spoken again (the user's talk-to-mute only
           silenced the previous one) */
        speechSuppressed = false;
        resetSpeech();
        setThinkingGL(1f);
        /* starts the read on a background thread; the chat thread waits for it (bounded)
           when it builds the reminder of this message */
        fetchLocation();
        final int gen = ++requestGen;
        /* the send arrow becomes the red stop square while the answer comes */
        requestActive = true;
        setStopIcon(true);
        DeepSeekClient.ask(this, q, fromVoice, this::locationForQuestion, attached,
                new DeepSeekClient.Callback() {
            @Override
            public void onPartial(String text) {
                runOnUiThread(() -> {
                    if (gen != requestGen) return;
                    if (text == null || text.isEmpty()) {
                        clearStreamAnswer();
                        resetSpeech();
                    } else {
                        renderStreamAnswer(text);
                        feedSpeech(text);
                    }
                });
            }

            @Override
            public void onResult(String text) {
                runOnUiThread(() -> {
                    if (gen != requestGen) return;
                    requestActive = false;
                    setStopIcon(false);
                    setThinkingGL(0f);
                    endStreamAnswer(text);
                    feedSpeech(text);
                    drainSpeech(true);
                });
            }

            @Override
            public void onPrompt(DeepSeekClient.PromptInfo info) {
                runOnUiThread(() -> {
                    if (gen != requestGen) return;
                    appendPromptLine(promptLine(info), info.fingerprint, true);
                });
            }

            @Override
            public void onToolCall(String name, String arguments) {
                runOnUiThread(() -> {
                    if (gen != requestGen) return;
                    appendToolCall(name, arguments);
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    if (gen != requestGen) return;
                    requestActive = false;
                    setStopIcon(false);
                    setThinkingGL(0f);
                    clearStreamAnswer();
                    resetSpeech();
                    appendLog(getString(R.string.error_prefix) + message);
                    Sessions.saveActive(MainActivity.this);
                });
            }
        });
    }

    /* the send button: blue arrow when idle, red square while an answer is in flight */
    private void setStopIcon(boolean stop) {
        if (sendBtn == null) return;
        if (stop) {
            sendBtn.setImageResource(R.drawable.ic_stop);
            sendBtn.setColorFilter(Color.parseColor("#EF5350"));
            sendBtn.setContentDescription(getString(R.string.stop_answer));
        } else {
            sendBtn.setImageResource(android.R.drawable.ic_menu_send);
            sendBtn.setColorFilter(Color.parseColor("#7FB3FF"));
            sendBtn.setContentDescription(getString(R.string.send));
        }
    }

    /* The stop button: closes the answer in flight. The stream is cut (DeepSeekClient.cancel),
       the callbacks of this request are dropped by bumping requestGen, the voice stops and
       what had already been streamed stays on screen. */
    private void stopResponse() {
        if (!requestActive) return;
        requestActive = false;
        requestGen++;
        DeepSeekClient.cancel();
        setThinkingGL(0f);
        resetSpeech();
        String partial = pendingStreamMd != null ? pendingStreamMd : lastRenderedMd;
        if (pendingStreamMd != null) {
            streamRenderNow(pendingStreamMd);
        }
        resetStreamRender();
        lastStreamMd = null;
        streamStart = -1;
        if (partial != null && !partial.trim().isEmpty()) {
            logRecord(logEntry("a", "s", partial));
            Sessions.saveActive(this);
        }
        refreshLog();
        setStopIcon(false);
    }

    /* -------------------------- TTS en streaming -------------------------- */

    /* Stops the previous voice and clears the pending sentence state */
    private void resetSpeech() {
        speechPending.setLength(0);
        speechProcessed = 0;
        speechQueue.set(0);
        audioScope.stop();
        setSpeakingGL(0f);
        if (ttsReady) tts.stop();
    }

    /* The user touches to talk: TTS stops now and the remaining sentences of the answer are
       not spoken (suppressed until the next question). */
    private void silenceSpeechForUser() {
        speechSuppressed = true;
        resetSpeech();
    }

    /* the waveform reacts while the assistant talks */
    private void setSpeakingGL(final float level) {
        if (surface != null) surface.queueEvent(() -> GLRenderer.setSpeaking(level));
    }

    /* the palette drifts while the model is thinking */
    private void setThinkingGL(final float level) {
        if (surface != null) surface.queueEvent(() -> GLRenderer.setThinking(level));
    }

    private void speechFinished() {
        if (speechQueue.decrementAndGet() > 0) return;
        speechQueue.set(0);
        audioScope.stop();
        setSpeakingGL(0f);
    }

    /* Accumulates the new (Markdown) text and synthesizes the complete sentences */
    private void feedSpeech(String fullMarkdown) {
        if (speechSuppressed) return;
        if (fullMarkdown == null || fullMarkdown.length() <= speechProcessed) return;
        speechPending.append(fullMarkdown.substring(speechProcessed));
        speechProcessed = fullMarkdown.length();
        drainSpeech(false);
    }

    private void drainSpeech(boolean flush) {
        if (speechSuppressed) {
            speechPending.setLength(0);
            return;
        }
        while (speechPending.length() > 0) {
            int cut = sentenceEnd(speechPending, flush);
            if (cut <= 0) break;
            String chunk = speechPending.substring(0, cut);
            speechPending.delete(0, cut);
            String plain = Markdown.toPlainText(chunk).trim();
            if (!plain.isEmpty()) speakSentence(plain);
        }
    }

    private void speakSentence(String plain) {
        if (speechSuppressed || plain.isEmpty() || !ttsReady) return;
        android.util.Log.i("MongoIA", "TTS: " + plain.length() + " chars");
        speechQueue.incrementAndGet();
        audioScope.start();
        setSpeakingGL(1f);
        /* QUEUE_ADD: sentences are played one after another, never overlapping */
        tts.speak(plain, TextToSpeech.QUEUE_ADD, null, "resp" + (utteranceSeq++));
    }

    /*
     * Returns the index where the first complete sentence of the buffer ends (including
     * Markdown closing markers), or -1 if there is no complete sentence yet.
     */
    private static int sentenceEnd(CharSequence buf, boolean flush) {
        int n = buf.length();
        if (n == 0) return -1;
        for (int i = 0; i < n; i++) {
            char c = buf.charAt(i);
            if (c == '\n') return i + 1;
            if (c == '.' || c == '!' || c == '?' || c == '…') {
                int j = i + 1;
                while (j < n && isClosingMark(buf.charAt(j))) j++;
                if (j >= n) {
                    if (!flush) return -1;
                    if (c == '.' && isNumberDot(buf, i)) continue;
                    return n;
                }
                if (!Character.isWhitespace(buf.charAt(j))) continue;
                if (c == '.' && isNumberDot(buf, i)) continue;
                return j;
            }
        }
        return flush ? n : -1;
    }

    private static boolean isClosingMark(char c) {
        return c == '*' || c == '_' || c == '~' || c == '`' || c == ')' || c == '"'
                || c == '\'' || c == '»' || c == '”' || c == '’';
    }

    /* true if the dot belongs to a list number "1. ..." at the start of a line */
    private static boolean isNumberDot(CharSequence buf, int dot) {
        int lineStart = dot;
        while (lineStart > 0 && buf.charAt(lineStart - 1) != '\n') lineStart--;
        int k = lineStart;
        while (k < dot && Character.isWhitespace(buf.charAt(k))) k++;
        if (k >= dot) return false;
        for (int t = k; t < dot; t++) {
            if (!Character.isDigit(buf.charAt(t))) return false;
        }
        return true;
    }

    /* ------------------------------ STT ----------------------------- */

    private void startRecording() {
        /* the user touches to talk: the assistant's voice stops at once and does not go on */
        silenceSpeechForUser();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        if (listening) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            logSttState("unavailable");
            startVoiceInputActivity();
            return;
        }
        /* created once and kept: creating it per press cold-starts the recognition service */
        if (recognizer == null) {
            android.content.ComponentName alternative = alternativeRecognizer();
            recognizer = alternative == null
                    ? SpeechRecognizer.createSpeechRecognizer(this)
                    : SpeechRecognizer.createSpeechRecognizer(this, alternative);
            if (alternative != null) {
                android.util.Log.i("MongoIA", "stt recognizer: " + alternative.flattenToShortString()
                        + " (the system default is MongoIA's own, which cannot recognize)");
            }
        }

        recognizer.setRecognitionListener(new android.speech.RecognitionListener() {
            @Override public void onReadyForSpeech(android.os.Bundle params) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {
                float lv = Math.min(1f, Math.max(0f, (rmsdB + 2f) / 12f));
                surface.queueEvent(() -> GLRenderer.setRecording(lv));
            }
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}
            private boolean gotResults = false;

            @Override public void onError(int error) {
                /* if we already got the final text or the gesture was cancelled, ignore the late error */
                if (gotResults || !listening) return;
                android.util.Log.i("MongoIA", "stt error: " + errorName(error) + " (" + error + ")");
                appendLog(noHeardMsg() + " (" + errorName(error) + ")");
                /* a dead binder or a busy service is not reusable: rebuild it for the next press */
                if (error == SpeechRecognizer.ERROR_CLIENT
                        || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                        || error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED) {
                    destroyRecognizer();
                } else {
                    endListening();
                }
            }
            @Override public void onResults(android.os.Bundle results) {
                gotResults = true;
                ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                String text = (list != null && !list.isEmpty()) ? list.get(0) : "";
                endListening();
                if (text.isEmpty()) {
                    appendLog(noHeardMsg());
                    return;
                }
                /* text the user typed (before or while the mic was open) is never overwritten */
                if (mergeWithTypedText(text)) return;
                input.setText(text);
                send(true);
            }
            @Override public void onPartialResults(android.os.Bundle partial) {
                /* we only show partial results, never speak them */
            }
            @Override public void onEvent(int eventType, android.os.Bundle params) {}
        });

        android.content.Intent intent = new android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        String lang = new SharedPreferencesHelper(this).getString("lang", "ca-ES");
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang);
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);

        listening = true;
        logSttState("start lang=" + lang);
        /* the lines come alive so the user knows they can speak */
        if (surface != null) surface.queueEvent(() -> GLRenderer.setListening(true));
        try {
            recognizer.startListening(intent);
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "stt startListening failed: " + e);
            appendLog(noHeardMsg() + " (" + e.getClass().getSimpleName() + ")");
            endListening();
        }
    }

    private void stopRecording() {
        if (listening) recognizer.stopListening();
    }

    /* Adds the dictation after the text that is already in the box and returns true when there
       was some: what the user typed (before or while the mic was open) is never overwritten,
       and the message is left for the user to send. */
    private boolean mergeWithTypedText(String dictation) {
        String typed = input.getText().toString().trim();
        if (typed.isEmpty()) return false;
        String merged = typed + " " + dictation;
        input.setText(merged);
        input.setSelection(merged.length());
        return true;
    }

    private void endListening() {
        listening = false;
        if (surface != null) {
            surface.queueEvent(() -> {
                GLRenderer.setListening(false);
                GLRenderer.setRecording(0f);
            });
        }
    }

    private void destroyRecognizer() {
        if (recognizer != null) {
            try { recognizer.destroy(); } catch (Exception ignored) {}
            recognizer = null;
        }
        endListening();
    }

    /*
     * The system recognizer may be MongoIA's own MongoRecognitionService: becoming the digital
     * assistant writes it into Settings.Secure.VOICE_RECOGNITION_SERVICE and SpeechRecognizer
     * then answers ERROR_INSUFFICIENT_PERMISSIONS on every press (seen on the Mi A3, Android 11).
     * In that case the installed real recognizer is bound explicitly.
     */
    private android.content.ComponentName alternativeRecognizer() {
        String current = android.provider.Settings.Secure.getString(
                getContentResolver(), "voice_recognition_service");
        if (current == null || !current.startsWith(getPackageName() + "/")) return null;
        java.util.List<android.content.pm.ResolveInfo> services = getPackageManager()
                .queryIntentServices(new android.content.Intent(
                        android.speech.RecognitionService.SERVICE_INTERFACE), 0);
        java.util.List<String> installed = new java.util.ArrayList<>();
        for (android.content.pm.ResolveInfo ri : services) {
            if (ri.serviceInfo == null || !ri.serviceInfo.enabled) continue;
            installed.add(new android.content.ComponentName(ri.serviceInfo.packageName,
                    ri.serviceInfo.name).flattenToString());
        }
        String pick = MongoRecognitionService.pickRecognizer(current, installed, getPackageName());
        return pick == null ? null : android.content.ComponentName.unflattenFromString(pick);
    }

    /* Which speech recognition service the system uses (readable with `adb logcat -s MongoIA`) */
    private void logSttState(String state) {
        android.util.Log.i("MongoIA", "stt " + state + ": available="
                + SpeechRecognizer.isRecognitionAvailable(this)
                + " service=" + android.provider.Settings.Secure.getString(
                        getContentResolver(), "voice_recognition_service"));
    }

    /*
     * No recognizer bound to the app (isRecognitionAvailable() is false): fall back to the
     * system voice input dialog. It is the same voice service, but opened by our gesture
     * instead of the keyboard's microphone.
     */
    private void startVoiceInputActivity() {
        String lang = new SharedPreferencesHelper(this).getString("lang", "ca-ES");
        android.content.Intent intent = new android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        try {
            startActivityForResult(intent, REQ_SPEECH);
        } catch (android.content.ActivityNotFoundException e) {
            android.util.Log.i("MongoIA", "stt no voice input activity: " + e);
            appendLog(getString(R.string.speech_not_available));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_FILE || requestCode == REQ_PICK_PHOTO) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
            attachPickedUri(data.getData(), null);
            return;
        }
        if (requestCode != REQ_SPEECH) return;
        if (resultCode != RESULT_OK || data == null) return; /* cancelled */
        ArrayList<String> list = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        String text = (list != null && !list.isEmpty()) ? list.get(0) : "";
        if (text.isEmpty()) {
            appendLog(noHeardMsg());
            return;
        }
        if (mergeWithTypedText(text)) return;
        input.setText(text);
        send(true);
    }

    /*
     * The log fills the whole screen, so the hold-to-record gesture is done on the log
     * (and also on the 3D drawing): holding for 350 ms starts recording; a real drag of the
     * finger cancels recording (and lets the log scroll).
     * With consume=false the events keep flowing to the ScrollView so it can scroll.
     *
     * The ScrollView of the log must not steal the gesture while the finger is held: its own
     * touch slop (~1 mm) intercepted the touch and sent the child an ACTION_CANCEL, so a finger
     * resting on the glass for a second cancelled the recording for drifting a couple of
     * millimetres. The parent intercept is disallowed from the touch down and given back as
     * soon as the finger moves past its threshold: from there the drag is a scroll again.
     */
    private View.OnTouchListener holdToRecordListener(final boolean consume) {
        /* a generous slop: a finger resting on the glass jitters, and we must not cancel
           the recording (or the long press) for that */
        final int slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop() * 3;
        /* once recording, an even wider margin: a finger held on the screen drifts, and the
           recording must not die half way for a few pixels (64 dp ~ 1 cm) */
        final int recordSlop = dp(64);
        final boolean[] scrolling = {false};
        final boolean[] recording = {false};
        final float[] down = new float[2];
        return (v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = ev.getX();
                    down[1] = ev.getY();
                    scrolling[0] = false;
                    recording[0] = false;
                    cancelPendingRecord();
                    lockParentIntercept(v, true);
                    pendingRecord = () -> {
                        recording[0] = true;
                        startRecording();
                    };
                    uiHandler.postDelayed(pendingRecord, 350);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!scrolling[0]) {
                        int limit = recording[0] ? recordSlop : slop;
                        if (Math.abs(ev.getX() - down[0]) > limit
                                || Math.abs(ev.getY() - down[1]) > limit) {
                            scrolling[0] = true;
                            cancelPendingRecord();
                            /* a real drag: the ScrollView of the log takes the gesture back */
                            lockParentIntercept(v, false);
                            if (recording[0]) {
                                recording[0] = false;
                                cancelRecording();
                            }
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    cancelPendingRecord();
                    lockParentIntercept(v, false);
                    if (!scrolling[0] && recording[0]) {
                        recording[0] = false;
                        stopRecording();
                        /* consume the UP so the long-press does not trigger links/text */
                        if (!consume) return true;
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    cancelPendingRecord();
                    lockParentIntercept(v, false);
                    if (recording[0]) {
                        recording[0] = false;
                        cancelRecording();
                    }
                    break;
            }
            return consume;
        };
    }

    /* Keeps the parents (the log's ScrollView) from intercepting the gesture: while locked
       they do not steal the touch and do not send ACTION_CANCEL to the view we listen on */
    private void lockParentIntercept(View v, boolean locked) {
        if (v == null) return;
        try {
            android.view.ViewParent p = v.getParent();
            if (p != null) p.requestDisallowInterceptTouchEvent(locked);
        } catch (Exception ignored) {}
    }

    private void cancelPendingRecord() {
        if (pendingRecord != null) {
            uiHandler.removeCallbacks(pendingRecord);
            pendingRecord = null;
        }
    }

    private void cancelRecording() {
        if (!listening) return;
        android.util.Log.i("MongoIA", "stt cancelled");
        try { recognizer.cancel(); } catch (Exception ignored) {}
        endListening();
    }

    private String noHeardMsg() {
        return getString(R.string.no_heard);
    }

    private static String errorName(int e) {
        switch (e) {
            case SpeechRecognizer.ERROR_AUDIO: return "audio";
            case SpeechRecognizer.ERROR_CLIENT: return "client";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "permissions";
            case SpeechRecognizer.ERROR_NETWORK: return "network";
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "network timeout";
            case SpeechRecognizer.ERROR_NO_MATCH: return "no match";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "busy";
            case SpeechRecognizer.ERROR_SERVER: return "server";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "no speech detected";
            case SpeechRecognizer.ERROR_TOO_MANY_REQUESTS: return "too many requests";
            case SpeechRecognizer.ERROR_SERVER_DISCONNECTED: return "server disconnected";
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED: return "language not supported";
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE: return "language unavailable";
            default: return "unknown (" + e + ")";
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_LOC) {
            if (granted) fetchLocation();
            return;
        }
        if (requestCode == REQ_AUDIO) {
            /* The dialog pauses the activity and drops the touch gesture, but the user did ask
               to talk (holding the screen or invoking the assistant): once granted the recording
               starts, and the recognizer ends it on silence (as when the assistant opens). */
            if (granted) {
                startRecording();
            } else {
                appendLog(getString(R.string.mic_permission_denied));
            }
            return;
        }
        /* REQ_IMAGES: if denied, analyze_image already reports it when called */
    }

    /**
     * Called from the tools: send MongoIA to the background (like pressing Home) so the user
     * can keep using the phone, or close it. The conversation is kept either way.
     */
    public static void selfTaskAction(final boolean close) {
        java.lang.ref.WeakReference<MainActivity> ref = current;
        final MainActivity a = ref != null ? ref.get() : null;
        if (a == null) return;
        a.runOnUiThread(() -> {
            try {
                if (close) a.finishAndRemoveTask();
                else a.moveTaskToBack(true);
            } catch (Exception e) {
                android.util.Log.i("MongoIA", "selfTaskAction failed: " + e);
            }
        });
    }

    /**
     * Called from the tools (delete_session): clears the chat on screen when the conversation
     * that was deleted is the one being shown. The request in flight is not cancelled, so the
     * answer that confirms the deletion still appears in the (now empty) log.
     */
    public static void selfClearLog() {
        java.lang.ref.WeakReference<MainActivity> ref = current;
        final MainActivity a = ref != null ? ref.get() : null;
        if (a == null) return;
        a.runOnUiThread(() -> {
            a.logContent.clear();
            a.resetStreamRender();
            a.streamStart = -1;
            a.lastStreamMd = null;
            a.refreshLog();
        });
    }

    /**
     * Called from the tools (app_foreground): opens the chat panel (log + input row) when the
     * assistant comes back to its own screen to explain a task done in another app.
     */
    public static void selfShowChat() {
        java.lang.ref.WeakReference<MainActivity> ref = current;
        final MainActivity a = ref != null ? ref.get() : null;
        if (a == null) return;
        a.runOnUiThread(() -> a.setChatVisible(true));
    }

    @Override
    protected void onDestroy() {
        if (current != null && current.get() == this) current = null;
        requestGen++;
        cancelPendingRecord();
        audioScope.stop();
        destroyRecognizer();
        PhoneTools.setImageListener(null);
        PhoneTools.setQuestionListener(null);
        PhoneTools.setFormulaListener(null);
        PhoneTools.setFileShareListener(null);
        PhoneTools.setTodoListener(null);
        cancelQuestion();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        waveformPumping = true;
        pumpWaveform();
        super.onResume();
        surface.onResume();
    }

    /*
     * Swipes on the window: in the top half (above the waveform) a swipe down shows the
     * settings button and a swipe up hides it; in the bottom half a swipe up shows the chat
     * (log + input bar) and a swipe down hides it.
     * Only a quick, decided movement is a swipe: a slow drag (or one that scrolled the log)
     * is for moving through the chat history.
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                swipeStartX = ev.getX();
                swipeStartY = ev.getY();
                swipeStartTime = ev.getEventTime();
                swipeStartScroll = logScroll != null ? logScroll.getScrollY() : 0;
                break;
            case MotionEvent.ACTION_UP:
                handleSwipe(ev.getX() - swipeStartX, ev.getY() - swipeStartY, swipeStartY,
                        ev.getEventTime() - swipeStartTime, swipeStartScroll);
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    private void handleSwipe(float dx, float dy, float startY, long durationMs, int startScroll) {
        if (overlay != null) return;
        /* while recording (finger held for the microphone) the chat must stay on screen */
        if (listening) return;
        int h = getWindow().getDecorView().getHeight();
        if (h <= 0) return;
        if (Math.abs(dy) < dp(70) || Math.abs(dy) <= Math.abs(dx)) return;
        float pxPerSecond = Math.abs(dy) * 1000f / Math.max(1L, durationMs);
        if (pxPerSecond < dp(SWIPE_MIN_DP_PER_SECOND)) return;
        /* the log moved: the user was scrolling the history, not swiping the panel */
        if (logScroll != null && logScroll.getScrollY() != startScroll) return;
        boolean down = dy > 0;
        boolean upper = startY < h * 0.5f;
        if (upper) {
            setSettingsVisible(down);
        } else {
            setChatVisible(!down);
        }
    }

    private void setSettingsVisible(boolean visible) {
        if (settingsButton == null) return;
        if (visible == (settingsButton.getVisibility() == View.VISIBLE)) return;
        android.util.Log.i("MongoIA", "settings button " + (visible ? "shown" : "hidden"));
        settingsButton.animate().cancel();
        if (visible) {
            settingsButton.setAlpha(0f);
            settingsButton.setVisibility(View.VISIBLE);
            settingsButton.animate().alpha(1f).setDuration(160).start();
        } else {
            settingsButton.animate().alpha(0f).setDuration(160)
                    .withEndAction(() -> settingsButton.setVisibility(View.INVISIBLE)).start();
        }
    }

    private void hideVersionLabel() {
        View v = versionLabel;
        if (v == null || v.getVisibility() != View.VISIBLE) return;
        v.animate().cancel();
        v.animate().alpha(0f).setDuration(300)
                .withEndAction(() -> v.setVisibility(View.GONE)).start();
        versionLabel = null;
    }

    private void setChatVisible(boolean visible) {
        if (chatPanel == null || inputBar == null) return;
        boolean shown = chatPanel.getVisibility() == View.VISIBLE;
        if (visible == shown) return;
        android.util.Log.i("MongoIA", "chat panel " + (visible ? "shown" : "hidden"));
        if (visible) hideVersionLabel();
        if (!visible) {
            /* hide the keyboard too */
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(logText.getWindowToken(), 0);
            input.clearFocus();
        }
        if (!visible) dismissAttachPopup();
        for (View v : new View[]{chatPanel, inputBar, todoPanel}) {
            if (v == null) continue;
            if (v == todoPanel && todoPanel.getChildCount() == 0) {
                v.setVisibility(View.GONE);
                continue;
            }
            v.animate().cancel();
            if (visible) {
                v.setAlpha(0f);
                v.setVisibility(View.VISIBLE);
                v.animate().alpha(1f).setDuration(180).start();
            } else {
                v.animate().alpha(0f).setDuration(180)
                        .withEndAction(() -> v.setVisibility(View.GONE)).start();
            }
        }
        if (visible) {
            applyTextFade();
            updateScrollBar();
            scrollLogToBottom();
        } else if (surface != null) {
            /* no scroll indicator while the chat is hidden */
            surface.queueEvent(() -> GLRenderer.setScroll(0f, 1f));
        }
    }

    /* Pending task list (set_todo_list / update_todo_list): a small panel above the input bar */
    private void showTodoList(String[] tasks, boolean[] done) {
        if (todoPanel == null) return;
        boolean empty = tasks == null || tasks.length == 0;
        todoTasks = empty ? new String[0] : tasks;
        todoDone = empty ? new boolean[0] : done;
        /* a new list starts expanded; while it exists the user's hide/show choice is kept */
        if (empty) todoCollapsed = false;
        renderTodoPanel();
    }

    /* the panel is a card with its header (title, counter, hide/show button) and, unless it is
       collapsed to that single line, one line per task */
    private void renderTodoPanel() {
        todoPanel.removeAllViews();
        int n = todoTasks.length;
        if (n == 0) {
            todoPanel.setVisibility(View.GONE);
            return;
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Color.parseColor("#1E1E1E"));
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), Color.parseColor("#444444"));
        card.setBackground(bg);
        card.setPadding(dp(14), dp(6), dp(14), dp(6));

        int finished = 0;
        for (int i = 0; i < n; i++) {
            if (todoDone != null && i < todoDone.length && todoDone[i]) finished++;
        }
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(getString(R.string.todo_title));
        title.setTextColor(Color.parseColor("#AAAAAA"));
        title.setTextSize(12);
        head.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView count = new TextView(this);
        count.setText(finished + "/" + n);
        count.setTextColor(Color.parseColor("#AAAAAA"));
        count.setTextSize(12);
        head.addView(count);
        /* open eye = the list is shown, closed eye = collapsed to this header line */
        ImageButton toggle = new ImageButton(this);
        toggle.setImageResource(todoCollapsed
                ? R.drawable.ic_eye_closed : R.drawable.ic_eye_open);
        toggle.setContentDescription(getString(todoCollapsed
                ? R.string.todo_show : R.string.todo_hide));
        toggle.setBackgroundColor(Color.TRANSPARENT);
        toggle.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        toggle.setColorFilter(Color.parseColor("#7FB3FF"));
        toggle.setPadding(dp(6), dp(6), dp(6), dp(6));
        toggle.setOnClickListener(v -> {
            todoCollapsed = !todoCollapsed;
            renderTodoPanel();
        });
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(dp(28), dp(28));
        toggleLp.setMargins(dp(8), 0, 0, 0);
        head.addView(toggle, toggleLp);
        card.addView(head);

        if (!todoCollapsed) {
            for (int i = 0; i < n; i++) {
                boolean isDone = todoDone != null && i < todoDone.length && todoDone[i];
                TextView t = new TextView(this);
                t.setText((isDone ? "\u2611 " : "\u2610 ") + todoTasks[i]);
                t.setTextSize(15);
                t.setTextColor(isDone ? Color.parseColor("#777777") : Color.WHITE);
                if (isDone) {
                    t.setPaintFlags(t.getPaintFlags()
                            | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
                }
                t.setPadding(0, dp(3), 0, dp(3));
                card.addView(t, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }
        todoPanel.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        todoPanel.setVisibility(chatPanel != null && chatPanel.getVisibility() == View.VISIBLE
                ? View.VISIBLE : View.GONE);
    }

    /*
     * Back = new conversation: the session is reset and the chat log is cleared.
     * onBackPressed() is deprecated since API 33 and the replacement (OnBackPressedDispatcher)
     * lives in AndroidX, which this app does not use; the manifest sets
     * android:enableOnBackInvokedCallback="false" so the platform keeps delivering Back here.
     */
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (overlay != null) {
            closeOverlay();
            return;
        }
        /* the assistant's own global "back" tool call is not the new-conversation gesture */
        if (!MongoAccessibilityService.isSelfBack()) startNewSession();
        /* when MongoIA is the default Home app there is nothing behind: stay on the new session */
        if (!isDefaultHome()) super.onBackPressed();
    }

    private void startNewSession() {
        android.util.Log.i("MongoIA", "new session");
        /* drop the answer of any request still in flight (it belongs to the old conversation) */
        requestGen++;
        DeepSeekClient.cancel();
        requestActive = false;
        setStopIcon(false);
        setThinkingGL(0f);
        DeepSeekClient.resetHistory(this);
        resetSpeech();
        cancelRecording();
        pendingAttachments.clear();
        logContent.clear();
        resetStreamRender();
        streamStart = -1;
        lastStreamMd = null;
        refreshLog();
    }

    private boolean isDefaultHome() {
        android.content.Intent home = new android.content.Intent(android.content.Intent.ACTION_MAIN)
                .addCategory(android.content.Intent.CATEGORY_HOME);
        android.content.pm.ResolveInfo ri = getPackageManager()
                .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null
                && getPackageName().equals(ri.activityInfo.packageName);
    }

    @Override
    protected void onPause() {
        waveformPumping = false;
        super.onPause();
        dismissAttachPopup();
        /* leaving the app drops the gesture: cancel instead of sending a half utterance */
        cancelPendingRecord();
        cancelRecording();
        surface.onPause();
    }
}
