package com.zakponeck.orangeds;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

// Orange DS v2.12: buffers reutilizados por frame; sobre v2.11: presentación por GPU con OpenGL ES 3.0.
//
// Honesto: esto NO es el renderer OpenGL interno de melonDS ni sube la
// resolución interna 3D. Ese renderer del núcleo libretro pide contexto
// GL core 3.1 de escritorio con shaders GLSL 140 (core/src/libretro/
// opengl.cpp y shaders.h, GPU3D_OpenGL_shaders.h), que Android no tiene:
// Android trae OpenGL ES. Portar todos esos shaders a GLES 3.0 sin poder
// probarlo en el teléfono sería fingir. Lo que sí hace esta vista, de
// verdad en la GPU: sube el frame software 1x (256x192 por pantalla) como
// textura y lo escala/filtra con shader (Píxel nítido, Suave, LCD, CRT)
// a los rectángulos de pantalla que ya calcula GameView, con el escalado
// de presentación 1x/2x/3x como filtrado de textura. Si el contexto ES 3.0
// falla, failed() avisa y EmulatorActivity vuelve al Canvas de siempre.
final class GlPresentationView extends GLSurfaceView {
    private static final String TAG = "OrangeDS-GL";

    /** Estado que la actividad entrega a la vista cada frame. */
    interface FrameSource {
        /** Copia los píxeles del frame actual; devuelve {w,h} o null. */
        int[] copyFramePixels(int[] reuse);
        /** Rectángulos destino en píxeles de la vista (1 o 2 pantallas). */
        Rect[] screenRects();
        /** Mitades fuente {topHalf,bottomHalf} o null = frame completo. */
        int[] sourceHalves();
        int filter();           // 0 píxel, 1 suave, 2 LCD, 3 CRT, 4 nitidez HD, 5 HD Suave+, 6 HD Bordes
        int presentationScale();// 1..4 (legado)
        int presentationMode(); // v2.30: 0 Original, 1 480p, 2 720p, 3 1080p suave
    }

    private final RendererImpl renderer;
    private volatile boolean failed = false;
    private final float clearR, clearG, clearB;

    GlPresentationView(Context ctx, FrameSource source, int clearColor) {
        super(ctx);
        clearR = android.graphics.Color.red(clearColor) / 255f;
        clearG = android.graphics.Color.green(clearColor) / 255f;
        clearB = android.graphics.Color.blue(clearColor) / 255f;
        setEGLContextClientVersion(3);
        setEGLConfigChooser(8, 8, 8, 0, 0, 0);
        renderer = new RendererImpl(source);
        setRenderer(renderer);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
        setPreserveEGLContextOnPause(true);
    }

    boolean failed() { return failed; }

    private static final String VERT =
            "#version 300 es\n"
            + "layout(location=0) in vec2 aPos;\n"
            + "layout(location=1) in vec2 aUv;\n"
            + "out vec2 vUv;\n"
            + "void main(){ vUv=aUv; gl_Position=vec4(aPos,0.0,1.0); }\n";

    // Filtros reales en shader sobre el frame 1x:
    // 0 Píxel nítido: muestreo nearest (textura NEAREST).
    // 1 Suave: muestreo lineal (textura LINEAR).
    // 2 LCD: rejilla RGB vertical + líneas horizontales suaves.
    // 3 CRT: scanlines + viñeta + leve curvatura de brillo en bordes.
    private static final String FRAG =
            "#version 300 es\n"
            + "precision mediump float;\n"
            + "uniform sampler2D uTex;\n"
            + "uniform int uFilter;\n"
            + "uniform vec2 uSrcSize;\n"
            + "uniform vec2 uDstSize;\n"
            + "uniform vec2 uTexSize;\n"
            + "in vec2 vUv;\n"
            + "out vec4 oColor;\n"
            + "void main(){\n"
            + "  vec2 uv = vUv;\n"
            + "  if (uFilter == 6) {\n"
            + "    vec2 pos = vUv * uTexSize - 0.5;\n"
            + "    vec2 base = floor(pos); vec2 frac = pos - base;\n"
            + "    vec2 ratio = max(uDstSize / uSrcSize, vec2(1.0));\n"
            + "    vec2 sharp = clamp((frac - 0.5) * ratio + 0.5, 0.0, 1.0);\n"
            + "    uv = (base + 0.5 + sharp) / uTexSize;\n"
            + "  }\n"
            + "  vec3 c = texture(uTex, uv).rgb;\n"
            + "  if (uFilter == 6) {\n"
            + "    vec2 px = 1.0 / uTexSize;\n"
            + "    vec3 blur = (texture(uTex, uv + vec2(px.x,0.0)).rgb\n"
            + "      + texture(uTex, uv - vec2(px.x,0.0)).rgb\n"
            + "      + texture(uTex, uv + vec2(0.0,px.y)).rgb\n"
            + "      + texture(uTex, uv - vec2(0.0,px.y)).rgb) * 0.25;\n"
            + "    float edge = clamp(length(c - blur) * 2.4, 0.0, 1.0);\n"
            + "    c = clamp(c + (c - blur) * (0.35 + 0.45 * edge), 0.0, 1.0);\n"
            + "  }\n"
            + "  if (uFilter == 4) {\n"
            + "    vec2 px = 1.0 / uSrcSize;\n"
            + "    vec3 blur = (texture(uTex, vUv + vec2(px.x,0.0)).rgb\n"
            + "      + texture(uTex, vUv - vec2(px.x,0.0)).rgb\n"
            + "      + texture(uTex, vUv + vec2(0.0,px.y)).rgb\n"
            + "      + texture(uTex, vUv - vec2(0.0,px.y)).rgb) * 0.25;\n"
            + "    c = clamp(c + (c - blur) * 0.85, 0.0, 1.0);\n"
            + "  }\n"
            + "  if (uFilter == 5) {\n"
            + "    vec2 px = 1.0 / uSrcSize;\n"
            + "    vec3 n = texture(uTex, vUv + vec2(px.x,0.0)).rgb\n"
            + "      + texture(uTex, vUv - vec2(px.x,0.0)).rgb\n"
            + "      + texture(uTex, vUv + vec2(0.0,px.y)).rgb\n"
            + "      + texture(uTex, vUv - vec2(0.0,px.y)).rgb;\n"
            + "    vec3 soft = (c * 4.0 + n) / 8.0;\n"
            + "    float edge = length(c - n * 0.25);\n"
            + "    c = mix(soft, c, clamp(edge * 2.2, 0.0, 1.0));\n"
            + "    c = clamp(c * 1.04, 0.0, 1.0);\n"
            + "  }\n"
            + "  if (uFilter == 2) {\n"
            + "    vec2 g = fract(vUv * uSrcSize);\n"
            + "    float grid = 0.82 + 0.18 * smoothstep(0.0, 0.35, min(g.x, g.y));\n"
            + "    float sub = fract(vUv.x * uDstSize.x / 3.0);\n"
            + "    vec3 tint = vec3(sub < 0.33 ? 1.06 : 0.94,\n"
            + "                     (sub >= 0.33 && sub < 0.66) ? 1.06 : 0.94,\n"
            + "                     sub >= 0.66 ? 1.06 : 0.94);\n"
            + "    c *= grid * tint;\n"
            + "  } else if (uFilter == 3) {\n"
            + "    float scan = 0.78 + 0.22 * sin(vUv.y * uSrcSize.y * 3.14159265);\n"
            + "    vec2 d = vUv - 0.5;\n"
            + "    float vig = 1.0 - dot(d, d) * 0.55;\n"
            + "    c *= scan * vig * 1.08;\n"
            + "  }\n"
            + "  oColor = vec4(c, 1.0);\n"
            + "}\n";

    private final class RendererImpl implements GLSurfaceView.Renderer {
        private final FrameSource source;
        private int program = 0, texture = 0, vao = 0, vbo = 0;
        private int uTex, uFilter, uSrcSize, uDstSize, uTexSize;
        private int viewW = 1, viewH = 1;
        private int texW = 0, texH = 0, lastFilter = -1;
        private int[] pixels = new int[1024 * 512];
        // v2.12: reutilizados; antes IntBuffer.wrap y float[24] por frame.
        private final IntBuffer pixelBuf = IntBuffer.wrap(pixels);
        private final float[] quad = new float[24];
        private final FloatBuffer verts = ByteBuffer
                .allocateDirect(6 * 4 * 4).order(ByteOrder.nativeOrder())
                .asFloatBuffer();

        RendererImpl(FrameSource source) { this.source = source; }

        private int compile(int type, String src) {
            int sh = GLES30.glCreateShader(type);
            GLES30.glShaderSource(sh, src);
            GLES30.glCompileShader(sh);
            int[] ok = new int[1];
            GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) {
                Log.e(TAG, "shader: " + GLES30.glGetShaderInfoLog(sh));
                GLES30.glDeleteShader(sh);
                return 0;
            }
            return sh;
        }

        @Override public void onSurfaceCreated(GL10 gl, EGLConfig cfg) {
            try {
                int vs = compile(GLES30.GL_VERTEX_SHADER, VERT);
                int fs = compile(GLES30.GL_FRAGMENT_SHADER, FRAG);
                if (vs == 0 || fs == 0) { failed = true; return; }
                program = GLES30.glCreateProgram();
                GLES30.glAttachShader(program, vs);
                GLES30.glAttachShader(program, fs);
                GLES30.glLinkProgram(program);
                int[] ok = new int[1];
                GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0);
                if (ok[0] == 0) {
                    Log.e(TAG, "link: " + GLES30.glGetProgramInfoLog(program));
                    failed = true;
                    return;
                }
                uTex = GLES30.glGetUniformLocation(program, "uTex");
                uFilter = GLES30.glGetUniformLocation(program, "uFilter");
                uSrcSize = GLES30.glGetUniformLocation(program, "uSrcSize");
                uDstSize = GLES30.glGetUniformLocation(program, "uDstSize");
                uTexSize = GLES30.glGetUniformLocation(program, "uTexSize");
                int[] ids = new int[1];
                GLES30.glGenTextures(1, ids, 0);
                texture = ids[0];
                GLES30.glGenVertexArrays(1, ids, 0);
                vao = ids[0];
                GLES30.glGenBuffers(1, ids, 0);
                vbo = ids[0];
                texW = texH = 0;
                lastFilter = -1;
                failed = false;
            } catch (Throwable t) {
                Log.e(TAG, "onSurfaceCreated", t);
                failed = true;
            }
        }

        @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
            viewW = Math.max(1, w);
            viewH = Math.max(1, h);
            GLES30.glViewport(0, 0, viewW, viewH);
        }

        @Override public void onDrawFrame(GL10 gl) {
            // Fondo igual al de GameView para que no se note el cambio.
            GLES30.glClearColor(clearR, clearG, clearB, 1f);
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
            if (failed || program == 0) return;
            try {
                int[] wh = source.copyFramePixels(pixels);
                if (wh == null || wh[0] <= 0 || wh[1] <= 0) return;
                int fw = wh[0], fh = wh[1];
                if (pixels.length < fw * fh) return; // copyFramePixels ya acota
                int filter = source.filter();
                int filterKey = filter * 100
                        + source.presentationScale() * 10
                        + source.presentationMode();
                GLES30.glUseProgram(program);
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
                if (filterKey != lastFilter) {
                    // Píxel/LCD/CRT nítidos; Suave, escalado legado y
                    // resolución de presentación 480p/720p/1080p lineal
                    // (la GPU escala el frame 1x al rectángulo destino;
                    // no es resolución interna).
                    boolean linear = filter == 1 || filter == 4
                            || filter == 6 || source.presentationScale() > 1
                            || source.presentationMode() > 0;
                    int mode = linear ? GLES30.GL_LINEAR : GLES30.GL_NEAREST;
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,
                            GLES30.GL_TEXTURE_MIN_FILTER, mode);
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,
                            GLES30.GL_TEXTURE_MAG_FILTER, mode);
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,
                            GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D,
                            GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
                    lastFilter = filterKey;
                }
                // Bitmap ARGB -> RGBA para GL: se intercambian R y B en el
                // buffer reutilizable (el frame ya viene RGBA del puente,
                // pero Bitmap.getPixels entrega ARGB).
                for (int i = 0, n = fw * fh; i < n; i++) {
                    int p = pixels[i];
                    pixels[i] = (p & 0xFF00FF00)
                            | ((p & 0x00FF0000) >> 16)
                            | ((p & 0x000000FF) << 16);
                }
                IntBuffer buf = pixelBuf;
                buf.position(0);
                buf.limit(fw * fh);
                if (fw != texW || fh != texH) {
                    GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0,
                            GLES30.GL_RGBA, fw, fh, 0,
                            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf);
                    texW = fw; texH = fh;
                } else {
                    GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0,
                            fw, fh, GLES30.GL_RGBA,
                            GLES30.GL_UNSIGNED_BYTE, buf);
                }
                GLES30.glUniform1i(uTex, 0);
                GLES30.glUniform1i(uFilter, filter);
                Rect[] rects = source.screenRects();
                int[] halves = source.sourceHalves();
                if (rects == null) return;
                GLES30.glBindVertexArray(vao);
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo);
                GLES30.glEnableVertexAttribArray(0);
                GLES30.glEnableVertexAttribArray(1);
                GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false,
                        16, 0);
                GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false,
                        16, 8);
                for (int i = 0; i < rects.length; i++) {
                    Rect dst = rects[i];
                    if (dst == null || dst.width() <= 0 || dst.height() <= 0)
                        continue;
                    float v0 = 0f, v1 = 1f, srcH = fh;
                    if (halves != null && i < halves.length) {
                        v0 = halves[i] * 0.5f;
                        v1 = v0 + 0.5f;
                        srcH = fh / 2f;
                    }
                    GLES30.glUniform2f(uSrcSize, fw, srcH);
                    GLES30.glUniform2f(uDstSize, dst.width(), dst.height());
                    GLES30.glUniform2f(uTexSize, fw, fh);
                    float x0 = dst.left * 2f / viewW - 1f;
                    float x1 = dst.right * 2f / viewW - 1f;
                    float y0 = 1f - dst.bottom * 2f / viewH;
                    float y1 = 1f - dst.top * 2f / viewH;
                    float[] v = quad;
                    v[0] = x0; v[1] = y0; v[2] = 0f; v[3] = v1;
                    v[4] = x1; v[5] = y0; v[6] = 1f; v[7] = v1;
                    v[8] = x0; v[9] = y1; v[10] = 0f; v[11] = v0;
                    v[12] = x0; v[13] = y1; v[14] = 0f; v[15] = v0;
                    v[16] = x1; v[17] = y0; v[18] = 1f; v[19] = v1;
                    v[20] = x1; v[21] = y1; v[22] = 1f; v[23] = v0;
                    verts.clear();
                    verts.put(v);
                    verts.flip();
                    GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER,
                            v.length * 4, verts, GLES30.GL_DYNAMIC_DRAW);
                    GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6);
                }
                GLES30.glDisableVertexAttribArray(0);
                GLES30.glDisableVertexAttribArray(1);
            } catch (Throwable t) {
                Log.e(TAG, "onDrawFrame", t);
                failed = true;
            }
        }
    }

    /** Bitmap destino de copyFramePixels: reutiliza los arreglos dados. */
    static int[] pixelsFrom(Bitmap bmp, int w, int h, int[] reuse,
                            int[] whOut) {
        if (bmp == null || w <= 0 || h <= 0) return null;
        w = Math.min(w, bmp.getWidth());
        h = Math.min(h, bmp.getHeight());
        if (reuse == null || reuse.length < w * h) return null;
        bmp.getPixels(reuse, 0, w, 0, 0, w, h);
        whOut[0] = w;
        whOut[1] = h;
        return whOut;
    }
}
