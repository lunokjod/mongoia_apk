#include <jni.h>
#include <GLES2/gl2.h>
#include <math.h>
#include <android/log.h>

#define LOG_TAG "MongoIA"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

static int viewW = 1, viewH = 1;

static float timeS = 0.0f;
static float level = 0.0f;       /* microphone level (0..1) */
static float speaking = 0.0f;    /* 1 while the TTS is talking */
static float smoothLevel = 0.0f;
static float smoothSpeak = 0.0f;
static float speakClock = 0.0f;

/* real audio signal: ring buffer of 0..1 amplitudes, uploaded as a 64x1 texture */
#define NSIG 64
static float sig[NSIG];
static int sigHead = 0;
static unsigned char sigBytes[NSIG];
static GLuint sigTex = 0;
static volatile float pendingLevel = 0.0f;
static volatile int pendingNew = 0;
static volatile int speakingActive = 0;
static float lastRealAt = -10.0f;
static float pushTimer = 0.0f;

static GLuint quadVbo = 0;

/* programs */
static GLuint progWave = 0, progBlur = 0, progComp = 0;
static GLint wPos = -1, wTime = -1, wLevel = -1, wSpeak = -1, wPx = -1, wSig = -1;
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
    "uniform float uPx;\n"
    "uniform sampler2D uSig;\n"
    "varying vec2 vUv;\n"
    "\n"
    "void main() {\n"
    "  vec2 p = vUv * 2.0 - 1.0;\n"
    "  if (abs(p.y) > 0.80) { gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0); return; }\n"
    "\n"
    "  float t = uTime;\n"
    "  float drive = max(uLevel, uSpeak);\n"
    "\n"
    "  /* the audio waveform lives in the middle half (1/4 + 1/2 + 1/4); the idle dance\n"
    "     runs along the whole line */\n"
    "  float ax = abs(p.x);\n"
    "  float env = 0.0;\n"
    "  if (ax < 0.5) {\n"
    "    float bell = 0.5 + 0.5 * cos(3.14159265 * ax * 2.0);\n"
    "    env = bell * bell;\n"
    "  }\n"
    "  float idleEnv = 1.0 - smoothstep(0.88, 1.0, ax);\n"
    "\n"
    "  float u = clamp(p.x * 0.5 + 0.5, 0.0, 1.0);\n"
    "  vec3 col = vec3(0.0);\n"
    "  /* five lines and their mirror image: the second half does the negative of the first */\n"
    "  for (int i = 0; i < 9; i++) {\n"
    "    float fi = float(i);\n"
    "    float sgn = (i < 5) ? 1.0 : -1.0;\n"
    "    float j = (i < 5) ? fi : fi - 5.0;\n"
    "    float mid = j - 2.0;\n"
    "    if (sgn < 0.0 && abs(mid) < 0.5) continue;   /* the centre line is not mirrored */\n"
    "    float w = 1.0 - abs(mid) * 0.5;\n"
    "\n"
    "    float su = clamp(u + j * 0.02 - 0.04, 0.0, 1.0);\n"
    "    float s = texture2D(uSig, vec2(su, 0.5)).r;\n"
    "    /* sinusoidal shape: the real audio only sets how tall the waves are */\n"
    "    float ph = p.x * (5.0 + 1.2 * j) + t * (2.0 + 0.35 * j) + j * 1.7;\n"
    "    float sine = sin(ph) + 0.35 * sin(ph * 1.9 + 0.7);\n"
    "\n"
    "    float cy = mid * 0.030;\n"
    "    /* smooth idle dance: three harmonics, different speed and phase per line */\n"
    "    float idle = 0.011 * sin(p.x * (2.0 + 0.6 * j) + t * (0.85 + 0.22 * j) + j * 1.3)\n"
    "               + 0.006 * sin(p.x * (3.7 + 0.4 * j) - t * (1.15 + 0.18 * j) + j * 2.1)\n"
    "               + 0.003 * sin(p.x * (6.1 + 0.3 * j) + t * (1.6 + 0.1 * j) + j * 0.7);\n"
    "    float y = sgn * (cy * (1.0 + s * 2.6 * env)\n"
    "                   + s * sine * (0.20 + 0.26 * w) * env * 0.7\n"
    "                   + idle * idleEnv);\n"
    "\n"
    "    float d = abs(p.y - y);\n"
    "    float th = 0.0013 + 0.0012 * drive;\n"
    "    float core = smoothstep(th + uPx * 1.6, th - uPx * 0.6, d);\n"
    "    float glow = exp(-d * 150.0) * 0.55 + exp(-d * 30.0) * 0.16;\n"
    "\n"
    "    vec3 coreCol = mix(vec3(0.62, 0.80, 1.00), vec3(0.97, 0.99, 1.00), w);\n"
    "    vec3 glowCol = mix(vec3(0.08, 0.30, 0.95), vec3(0.36, 0.72, 1.00), w);\n"
    "    coreCol = mix(coreCol, vec3(0.88, 0.88, 1.00), uSpeak * 0.35);\n"
    "    glowCol = mix(glowCol, vec3(0.45, 0.42, 1.00), uSpeak * 0.55);\n"
    "\n"
    "    col += coreCol * core * (0.55 + 0.45 * w);\n"
    "    col += glowCol * glow * (0.45 + 0.55 * w) * (0.75 + 0.60 * drive);\n"
    "  }\n"
    "  /* KITT-style voice modulator: vertical bars in the middle that jump with the audio,\n"
    "     mirrored up and down from the centre line */\n"
    "  float barsN = 10.0;\n"
    "  float bxv = (p.x + 0.5) * barsN;\n"
    "  float biv = floor(bxv);\n"
    "  float bfv = fract(bxv) - 0.5;\n"
    "  float barU = clamp((biv + 0.5) / barsN, 0.0, 1.0);\n"
    "  float bh = texture2D(uSig, vec2(barU, 0.5)).r;\n"
    "  float barW = smoothstep(0.38, 0.24, abs(bfv));\n"
    "  float btop = bh * 0.40;\n"
    "  float dtop = abs(p.y) - btop;\n"
    "  float bfill = smoothstep(uPx * 2.0, -uPx * 2.0, dtop) * barW;\n"
    "  float bcap = exp(-abs(dtop) * 90.0) * barW;\n"
    "  float bgate = step(ax, 0.5);\n"
    "  vec3 barCol = mix(vec3(0.30, 0.62, 1.00), vec3(0.95, 0.98, 1.00), bh);\n"
    "  col += bgate * (barCol * bfill * 0.30 + barCol * bcap * 1.30);\n"
    "\n"
    "  col += vec3(0.18, 0.36, 0.85) * exp(-abs(p.y) * 5.0) * (0.03 + 0.05 * drive);\n"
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

    bPos = glGetAttribLocation(progBlur, "aPos");
    bTex = glGetUniformLocation(progBlur, "uTex");
    bTexel = glGetUniformLocation(progBlur, "uTexel");
    bDir = glGetUniformLocation(progBlur, "uDir");

    cPos = glGetAttribLocation(progComp, "aPos");
    cScene = glGetUniformLocation(progComp, "uScene");
    cBloom = glGetUniformLocation(progComp, "uBloom");
    cRes = glGetUniformLocation(progComp, "uRes");
    cTime = glGetUniformLocation(progComp, "uTime");

    static const GLfloat quad[] = {
        -1.0f, -1.0f,
         1.0f, -1.0f,
        -1.0f,  1.0f,
         1.0f,  1.0f
    };
    glGenBuffers(1, &quadVbo);
    glBindBuffer(GL_ARRAY_BUFFER, quadVbo);
    glBufferData(GL_ARRAY_BUFFER, sizeof(quad), quad, GL_STATIC_DRAW);

    glGenTextures(1, &sigTex);
    glBindTexture(GL_TEXTURE_2D, sigTex);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_LUMINANCE, NSIG, 1, 0, GL_LUMINANCE, GL_UNSIGNED_BYTE, NULL);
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

static void bindQuad(GLint pos) {
    glBindBuffer(GL_ARRAY_BUFFER, quadVbo);
    glEnableVertexAttribArray(pos);
    glVertexAttribPointer(pos, 2, GL_FLOAT, GL_FALSE, 0, 0);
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

/* one real sample from the microphone (or from the audio being played) */
JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeSetRecording(JNIEnv *env, jobject thiz, jfloat lv) {
    (void)env; (void)thiz;
    if (lv < 0.0f) lv = 0.0f;
    if (lv > 1.0f) lv = 1.0f;
    pendingLevel = lv;
    pendingNew = 1;
    level = lv;
}

JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeSetSpeaking(JNIEnv *env, jobject thiz, jfloat lv) {
    (void)env; (void)thiz;
    speaking = lv > 0.0f ? 1.0f : 0.0f;
    speakingActive = lv > 0.0f ? 1 : 0;
}

static void pushSlot(float v) {
    if (v < 0.0f) v = 0.0f;
    if (v > 1.0f) v = 1.0f;
    sig[sigHead] = v;
    sigHead = (sigHead + 1) % NSIG;
}

/* oldest -> newest, so x = 0 on the left is the oldest sample; 5-tap moving average
   so the curves come out round instead of spiky (plain 0..1 amplitude, no centring) */
static void uploadSignal(void) {
    static const float k[5] = {0.10f, 0.20f, 0.40f, 0.20f, 0.10f};
    for (int i = 0; i < NSIG; i++) {
        float acc = 0.0f;
        for (int j = -2; j <= 2; j++) {
            int idx = (sigHead + i + j) % NSIG;
            if (idx < 0) idx += NSIG;
            acc += sig[idx] * k[j + 2];
        }
        int b = (int)(acc * 255.0f + 0.5f);
        if (b < 0) b = 0;
        if (b > 255) b = 255;
        sigBytes[i] = (unsigned char)b;
    }
    glBindTexture(GL_TEXTURE_2D, sigTex);
    glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, NSIG, 1, GL_LUMINANCE, GL_UNSIGNED_BYTE, sigBytes);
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

    timeS += 0.016f;

    smoothLevel += (level - smoothLevel) * (level > smoothLevel ? 0.45f : 0.06f);
    smoothSpeak += (speaking - smoothSpeak) * (speaking > smoothSpeak ? 0.50f : 0.04f);
    speakClock += 0.016f;

    /* one slot every 50 ms: the real sample if one arrived, silence otherwise; if the
       output audio cannot be captured while speaking, a synthetic wobble fills in */
    pushTimer += 0.016f;
    while (pushTimer >= 0.05f) {
        pushTimer -= 0.05f;
        if (pendingNew) {
            pushSlot(pendingLevel);
            pendingNew = 0;
            lastRealAt = timeS;
        } else if (speakingActive && (timeS - lastRealAt) > 0.4f) {
            float wob = 0.55f + 0.45f * sinf(speakClock * 9.0f) * sinf(speakClock * 3.7f);
            pushSlot(0.20f + 0.55f * wob);
        } else {
            pushSlot(0.0f);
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
    glUniform1f(wPx, 2.0f / (float)sceneH);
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
