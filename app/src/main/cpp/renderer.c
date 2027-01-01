#include <jni.h>
#include <GLES2/gl2.h>
#include <EGL/egl.h>
#include <math.h>
#include <android/log.h>

#define LOG_TAG "MongoIA"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

static GLuint program = 0;
static GLuint quadVbo = 0;
static GLint aPos = -1;
static GLint uTime = -1;
static GLint uLevel = -1;
static GLint uShrink = -1;
static float smoothLevel = 0.0f;
static float prevSmooth = 0.0f;
static float shrink = 0.0f;
static GLint uAspect = -1;
static GLint uTrail = -1;
static GLint uTrailAge = -1;
static GLint uAccum = -1;

static int viewW = 1, viewH = 1;
static float level = 0.0f;
static float timeS = 0.0f;

/* trail points (max 8) */
#define NTRAIL 8
static float trail[NTRAIL * 2];
static float trailAge[NTRAIL];
static int trailIdx = 0;
static float trailTimer = 0.0f;

/* accumulation framebuffer */
static GLuint accumTex = 0, accumFbo = 0;
static GLuint accumTex2 = 0, accumFbo2 = 0;
static int accumW = 0, accumH = 0;
static int accumValid = 0;

static const char *VS =
    "attribute vec2 aPos;\n"
    "varying vec2 vUv;\n"
    "void main() {\n"
    "  vUv = aPos * 0.5 + 0.5;\n"
    "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
    "}\n";

static const char *FS =
    "precision highp float;\n"
    "uniform float uTime;\n"
    "uniform float uLevel;\n"
    "uniform float uShrink;\n"
    "uniform float uAspect;\n"
    "uniform vec2 uTrail[8];\n"
    "uniform float uTrailAge[8];\n"
    "uniform sampler2D uAccum;\n"
    "varying vec2 vUv;\n"
    "\n"
    "void main() {\n"

    "  float t = uTime;\n"
    "  vec2 p = (vUv - 0.5) * vec2(uAspect, 1.0);\n"
    "\n"
    "  /* radial water ripples from the trail points */\n"
    "  float ripple = 0.0;\n"
    "  for (int i = 0; i < 8; i++) {\n"
    "    float age = uTrailAge[i];\n"
    "    if (age < 0.0 || age > 4.0) continue;\n"
    "    float dd = distance(p, uTrail[i]);\n"
    "    float w = sin(dd * 40.0 - age * 8.0) * exp(-dd * 4.0) * exp(-age * 1.2);\n"
    "    ripple += w;\n"
    "  }\n"
    "  ripple *= 0.02;\n"
    "\n"
    "  /* smooth deformation of the plane */\n"
    "  vec2 q = p + vec2(sin(p.y * 6.0 + t * 0.7), cos(p.x * 5.0 + t * 0.9)) * 0.015;\n"
    "  q += ripple * vec2(1.0, 0.6);\n"
    "\n"
    "  float pulse = 1.0 + uLevel * 0.9;\n"
    "  q /= pulse;\n"
    "  q += vec2(sin(t * 23.0), cos(t * 19.0)) * uLevel * 0.02;\n"
    "  q *= 2.2;\n"
    "\n"
    "  /* radius and angle in NON-rotating coordinates */\n"
    "  float rad = length(q);\n"
    "  float ang = atan(q.y, q.x);\n"
    "\n"
    "  /* the circle turns into a star with sound */\n"
    "  float star = 0.32\n"
    "             + uLevel * 0.16 * cos(ang * 5.0 - t * 2.0)\n"
    "             + uLevel * 0.06 * cos(ang * 3.0 + t * 1.3);\n"
    "  float d = rad - star;\n"
    "\n"
    "  /* outer holographic ring */\n"
    "  float ringR = 0.44;\n"
    "  float ring = abs(rad - ringR) - 0.008;\n"
    "  float ring2 = abs(rad - ringR - 0.035) - 0.003;\n"
    "  float dRing = min(ring, ring2);\n"
    "\n"
    "  /* centred wave line (horizon) with multiple harmonics */\n"
    "  float amp = 0.015 + uLevel * 0.06;\n"
    "  float ys = q.y - (sin(q.x * 5.0 + t * 1.0) * amp\n"
    "                  + sin(q.x * 11.0 - t * 1.7) * amp * 0.45\n"
    "                   + sin(q.x * 19.0 + t * 2.3) * amp * 0.22);\n"
    "  float wave = abs(ys) - 0.0035;\n"
    "  wave = max(wave, -d - 0.004);\n"
    "  d = min(d, wave);\n"
    "  float dFig = d;\n"
    "  d = min(d, dRing);\n"
    "\n"
    "  float glow = exp(-max(d, 0.0) * 8.0) * 0.6;\n"
    "  float edge = smoothstep(0.02, 0.0, abs(d));\n"
    "  float fill = smoothstep(0.005, -0.005, dFig);\n"
    "\n"
    "  /* whitish and bluish palette, the hue changes over time */\n"
    "  vec3 colA = vec3(0.75, 0.95, 1.0);\n"
    "  vec3 colB = vec3(0.10, 0.45, 1.0);\n"
    "  vec3 colC = vec3(0.35, 0.85, 1.0);\n"
    "  float g = clamp(q.y * 0.5 + 0.5, 0.0, 1.0);\n"
    "  vec3 fillCol = mix(colA, colB, g);\n"
    "  fillCol = mix(fillCol, colC, 0.25 + 0.25 * sin(t * 0.35));\n"
    "  fillCol *= 0.55;\n"
    "\n"
    "  vec3 recCol = vec3(1.0, 0.75, 0.75);\n"
    "  fillCol = mix(fillCol, recCol, uLevel * 0.25);\n"
    "\n"
    "  vec3 bg = vec3(0.0, 0.0, 0.0);\n"
    "  bg += ripple * 2.0 * vec3(0.3, 0.45, 0.8);\n"
    "\n"
    "  vec4 acc = texture2D(uAccum, vUv);\n"
    "  float newTrail = max(0.0, ripple) * 8.0 + glow * 0.12;\n"
    "  float accVal = max(acc.r * 0.985, newTrail);\n"
    "\n"
    "  float shrinkGlow = exp(-max(d, 0.0) * 9.0) * uShrink;\n"
    "  vec3 col = bg;\n"
    "  col += vec3(0.5, 0.7, 1.0) * shrinkGlow * 0.18;\n"
    "  col += fillCol * fill * 1.0;\n"
    "  col += fillCol * glow * 0.15;\n"
    "  col += vec3(0.85, 0.92, 1.0) * edge * 0.35;\n"
    "  col += vec3(0.4, 0.6, 1.0) * accVal * 0.5;\n"
    "\n"
    "  gl_FragColor = vec4(col, 1.0);\n"
    "}\n";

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

static void makeAccumTargets(int w, int h) {
    if (accumW == w && accumH == h && accumFbo != 0) return;
    if (accumTex) glDeleteTextures(1, &accumTex);
    if (accumTex2) glDeleteTextures(1, &accumTex2);
    if (accumFbo) glDeleteFramebuffers(1, &accumFbo);
    if (accumFbo2) glDeleteFramebuffers(1, &accumFbo2);

    accumW = w; accumH = h;

    glGenTextures(1, &accumTex);
    glBindTexture(GL_TEXTURE_2D, accumTex);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, NULL);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

    glGenFramebuffers(1, &accumFbo);
    glBindFramebuffer(GL_FRAMEBUFFER, accumFbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, accumTex, 0);

    glGenTextures(1, &accumTex2);
    glBindTexture(GL_TEXTURE_2D, accumTex2);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, NULL);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

    glGenFramebuffers(1, &accumFbo2);
    glBindFramebuffer(GL_FRAMEBUFFER, accumFbo2);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, accumTex2, 0);

    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    accumValid = 0;
}

static void initGL(void) {
    GLuint vs = compile(GL_VERTEX_SHADER, VS);
    GLuint fs = compile(GL_FRAGMENT_SHADER, FS);
    program = glCreateProgram();
    glAttachShader(program, vs);
    glAttachShader(program, fs);
    glLinkProgram(program);
    GLint linked = 0;
    glGetProgramiv(program, GL_LINK_STATUS, &linked);
    if (!linked) {
        char log[512];
        glGetProgramInfoLog(program, 512, NULL, log);
        LOGI("Link error: %s", log);
        program = 0;
        return;
    }
    glDeleteShader(vs);
    glDeleteShader(fs);

    aPos = glGetAttribLocation(program, "aPos");
    uTime = glGetUniformLocation(program, "uTime");
    uLevel = glGetUniformLocation(program, "uLevel");
    uShrink = glGetUniformLocation(program, "uShrink");
    uAspect = glGetUniformLocation(program, "uAspect");
    uTrail = glGetUniformLocation(program, "uTrail");
    uTrailAge = glGetUniformLocation(program, "uTrailAge");
    uAccum = glGetUniformLocation(program, "uAccum");

    static const GLfloat quad[] = {
        -1.0f, -1.0f,
         1.0f, -1.0f,
        -1.0f,  1.0f,
         1.0f,  1.0f
    };
    glGenBuffers(1, &quadVbo);
    glBindBuffer(GL_ARRAY_BUFFER, quadVbo);
    glBufferData(GL_ARRAY_BUFFER, sizeof(quad), quad, GL_STATIC_DRAW);

    for (int i = 0; i < NTRAIL; i++) { trail[i * 2] = 0.0f; trail[i * 2 + 1] = 0.0f; trailAge[i] = -1.0f; }

    glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_CULL_FACE);
    glDisable(GL_BLEND);
    LOGI("OpenGL initialized: %s", (const char *)glGetString(GL_VERSION));
}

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
    makeAccumTargets(viewW / 2 > 0 ? viewW / 2 : 1, viewH / 2 > 0 ? viewH / 2 : 1);
}

JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeSetRecording(JNIEnv *env, jobject thiz, jfloat lv) {
    (void)env; (void)thiz;
    if (lv < 0.0f) lv = 0.0f;
    if (lv > 1.0f) lv = 1.0f;
    level = lv;
}

static void drawQuad(void) {
    glBindBuffer(GL_ARRAY_BUFFER, quadVbo);
    glEnableVertexAttribArray(aPos);
    glVertexAttribPointer(aPos, 2, GL_FLOAT, GL_FALSE, 0, 0);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glDisableVertexAttribArray(aPos);
}

JNIEXPORT void JNICALL
Java_com_mongoia_app_GLRenderer_nativeDraw(JNIEnv *env, jobject thiz) {
    (void)env; (void)thiz;
    if (program == 0) return;

    timeS += 0.016f;

    /* smooth the sound level: rises fast, falls slower (leaves a trail) */
    float target = level;
    if (target > smoothLevel) {
        smoothLevel += (target - smoothLevel) * 0.45f;   /* rises fast */
    } else {
        smoothLevel += (target - smoothLevel) * 0.06f;   /* falls slowly */
    }
    float delta = prevSmooth - smoothLevel;
    if (delta > 0.0f) {
        shrink = fminf(1.0f, shrink + delta * 2.5f);     /* it shrank -> trail */
    } else {
        shrink *= 0.90f;                                 /* the trail fades */
    }
    prevSmooth = smoothLevel;

    /* inject a trail point every ~0.25s along an orbit */
    trailTimer += 0.016f;
    if (trailTimer > 0.25f) {
        trailTimer = 0.0f;
        int i = trailIdx % NTRAIL;
        float ang = timeS * 1.2f;
        trail[i * 2] = cosf(ang) * 0.30f;
        trail[i * 2 + 1] = sinf(ang) * 0.30f;
        trailAge[i] = 0.0f;
        trailIdx++;
    }
    for (int i = 0; i < NTRAIL; i++) {
        if (trailAge[i] >= 0.0f) trailAge[i] += 0.016f;
    }

    if (accumFbo == 0) return;

    /* --- pass 1: update the accumulation buffer (half resolution) --- */
    glBindFramebuffer(GL_FRAMEBUFFER, accumFbo2);
    glViewport(0, 0, accumW, accumH);
    glUseProgram(program);
    glUniform1f(uTime, timeS);
    glUniform1f(uLevel, smoothLevel);
    glUniform1f(uShrink, shrink);
    glUniform1f(uAspect, (float)viewW / (float)viewH);
    glUniform2fv(uTrail, NTRAIL, trail);
    glUniform1fv(uTrailAge, NTRAIL, trailAge);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, accumValid ? accumTex : accumTex2);
    glUniform1i(uAccum, 0);
    drawQuad();

    /* swap the textures */
    GLuint tmpTex = accumTex; accumTex = accumTex2; accumTex2 = tmpTex;
    GLuint tmpFbo = accumFbo; accumFbo = accumFbo2; accumFbo2 = tmpFbo;
    accumValid = 1;

    /* --- pass 2: screen --- */
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glViewport(0, 0, viewW, viewH);
    glUseProgram(program);
    glUniform1f(uTime, timeS);
    glUniform1f(uLevel, smoothLevel);
    glUniform1f(uShrink, shrink);
    glUniform1f(uAspect, (float)viewW / (float)viewH);
    glUniform2fv(uTrail, NTRAIL, trail);
    glUniform1fv(uTrailAge, NTRAIL, trailAge);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, accumTex);
    glUniform1i(uAccum, 0);
    drawQuad();
}
