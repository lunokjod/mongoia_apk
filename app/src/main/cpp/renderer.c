#include <jni.h>
#include <GLES2/gl2.h>
#include <math.h>
#include <string.h>
#include <time.h>
#include <pthread.h>
#include <android/log.h>

#define LOG_TAG "MongoIA"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

static int viewW = 1, viewH = 1;

static float timeS = 0.0f;
static double lastFrameAt = 0.0;
static float level = 0.0f;       /* microphone level (0..1) */
static float speaking = 0.0f;    /* 1 while the TTS is talking */
static float smoothLevel = 0.0f;
static float smoothSpeak = 0.0f;
static volatile float thinking = 0.0f;
static float smoothThink = 0.0f;
static volatile float listening = 0.0f;
static float smoothListen = 0.0f;
static volatile float scrollPos = 0.0f;   /* 0 = top, 1 = bottom */
static volatile float scrollSpan = 1.0f;  /* visible fraction (1 = nothing to scroll) */

/* real spectrum: one 0..1 height per frequency band (fixed x positions, no scrolling),
   uploaded as a NBANDS x 1 texture */
#define NBANDS 40
static float spec[NBANDS];
static float pendingSpec[NBANDS];
static volatile int pendingSpecNew = 0;
static unsigned char sigBytes[NBANDS];
static GLuint sigTex = 0;
static volatile float pendingLevel = 0.0f;
static volatile int pendingNew = 0;
static volatile int speakingActive = 0;

/* the audio level/spectrum arrive from the Visualizer thread (AudioScope) while the GL
   thread reads them: the pending buffers are guarded by this mutex */
static pthread_mutex_t audioLock = PTHREAD_MUTEX_INITIALIZER;

static double nowSeconds(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (double) ts.tv_sec + (double) ts.tv_nsec / 1e9;
}

/* programs */
static GLuint progWave = 0, progBlur = 0, progComp = 0;
static GLint wPos = -1, wTime = -1, wLevel = -1, wSpeak = -1, wPx = -1, wSig = -1, wThink = -1, wRes = -1, wListen = -1;
static GLint wScroll = -1, wSpan = -1;
static GLint bPos = -1, bTex = -1, bTexel = -1, bDir = -1;
static GLint cPos = -1, cScene = -1, cBloom = -1, cRes = -1, cTime = -1;

/* render targets: scene at full resolution, bloom at a quarter */
static GLuint sceneTex = 0, sceneFbo = 0;
static GLuint bloomTexA = 0, bloomFboA = 0, bloomTexB = 0, bloomFboB = 0;
static int sceneW = 0, sceneH = 0, bloomW = 0, bloomH = 0;

static const char *VS =
    "attribute vec2 aPos;\n"
    "varying vec2 vUv;\n"
    "void main() {\n"
    "  vUv = aPos * 0.5 + 0.5;\n"
    "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
    "}\n";

/* ------------------------------ waveform pass ------------------------------ */
static const char *FS_WAVE =
    "precision highp float;\n"
    "uniform float uTime;\n"
    "uniform float uLevel;\n"
    "uniform float uSpeak;\n"
    "uniform float uThink;\n"
    "uniform float uListen;\n"
    "uniform float uScroll;\n"
    "uniform float uSpan;\n"
    "uniform float uPx;\n"
    "uniform vec2 uRes;\n"
    "uniform sampler2D uSig;\n"
    "varying vec2 vUv;\n"
    "\n"
    "void main() {\n"
    "  /* coordinates in units of half the view width: when the view is resized (keyboard)\n"
    "     the drawing keeps its size and only moves with the centre */\n"
    "  vec2 p = vec2((vUv.x - 0.5) * 2.0, (vUv.y - 0.5) * 2.0 * (uRes.y / uRes.x));\n"
    "  if (abs(p.y) > 1.80) { gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0); return; }\n"
    "\n"
    "  float t = uTime;\n"
    "  float drive = max(uLevel, uSpeak);\n"
    "\n"
    "  /* the whole line carries the spectrum: no segments, no flat ends */\n"
    "  float env = 1.0;\n"
    "  float idleEnv = 1.0;\n"
    "\n"
    "  vec3 col = vec3(0.0);\n"
    "  /* chat scroll indicator, drawn first so the waveform lines pass over it */\n"
    "  if (uSpan < 0.999) {\n"
    "    float topY = 1.0 - uScroll;\n"
    "    float botY = topY - uSpan;\n"
    "    float inY = smoothstep(botY - 0.010, botY + 0.010, vUv.y)\n"
    "              * (1.0 - smoothstep(topY - 0.010, topY + 0.010, vUv.y));\n"
    "    float inX = smoothstep(0.958, 0.965, vUv.x) * (1.0 - smoothstep(0.978, 0.985, vUv.x));\n"
    "    col += vec3(0.40, 0.60, 0.85) * inX * inY * 0.50;\n"
    "  }\n"
    "  for (int i = 0; i < 9; i++) {\n"
    "    float fi = float(i);\n"
    "    float sgn = (i < 5) ? 1.0 : -1.0;\n"
    "    float j = (i < 5) ? fi : fi - 5.0;\n"
    "    float mid = j - 2.0;\n"
    "    if (sgn < 0.0 && abs(mid) < 0.5) continue;\n"
    "    float w = 1.0 - abs(mid) * 0.5;\n"
    "\n"
    "    /* the lines themselves draw the spectrum: fixed bands in x, no scrolling;\n"
    "       a 5-tap average across x keeps the profile smooth and sinusoidal */\n"
    "    float su = clamp(p.x * 0.5 + 0.5, 0.0, 1.0);\n"
    "    float s = texture2D(uSig, vec2(su, 0.5)).r * 0.30\n"
    "            + texture2D(uSig, vec2(clamp(su - 0.018, 0.0, 1.0), 0.5)).r * 0.20\n"
    "            + texture2D(uSig, vec2(clamp(su + 0.018, 0.0, 1.0), 0.5)).r * 0.20\n"
    "            + texture2D(uSig, vec2(clamp(su - 0.036, 0.0, 1.0), 0.5)).r * 0.15\n"
    "            + texture2D(uSig, vec2(clamp(su + 0.036, 0.0, 1.0), 0.5)).r * 0.15;\n"
    "\n"
    "    float cy = mid * 0.065;\n"
    "    float idle = 0.0238 * sin(p.x * (2.0 + 0.6 * j) + t * (0.85 + 0.22 * j) + j * 1.3)\n"
    "               + 0.0130 * sin(p.x * (3.7 + 0.4 * j) - t * (1.15 + 0.18 * j) + j * 2.1)\n"
    "               + 0.0065 * sin(p.x * (6.1 + 0.3 * j) + t * (1.60 + 0.10 * j) + j * 0.7);\n"
    "    /* while the model is thinking the lines roll in long waves; a slow pulse makes\n"
    "       some of them much taller than the rest */\n"
    "    float pulse = 0.55 + 1.35 * pow(0.5 + 0.5 * sin(t * 1.15 + j * 0.7), 2.0);\n"
    "    float restless = (sin(p.x * 3.4 + t * 2.1 + j * 0.9)\n"
    "                    + 0.55 * sin(p.x * 6.1 - t * 2.8 + j * 1.7)) * 0.5 * 0.12 * pulse * uThink;\n"
    "    /* while the microphone is recording the band breathes so the user knows to speak */\n"
    "    float breathe = 1.0 + 0.85 * uListen * (0.5 + 0.5 * sin(t * 5.0));\n"
    "\n"
    "    float y = sgn * (cy * (1.0 + s * 0.85 * env) * breathe\n"
    "                   + s * (0.150 + 0.195 * w) * env * breathe\n"
    "                   + idle * idleEnv * breathe\n"
    "                   + restless * idleEnv);\n"
    "\n"
    "    float d = abs(p.y - y);\n"
    "    float th = 0.0028 + 0.0026 * drive;\n"
    "    float core = smoothstep(th + uPx * 1.6, th - uPx * 0.6, d);\n"
    "    float glow = exp(-d * 69.0) * 0.55 + exp(-d * 14.0) * 0.16;\n"
    "\n"
    "    vec3 coreCol = mix(vec3(0.62, 0.80, 1.00), vec3(0.97, 0.99, 1.00), w);\n"
    "    vec3 glowCol = mix(vec3(0.08, 0.30, 0.95), vec3(0.36, 0.72, 1.00), w);\n"
    "    coreCol = mix(coreCol, vec3(0.88, 0.88, 1.00), uSpeak * 0.35);\n"
    "    glowCol = mix(glowCol, vec3(0.45, 0.42, 1.00), uSpeak * 0.55);\n"
    "    /* while the model is thinking the lines drift towards pure white */\n"
    "    coreCol = mix(coreCol, vec3(1.0, 1.0, 1.0), uThink);\n"
    "    glowCol = mix(glowCol, vec3(1.0, 1.0, 1.0), uThink * 0.85);\n"
    "    /* recording: a brighter cyan-white so the listening state is obvious */\n"
    "    coreCol = mix(coreCol, vec3(0.80, 1.00, 1.00), uListen * 0.65);\n"
    "    glowCol = mix(glowCol, vec3(0.25, 0.95, 1.00), uListen * 0.80);\n"
    "\n"
    "    col += coreCol * core * (0.55 + 0.45 * w);\n"
    "    col += glowCol * glow * (0.45 + 0.55 * w) * (0.75 + 0.60 * drive);\n"
    "  }\n"
    "  col += vec3(0.18, 0.36, 0.85) * exp(-abs(p.y) * 2.3) * (0.03 + 0.05 * drive);\n"
    "\n"
    "  gl_FragColor = vec4(col, 1.0);\n"
    "}\n";

/* -------------------------------- blur pass -------------------------------- */
static const char *FS_BLUR =
    "precision mediump float;\n"
    "uniform sampler2D uTex;\n"
    "uniform vec2 uTexel;\n"
    "uniform vec2 uDir;\n"
    "varying vec2 vUv;\n"
    "void main() {\n"
    "  vec2 o = uDir * uTexel * 1.5;\n"
    "  vec3 c = texture2D(uTex, vUv).rgb * 0.2270;\n"
    "  c += (texture2D(uTex, vUv + o * 1.3846).rgb + texture2D(uTex, vUv - o * 1.3846).rgb) * 0.3162;\n"
    "  c += (texture2D(uTex, vUv + o * 3.2308).rgb + texture2D(uTex, vUv - o * 3.2308).rgb) * 0.0702;\n"
    "  gl_FragColor = vec4(c, 1.0);\n"
    "}\n";

/* ------------------------------ composite pass ------------------------------ */
static const char *FS_COMP =
    "precision highp float;\n"
    "uniform sampler2D uScene;\n"
    "uniform sampler2D uBloom;\n"
    "uniform vec2 uRes;\n"
    "uniform float uTime;\n"
    "varying vec2 vUv;\n"
    "void main() {\n"
    "  vec2 c = vUv - 0.5;\n"
    "  float r2 = dot(c, c);\n"
    "  float ca = 0.0035 * r2;\n"
    "  vec3 s;\n"
    "  s.r = texture2D(uScene, vUv + c * ca).r;\n"
    "  s.g = texture2D(uScene, vUv).g;\n"
    "  s.b = texture2D(uScene, vUv - c * ca).b;\n"
    "  vec3 b = texture2D(uBloom, vUv).rgb;\n"
    "  vec3 col = s + b * 0.90;\n"
    "  /* vignette */\n"
    "  col *= 1.0 - smoothstep(0.30, 0.78, length(c * vec2(1.0, 0.85)));\n"
    "  /* film grain */\n"
    "  float n = fract(sin(dot(vUv * uRes + uTime * 60.0, vec2(12.9898, 78.233))) * 43758.5453);\n"
    "  col += (n - 0.5) * 0.022;\n"
    "  /* soft tone map so the bloom does not clip */\n"
    "  col = col / (1.0 + col * 0.30);\n"
    "  gl_FragColor = vec4(col, 1.0);\n"
    "}\n";

/* ------------------------------- GL plumbing ------------------------------- */

static GLuint compile(GLenum type, const char *src) {
    GLuint sh = glCreateShader(type);
    glShaderSource(sh, 1, &src, NULL);
    glCompileShader(sh);
    GLint ok = 0;
    glGetShaderiv(sh, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[512];
        glGetShaderInfoLog(sh, 512, NULL, log);
        LOGI("Shader error: %s", log);
    }
    return sh;
}

static GLuint linkProgram(const char *fsSrc) {
    GLuint vs = compile(GL_VERTEX_SHADER, VS);
    GLuint fs = compile(GL_FRAGMENT_SHADER, fsSrc);
    GLuint p = glCreateProgram();
    glAttachShader(p, vs);
    glAttachShader(p, fs);
    glLinkProgram(p);
    GLint linked = 0;
    glGetProgramiv(p, GL_LINK_STATUS, &linked);
    glDeleteShader(vs);
    glDeleteShader(fs);
    if (!linked) {
        char log[512];
        glGetProgramInfoLog(p, 512, NULL, log);
        LOGI("Link error: %s", log);
        glDeleteProgram(p);
        return 0;
    }
    return p;
}

static void makeTarget(GLuint *tex, GLuint *fbo, int w, int h) {
    glGenTextures(1, tex);
    glBindTexture(GL_TEXTURE_2D, *tex);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, NULL);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glGenFramebuffers(1, fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, *fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, *tex, 0);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
}

static void deleteTarget(GLuint *tex, GLuint *fbo) {
    if (*tex) { glDeleteTextures(1, tex); *tex = 0; }
    if (*fbo) { glDeleteFramebuffers(1, fbo); *fbo = 0; }
}

static void makeTargets(int w, int h) {
    if (w == sceneW && h == sceneH && sceneFbo != 0) return;
    deleteTarget(&sceneTex, &sceneFbo);
    deleteTarget(&bloomTexA, &bloomFboA);
    deleteTarget(&bloomTexB, &bloomFboB);

    sceneW = w > 0 ? w : 1;
    sceneH = h > 0 ? h : 1;
    bloomW = sceneW / 4 > 0 ? sceneW / 4 : 1;
    bloomH = sceneH / 4 > 0 ? sceneH / 4 : 1;

    makeTarget(&sceneTex, &sceneFbo, sceneW, sceneH);
    makeTarget(&bloomTexA, &bloomFboA, bloomW, bloomH);
    makeTarget(&bloomTexB, &bloomFboB, bloomW, bloomH);
}

static void initGL(void) {
    /* a new EGL context invalidates the previous targets: force them to be recreated */
    sceneTex = sceneFbo = bloomTexA = bloomFboA = bloomTexB = bloomFboB = 0;
    sceneW = sceneH = bloomW = bloomH = 0;
    sigTex = 0;

    progWave = linkProgram(FS_WAVE);
    progBlur = linkProgram(FS_BLUR);
    progComp = linkProgram(FS_COMP);
    if (!progWave || !progBlur || !progComp) {
        LOGI("Renderer disabled: shader program failed");
        return;
    }

    wPos = glGetAttribLocation(progWave, "aPos");
    wTime = glGetUniformLocation(progWave, "uTime");
    wLevel = glGetUniformLocation(progWave, "uLevel");
    wSpeak = glGetUniformLocation(progWave, "uSpeak");
    wPx = glGetUniformLocation(progWave, "uPx");
    wSig = glGetUniformLocation(progWave, "uSig");
    wThink = glGetUniformLocation(progWave, "uThink");
    wRes = glGetUniformLocation(progWave, "uRes");
    wListen = glGetUniformLocation(progWave, "uListen");
    wScroll = glGetUniformLocation(progWave, "uScroll");
    wSpan = glGetUniformLocation(progWave, "uSpan");

    bPos = glGetAttribLocation(progBlur, "aPos");
    bTex = glGetUniformLocation(progBlur, "uTex");
    bTexel = glGetUniformLocation(progBlur, "uTexel");
    bDir = glGetUniformLocation(progBlur, "uDir");

    cPos = glGetAttribLocation(progComp, "aPos");
    cScene = glGetUniformLocation(progComp, "uScene");
    cBloom = glGetUniformLocation(progComp, "uBloom");
    cRes = glGetUniformLocation(progComp, "uRes");
    cTime = glGetUniformLocation(progComp, "uTime");

    glGenTextures(1, &sigTex);
    glBindTexture(GL_TEXTURE_2D, sigTex);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_LUMINANCE, NBANDS, 1, 0, GL_LUMINANCE, GL_UNSIGNED_BYTE, NULL);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

    glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_CULL_FACE);
    glDisable(GL_BLEND);
    LOGI("OpenGL initialized: %s", (const char *)glGetString(GL_VERSION));
}

/* one full-screen triangle strip, in client memory: GLES 2.0 does not need a VBO and this
   avoids re-creating (and leaking) buffer objects whenever the EGL context is rebuilt */
static const GLfloat quadData[] = {
    -1.0f, -1.0f,
     1.0f, -1.0f,
    -1.0f,  1.0f,
     1.0f,  1.0f
};

static void bindQuad(GLint pos) {
    glEnableVertexAttribArray(pos);
    glVertexAttribPointer(pos, 2, GL_FLOAT, GL_FALSE, 0, quadData);
}

static void unbindQuad(GLint pos) {
    glDisableVertexAttribArray(pos);
}

/* --------------------------------- JNI --------------------------------- */

JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeInit(JNIEnv *env, jobject thiz) {
    (void)env; (void)thiz;
    initGL();
}

JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeResize(JNIEnv *env, jobject thiz, jint w, jint h) {
    (void)env; (void)thiz;
    viewW = w > 0 ? w : 1;
    viewH = h > 0 ? h : 1;
    glViewport(0, 0, viewW, viewH);
    makeTargets(viewW, viewH);
}

/* loudness (microphone level): drives the thickness/glow and a synthetic spectrum */
JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeSetRecording(JNIEnv *env, jobject thiz, jfloat lv) {
    (void)env; (void)thiz;
    if (lv < 0.0f) lv = 0.0f;
    if (lv > 1.0f) lv = 1.0f;
    pthread_mutex_lock(&audioLock);
    pendingLevel = lv;
    pendingNew = 1;
    level = lv;
    pthread_mutex_unlock(&audioLock);
}

/* real spectrum from the FFT of the audio being played (AudioScope) */
JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeSetSpectrum(JNIEnv *env, jobject thiz, jfloatArray bands) {
    (void)thiz;
    if (bands == NULL) return;
    jsize n = (*env)->GetArrayLength(env, bands);
    if (n <= 0) return;
    jfloat tmp[NBANDS];
    jsize m = n < NBANDS ? n : NBANDS;
    (*env)->GetFloatArrayRegion(env, bands, 0, m, tmp);
    pthread_mutex_lock(&audioLock);
    for (jsize i = 0; i < NBANDS; i++) {
        float v = i < m ? tmp[i] : 0.0f;
        if (v < 0.0f) v = 0.0f;
        if (v > 1.0f) v = 1.0f;
        pendingSpec[i] = v;
    }
    pendingSpecNew = 1;
    pthread_mutex_unlock(&audioLock);
}

JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeSetScroll(JNIEnv *env, jobject thiz, jfloat pos, jfloat span) {
    (void)env; (void)thiz;
    if (pos < 0.0f) pos = 0.0f;
    if (pos > 1.0f) pos = 1.0f;
    if (span < 0.02f) span = 0.02f;
    if (span > 1.0f) span = 1.0f;
    scrollPos = pos;
    scrollSpan = span;
}

JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeSetListening(JNIEnv *env, jobject thiz, jfloat v) {
    (void)env; (void)thiz;
    listening = v > 0.0f ? 1.0f : 0.0f;
}

JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeSetThinking(JNIEnv *env, jobject thiz, jfloat v) {
    (void)env; (void)thiz;
    thinking = v > 0.0f ? 1.0f : 0.0f;
}

JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeSetSpeaking(JNIEnv *env, jobject thiz, jfloat lv) {
    (void)env; (void)thiz;
    speaking = lv > 0.0f ? 1.0f : 0.0f;
    speakingActive = lv > 0.0f ? 1 : 0;
}

/* the heights are smoothed (attack fast, release slow) and uploaded as an NBANDS x 1 texture */
static void uploadSignal(void) {
    for (int i = 0; i < NBANDS; i++) {
        int b = (int)(spec[i] * 255.0f + 0.5f);
        if (b < 0) b = 0;
        if (b > 255) b = 255;
        sigBytes[i] = (unsigned char)b;
    }
    glBindTexture(GL_TEXTURE_2D, sigTex);
    glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, NBANDS, 1, GL_LUMINANCE, GL_UNSIGNED_BYTE, sigBytes);
}

static void blurPass(GLuint srcTex, GLuint dstFbo, int srcW, int srcH,
                     int dstW, int dstH, float dirX, float dirY) {
    glBindFramebuffer(GL_FRAMEBUFFER, dstFbo);
    glViewport(0, 0, dstW, dstH);
    glUseProgram(progBlur);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, srcTex);
    glUniform1i(bTex, 0);
    glUniform2f(bTexel, 1.0f / (float)srcW, 1.0f / (float)srcH);
    glUniform2f(bDir, dirX, dirY);
    bindQuad(bPos);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    unbindQuad(bPos);
}

JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeDraw(JNIEnv *env, jobject thiz) {
    (void)env; (void)thiz;
    if (progWave == 0 || sceneFbo == 0) return;

    /* real time between frames, so the animation runs at the same speed at any frame rate
       (a stall is clamped instead of jumping) */
    double now = nowSeconds();
    float dt = lastFrameAt > 0.0 ? (float) (now - lastFrameAt) : 0.016f;
    lastFrameAt = now;
    if (dt < 0.0f) dt = 0.0f;
    if (dt > 0.1f) dt = 0.1f;
    timeS += dt;

    /* consistent snapshot of what the audio threads wrote */
    float inSpec[NBANDS];
    float inLevel;
    int haveSpec, haveNew;
    pthread_mutex_lock(&audioLock);
    memcpy(inSpec, pendingSpec, sizeof(inSpec));
    inLevel = pendingLevel;
    haveSpec = pendingSpecNew;
    haveNew = pendingNew;
    pendingSpecNew = 0;
    pendingNew = 0;
    float inMic = level;
    pthread_mutex_unlock(&audioLock);

    smoothLevel += (inMic - smoothLevel) * (inMic > smoothLevel ? 0.45f : 0.06f);
    smoothSpeak += (speaking - smoothSpeak) * (speaking > smoothSpeak ? 0.50f : 0.04f);
    smoothThink += (thinking - smoothThink) * (thinking > smoothThink ? 0.07f : 0.05f);
    smoothListen += (listening - smoothListen) * (listening > smoothListen ? 0.25f : 0.08f);

    /* spectrum: fast attack, slow release; the microphone only gives a level, so a
       synthetic (but fixed in x) spectrum is built from it, while the output audio
       brings the real FFT bands */
    for (int i = 0; i < NBANDS; i++) spec[i] *= 0.88f;
    if (haveSpec) {
        for (int i = 0; i < NBANDS; i++) {
            if (inSpec[i] > spec[i]) spec[i] = inSpec[i];
        }
    } else if (haveNew || speakingActive) {
        float lv = haveNew ? inLevel : 0.0f;
        if (lv > 0.0f) {
            for (int i = 0; i < NBANDS; i++) {
                float x = (float)i / (float)(NBANDS - 1);
                /* same layout as the real spectrum: tallest in the centre (voice range),
                   low at the edges */
                float dxc = (x - 0.5f) / 0.30f;
                float shape = expf(-dxc * dxc);
                float wob = 0.75f + 0.25f * sinf(x * 22.0f + timeS * 5.0f)
                                  * sinf(x * 13.0f - timeS * 3.0f);
                float v = lv * shape * wob * 1.6f;
                if (v > 1.0f) v = 1.0f;
                if (v > spec[i]) spec[i] = v;
            }
        }
    }
    float talk = smoothSpeak;

    /* 1) waveform into the scene target */
    glBindFramebuffer(GL_FRAMEBUFFER, sceneFbo);
    glViewport(0, 0, sceneW, sceneH);
    glClear(GL_COLOR_BUFFER_BIT);
    glUseProgram(progWave);
    glUniform1f(wTime, timeS);
    glUniform1f(wLevel, smoothLevel);
    glUniform1f(wSpeak, talk);
    glUniform1f(wThink, smoothThink);
    glUniform1f(wListen, smoothListen);
    glUniform1f(wScroll, scrollPos);
    glUniform1f(wSpan, scrollSpan);
    glUniform1f(wPx, 2.0f / (float)sceneW);
    glUniform2f(wRes, (float)sceneW, (float)sceneH);
    glActiveTexture(GL_TEXTURE0);
    uploadSignal();
    glUniform1i(wSig, 0);
    bindQuad(wPos);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    unbindQuad(wPos);

    /* 2) separable bloom at a quarter of the resolution, two rounds */
    blurPass(sceneTex, bloomFboA, sceneW, sceneH, bloomW, bloomH, 1.0f, 0.0f);
    blurPass(bloomTexA, bloomFboB, bloomW, bloomH, bloomW, bloomH, 0.0f, 1.0f);
    blurPass(bloomTexB, bloomFboA, bloomW, bloomH, bloomW, bloomH, 1.0f, 0.0f);
    blurPass(bloomTexA, bloomFboB, bloomW, bloomH, bloomW, bloomH, 0.0f, 1.0f);

    /* 3) composite to the screen */
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glViewport(0, 0, viewW, viewH);
    glUseProgram(progComp);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, sceneTex);
    glUniform1i(cScene, 0);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, bloomTexB);
    glUniform1i(cBloom, 1);
    glActiveTexture(GL_TEXTURE0);
    glUniform2f(cRes, (float)viewW, (float)viewH);
    glUniform1f(cTime, timeS);
    bindQuad(cPos);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    unbindQuad(cPos);
}
