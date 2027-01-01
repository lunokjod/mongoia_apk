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

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {

    /* the running activity, so the tools can send the app to the background or close it */
    private static java.lang.ref.WeakReference<MainActivity> current;

    private static final int REQ_AUDIO = 1001;
    private static final int REQ_LOC = 1002;
    private static final int REQ_IMAGES = 1003;
    private static final int REQ_SPEECH = 1004;
    private static final int REQ_ROLE = 1005;

    private GLSurfaceView surface;
    private FrameLayout rootView;
    private View overlay;          /* full screen settings / protected apps view */
    private View chatPanel;        /* log + answer */
    private View inputBar;         /* the "Pregunta a MongoIA..." row */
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
    /* last partial Markdown rendered, so identical updates are not rendered twice */
    private String lastStreamMd = null;
    /* increments on every new question and on every session change: callbacks of an older
       request (still in flight) are dropped instead of writing into the new conversation */
    private int requestGen = 0;

    private SpeechRecognizer recognizer;
    private boolean listening;
    private boolean fingerDown;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private final java.util.concurrent.atomic.AtomicInteger speechQueue =
            new java.util.concurrent.atomic.AtomicInteger();
    private final AudioScope audioScope = new AudioScope();
    private String locationStr = "";
    private final StringBuilder speechPending = new StringBuilder();
    private int speechProcessed = 0;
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
    private static final String[] UI_LANGS = {"ca", "es", "fr", "it", "pt", "de"};

    private static Context withUiLocale(Context base) {
        try {
            String lang = base.getSharedPreferences("mongoia", Context.MODE_PRIVATE)
                    .getString("lang", "ca-ES");
            String ui = "en";
            if (lang != null) {
                String lc = lang.toLowerCase(Locale.ROOT);
                for (String code : UI_LANGS) {
                    if (lc.startsWith(code)) {
                        ui = code;
                        break;
                    }
                }
            }
            Locale locale = new Locale(ui);
            Locale.setDefault(locale);
            Configuration config = new Configuration(base.getResources().getConfiguration());
            config.setLocale(locale);
            return base.createConfigurationContext(config);
        } catch (Exception e) {
            return base;
        }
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
        surface.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        root.addView(surface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // long-press on the 3D drawing = record while held
        surface.setOnTouchListener(holdToRecordListener(true));
        surface.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> applyTextFade());

        LinearLayout textBox = new LinearLayout(this);
        textBox.setOrientation(LinearLayout.VERTICAL);
        /* the log fills the whole screen; the padding leaves room for the settings button (top)
           and the input bar (bottom) */
        textBox.setPadding(32, dp(56), 32, dp(88));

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
        };
        logScroll.addOnLayoutChangeListener(fadeOnLayout);
        logScroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> {
            applyTextFade();
            updateScrollBar();
        });
        textBox.addView(logScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(textBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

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
        inLp.setMargins(0, 0, dp(44), 0);
        inputBox.addView(input, inLp);
        /* holding on the text box also records (a short tap still focuses and types) */
        inputBox.setOnTouchListener(recordOnLog);
        input.setOnTouchListener(recordOnLog);

        ImageButton sendBtn = new ImageButton(this);
        sendBtn.setImageResource(android.R.drawable.ic_menu_send);
        sendBtn.setContentDescription(getString(R.string.send));
        sendBtn.setBackgroundColor(Color.TRANSPARENT);
        sendBtn.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        sendBtn.setColorFilter(Color.parseColor("#7FB3FF"));
        FrameLayout.LayoutParams sendLp = new FrameLayout.LayoutParams(dp(40), dp(40),
                Gravity.END | Gravity.CENTER_VERTICAL);
        sendLp.setMargins(0, 0, dp(4), 0);
        inputBox.addView(sendBtn, sendLp);
        sendBtn.setOnClickListener(v -> send());

        row.addView(inputBox, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        root.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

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
                int r = tts.setLanguage(new Locale("ca", "ES"));
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(new Locale("es", "ES"));
                }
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
        PhoneTools.setImageListener((bytes, caption) ->
                runOnUiThread(() -> appendImageThumbnail(bytes, caption)));
        handleAssistIntent(getIntent());
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleAssistIntent(intent);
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
                AssistContext.store(this, structure, content);
            }
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "assist data failed: " + e);
        }
        /* the intent is consumed: the next invocation starts it over */
        intent.setAction(android.content.Intent.ACTION_MAIN);
        setChatVisible(true);
        /* the assistant is ready to listen as soon as it opens */
        uiHandler.postDelayed(this::startRecording, 350);
    }

    /* Thumbnail inside the chat log; tapping it opens the image file in the phone's viewer */
    private void appendImageThumbnail(byte[] data, String caption) {
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return;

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
            if (bmp == null) return;

            float scale = Math.min(1f, Math.min((float) maxW / bmp.getWidth(), (float) maxH / bmp.getHeight()));
            int w = Math.max(1, Math.round(bmp.getWidth() * scale));
            int h = Math.max(1, Math.round(bmp.getHeight() * scale));
            android.graphics.Bitmap thumb = android.graphics.Bitmap.createScaledBitmap(bmp, w, h, true);

            final android.net.Uri uri = saveShownImage(data);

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
            refreshLog();
        } catch (Exception ignored) {}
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

    private void fetchLocation() {
        try {
            android.location.LocationManager lm =
                    (android.location.LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;
            android.location.Location loc = null;
            for (String p : new String[]{android.location.LocationManager.GPS_PROVIDER,
                    android.location.LocationManager.NETWORK_PROVIDER}) {
                try {
                    android.location.Location l = lm.getLastKnownLocation(p);
                    if (l != null && (loc == null || l.getTime() > loc.getTime())) loc = l;
                } catch (SecurityException ignored) {}
            }
            if (loc != null) {
                locationStr = String.format(Locale.US, "%.3f, %.3f",
                        loc.getLatitude(), loc.getLongitude());
            }
        } catch (Exception ignored) {}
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

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, dp(16), 0, 0);

        Button saveBtn = new Button(this);
        saveBtn.setText(getString(R.string.save));
        styleDialogButton(saveBtn, "#7FB3FF", "#2A2A2A");
        saveBtn.setOnClickListener(v -> {
            SecretStore.putApiKey(this, keyField.getText().toString().trim());
            prefs.putString(DeepSeekClient.PREF_MAX_TOOL_ROUNDS, roundsField.getText().toString().trim());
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

        openOverlay(box);
    }

    /* Ask the system to make MongoIA the digital assistant (ROLE_ASSISTANT, Android 10+) */
    private void requestAssistantRole() {
        if (android.os.Build.VERSION.SDK_INT < 29) {
            appendLog(getString(R.string.role_needs_android10));
            closeOverlay();
            return;
        }
        try {
            android.app.role.RoleManager rm = getSystemService(android.app.role.RoleManager.class);
            if (rm == null || !rm.isRoleAvailable(android.app.role.RoleManager.ROLE_ASSISTANT)) {
                appendLog(getString(R.string.role_unavailable));
                closeOverlay();
                return;
            }
            if (rm.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)) {
                appendLog(getString(R.string.role_already));
                closeOverlay();
                return;
            }
            startActivityForResult(
                    rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_ASSISTANT), REQ_ROLE);
        } catch (Exception e) {
            android.util.Log.i("MongoIA", "assistant role request failed: " + e);
            appendLog(getString(R.string.role_request_failed, e.getClass().getSimpleName()));
            closeOverlay();
        }
    }

    /* ------------------------- full screen overlays ------------------------- */

    private void openOverlay(LinearLayout content) {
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
        if (overlay == null) return;
        rootView.removeView(overlay);
        overlay = null;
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
                    final String pkg = r.pkg;
                    sw.setOnChangeListener((v, checked) -> {
                        ProtectedApps.set(this, pkg, checked);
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
                }
                progress.setVisibility(View.GONE);
                scroll.setVisibility(View.VISIBLE);
            });
        }, "protected-apps").start();
    }

    /* ----------------------------- Chat ----------------------------- */

    private void refreshLog() {
        /* only auto-scroll down if the user was already at the bottom; if they scrolled up, don't force it */
        boolean atBottom = !logScroll.canScrollVertically(1);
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
        if (atBottom) logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    /*
     * The text fades out while it crosses the waveform band in the middle of the view and
     * gets its colour back when it moves away (scrolling or resizing the view).
     */
    /* scroll position and thumb size for the indicator drawn under the waveform lines */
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
        float pos = 0f, span = 1f;
        if (viewH > 0 && contentH > viewH) {
            span = (float) viewH / (float) contentH;
            int range = contentH - viewH;
            pos = range > 0 ? (float) logScroll.getScrollY() / range : 0f;
        }
        final float p = pos, sp = span;
        surface.queueEvent(() -> GLRenderer.setScroll(p, sp));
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

    private void appendLog(String line) {
        logContent.append(line).append('\n');
        refreshLog();
    }

    /* one very small white line per tool call, in words a non-technical user understands
       (ToolChat); search_tool and internal lookups are not shown */
    private void appendToolCall(String name, String arguments) {
        String line = ToolChat.describe(this, name, arguments);
        if (line == null || line.isEmpty()) return;
        int start = logContent.length();
        logContent.append(line);
        logContent.setSpan(new android.text.style.RelativeSizeSpan(0.55f),
                start, logContent.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        logContent.append('\n');
        refreshLog();
    }

    /* question in grey, answer in white with rendered Markdown */
    private void appendQuestion(String q) {
        logContent.append('\n');
        int start = logContent.length();
        logContent.append(q);
        logContent.setSpan(new android.text.style.ForegroundColorSpan(Color.parseColor("#FFD54F")),
                start, logContent.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        logContent.append('\n');
        refreshLog();
    }

    /* streaming answer: replaces the trailing part with the rendered Markdown */
    private void renderStreamAnswer(String md) {
        /* the same text can arrive twice (throttled partial + final flush) */
        if (md == null || md.equals(lastStreamMd)) return;
        lastStreamMd = md;
        if (streamStart < 0) streamStart = logContent.length();
        if (streamStart > logContent.length()) streamStart = logContent.length();
        logContent.delete(streamStart, logContent.length());
        logContent.append(Markdown.render(md));
        refreshLog();
    }

    private void clearStreamAnswer() {
        lastStreamMd = null;
        if (streamStart < 0) return;
        if (streamStart > logContent.length()) streamStart = logContent.length();
        logContent.delete(streamStart, logContent.length());
        streamStart = -1;
        refreshLog();
    }

    private void endStreamAnswer(String md) {
        lastStreamMd = null;
        if (streamStart < 0) streamStart = logContent.length();
        if (streamStart > logContent.length()) streamStart = logContent.length();
        logContent.delete(streamStart, logContent.length());
        logContent.append(Markdown.render(md));
        logContent.append('\n');
        streamStart = -1;
        refreshLog();
    }

    private void send() {
        send(false);
    }

    private void send(boolean fromVoice) {
        final String q = input.getText().toString().trim();
        if (q.isEmpty()) return;
        input.setText("");
        appendQuestion(q);

        resetSpeech();
        setThinkingGL(1f);
        fetchLocation();
        final int gen = ++requestGen;
        DeepSeekClient.ask(this, q, fromVoice, locationStr, new DeepSeekClient.Callback() {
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
                    setThinkingGL(0f);
                    endStreamAnswer(text);
                    feedSpeech(text);
                    drainSpeech(true);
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
                    setThinkingGL(0f);
                    clearStreamAnswer();
                    resetSpeech();
                    appendLog(getString(R.string.error_prefix) + message);
                });
            }
        });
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
        if (fullMarkdown == null || fullMarkdown.length() <= speechProcessed) return;
        speechPending.append(fullMarkdown.substring(speechProcessed));
        speechProcessed = fullMarkdown.length();
        drainSpeech(false);
    }

    private void drainSpeech(boolean flush) {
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
        if (plain.isEmpty() || !ttsReady) return;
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
        if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this);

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
        if (requestCode != REQ_SPEECH) return;
        if (resultCode != RESULT_OK || data == null) return; /* cancelled */
        ArrayList<String> list = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        String text = (list != null && !list.isEmpty()) ? list.get(0) : "";
        if (text.isEmpty()) {
            appendLog(noHeardMsg());
            return;
        }
        input.setText(text);
        send(true);
    }

    /*
     * The log fills the whole screen, so the hold-to-record gesture is done on the log
     * (and also on the 3D drawing): holding for 350 ms starts recording; moving the finger
     * cancels recording (and lets the log scroll).
     * With consume=false the events keep flowing to the ScrollView so it can scroll.
     */
    private View.OnTouchListener holdToRecordListener(final boolean consume) {
        /* a generous slop: a finger resting on the glass jitters, and we must not cancel
           the recording (or the long press) for that */
        final int slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop() * 3;
        /* once recording, an even wider margin: a finger held on the screen drifts, and the
           recording must not die half way for a few pixels */
        final int recordSlop = dp(48);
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
                    fingerDown = true;
                    cancelPendingRecord();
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
                            if (recording[0]) {
                                recording[0] = false;
                                cancelRecording();
                            }
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    fingerDown = false;
                    cancelPendingRecord();
                    if (!scrolling[0] && recording[0]) {
                        recording[0] = false;
                        stopRecording();
                        /* consume the UP so the long-press does not trigger links/text */
                        if (!consume) return true;
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    fingerDown = false;
                    cancelPendingRecord();
                    if (recording[0]) {
                        recording[0] = false;
                        cancelRecording();
                    }
                    break;
            }
            return consume;
        };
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
            /* the permission dialog pauses the activity and drops the gesture: only record if the finger is still down */
            if (granted) {
                if (fingerDown) startRecording();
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
            a.streamStart = -1;
            a.lastStreamMd = null;
            a.refreshLog();
        });
    }

    @Override
    protected void onDestroy() {
        if (current != null && current.get() == this) current = null;
        requestGen++;
        cancelPendingRecord();
        audioScope.stop();
        destroyRecognizer();
        PhoneTools.setImageListener(null);
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }

    @Override
    protected void onResume() {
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
        for (View v : new View[]{chatPanel, inputBar}) {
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
        } else if (surface != null) {
            /* no scroll indicator while the chat is hidden */
            surface.queueEvent(() -> GLRenderer.setScroll(0f, 1f));
        }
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
        DeepSeekClient.resetHistory();
        resetSpeech();
        cancelRecording();
        logContent.clear();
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
        super.onPause();
        /* leaving the app drops the gesture: cancel instead of sending a half utterance */
        fingerDown = false;
        cancelPendingRecord();
        cancelRecording();
        surface.onPause();
    }
}
