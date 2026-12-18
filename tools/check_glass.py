#!/usr/bin/env python3
"""Run the packaged GLSL on synthetic stripes using EGL/GLES 3, without Android.
Optional argument: path to the original Lumen project for a pixel comparison.
Linux dependencies: libEGL.so.1, libGLESv2.so.2, Python 3 and NumPy.
"""
import ctypes as ct
import os
from pathlib import Path
import sys

import numpy as np

os.environ.setdefault('EGL_PLATFORM', 'surfaceless')
egl = ct.CDLL('libEGL.so.1')
gl = ct.CDLL('libGLESv2.so.2')
I, F, P = ct.c_int, ct.c_float, ct.c_void_p
W, H = 320, 480
SHADERS = Path('core/rendering/src/main/assets/shaders')
PROJECT = Path(__file__).resolve().parents[1]


def ints(*values):
    return (I * len(values))(*values)


def floats(*values):
    return (F * len(values))(*values)


def init():
    for getter in (egl.eglGetDisplay, egl.eglCreatePbufferSurface, egl.eglCreateContext):
        getter.restype = P
    display = P(egl.eglGetDisplay(0))
    assert egl.eglInitialize(display, None, None)
    config, count = P(), I()
    attrs = ints(0x3033, 1, 0x3040, 64, 0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3021, 8, 0x3038)
    assert egl.eglChooseConfig(display, attrs, ct.byref(config), 1, ct.byref(count)) and count.value
    surface = P(egl.eglCreatePbufferSurface(display, config, ints(0x3057, W, 0x3056, H, 0x3038)))
    context = P(egl.eglCreateContext(display, config, None, ints(0x3098, 3, 0x3038)))
    assert egl.eglMakeCurrent(display, surface, surface, context)
    gl.glGetString.restype = ct.c_char_p
    print(gl.glGetString(0x1F02).decode(), gl.glGetString(0x1F01).decode())
    gl.glViewport(0, 0, W, H)
    vertices = floats(-1,-1,0,0, 1,-1,1,0, -1,1,0,1, 1,1,1,1)
    buf = I()
    gl.glGenBuffers(1, ct.byref(buf))
    gl.glBindBuffer(0x8892, buf)
    gl.glBufferData(0x8892, ct.c_ssize_t(ct.sizeof(vertices)), vertices, 0x88E4)
    for a in (0, 1):
        gl.glEnableVertexAttribArray(a)
        gl.glVertexAttribPointer(a, 2, 0x1406, 0, 16, P(8 * a))


def program(root, fragment="composite.frag", heavy=False):
    prog = gl.glCreateProgram()
    log, ok = ct.create_string_buffer(8192), I()
    for kind, filename in [(0x8B31, 'quad.vert'), (0x8B30, fragment)]:
        source = ct.c_char_p(b'#version 300 es\n' + (b"#define HEAVY 1\n" if heavy else b"") +
            (root / SHADERS / filename).read_bytes().replace(b"INPUT_SAMPLER",b"sampler2D"))
        shader = gl.glCreateShader(kind)
        gl.glShaderSource(shader, 1, ct.byref(source), None)
        gl.glCompileShader(shader)
        gl.glGetShaderiv(shader, 0x8B81, ct.byref(ok))
        gl.glGetShaderInfoLog(shader, len(log), None, log)
        assert ok.value, log.value
        gl.glAttachShader(prog, shader)
        gl.glDeleteShader(shader)
    gl.glBindAttribLocation(prog, 0, b'aPosition')
    gl.glBindAttribLocation(prog, 1, b'aTexCoord')
    gl.glLinkProgram(prog)
    gl.glGetProgramiv(prog, 0x8B82, ct.byref(ok))
    gl.glGetProgramInfoLog(prog, len(log), None, log)
    assert ok.value, log.value
    return prog


def texture(unit, pixels):
    name = I()
    gl.glGenTextures(1, ct.byref(name))
    gl.glActiveTexture(0x84C0 + unit)
    gl.glBindTexture(0x0DE1, name)
    for key, value in [(0x2800,0x2601),(0x2801,0x2601),(0x2802,0x812F),(0x2803,0x812F)]:
        gl.glTexParameteri(0x0DE1, key, value)
    pixels = np.ascontiguousarray(pixels[::-1], dtype=np.uint8)
    gl.glTexImage2D(0x0DE1, 0, 0x8058, pixels.shape[1], pixels.shape[0], 0, 0x1908, 0x1401, P(pixels.ctypes.data))


def render(prog, batches, reference=False, clarity=.62, preview=(0,0,W,H), clip=None, strength=.45, profile=None, adaptive=False):
    gl.glUseProgram(prog)
    def loc(name):
        return gl.glGetUniformLocation(prog, name.encode())
    if not reference:
        for name, values in zip(("uLens","uBevel","uTone","uLight","uFrom"),profile or [(0,0,0,0)]):
            gl.glUniform4fv(loc(name),1,floats(*values))
    for unit, name in enumerate(['uScene','uBlur']):
        gl.glUniform1i(loc(name), unit)
    for name, value in [('uDensity',1),('uRefraction',1),('uMerge',6),('uAmbientDim',.42),
                        ('uAdaptiveGlass',float(adaptive)), ('uGlassOpacity',clarity),('uReflectivity',strength)]:
        gl.glUniform1f(loc(name), F(value))
    gl.glUniform2f(loc('uResolution'), F(W), F(H))
    gl.glUniform2f(loc('uSceneTexel'), F(1/W), F(1/H))
    gl.glUniform4fv(loc('uPreviewRect'), 1, floats(*preview))
    gl.glUniform4fv(loc('uGlassTint'), 1, floats(.157,.157,.157,.28))
    gl.glDisable(0x0BE2)
    gl.glDisable(0x0C11)
    for batch in (batches if reference else [[]] + batches):
        assert len(batch) <= 10
        if batch:
            gl.glUniform4fv(loc('uRects[0]'), len(batch), floats(*(v for rect in batch for v in rect[:4])))
            gl.glUniform1fv(loc('uRadii[0]'), len(batch), floats(*(rect[4] for rect in batch)))
            if not reference:
                gl.glEnable(0x0BE2)
                gl.glBlendFunc(1, 0x0303)
                x0,y0,x1,y1 = clip or (min(r[0] for r in batch)-28, min(r[1] for r in batch)-28,
                                      max(r[0]+r[2] for r in batch)+28, max(r[1]+r[3] for r in batch)+28)
                gl.glEnable(0x0C11)
                gl.glScissor(x0,H-y1,x1-x0,y1-y0)
        gl.glUniform1i(loc('uRectCount'), len(batch))
        gl.glDrawArrays(5,0,4)
    pixels = np.empty((H,W,4),dtype=np.uint8)
    gl.glReadPixels(0,0,W,H,0x1908,0x1401,P(pixels.ctypes.data))
    assert gl.glGetError() == 0
    assert pixels[:,:,3].min() == 255, 'surface must remain opaque'
    return pixels[::-1,:,:3].astype(np.int16)


def check():
    init()
    y, x = np.indices((H,W))
    stripe = ((x+2*y)//8 % 2)*112
    scene = np.stack((60+stripe, 65+(x//7%2)*95, 90+(y//9%2)*100, x*0+255), axis=-1)
    texture(0, scene)
    texture(1, scene.reshape(H//16,16,W//16,16,4).mean(axis=(1,3)))
    for heavy in [False, True]:
        gl.glDeleteProgram(program(PROJECT,"grade.frag",heavy))
    new = program(PROJECT)
    plain = render(new, [])
    assert np.abs(plain - scene[:,:,:3]).max() <= 1
    boxes = [(27,42,116,36,18), (191,40,40,40,20), (249,40,40,40,20),
             (18,110,284,152,26), (23,305,274,52,26), (37,392,54,54,14), (218,392,50,50,25)]
    fixed = render(new, [boxes])
    bright = np.full_like(scene,255)
    texture(0, bright)
    texture(1, bright)
    a = render(new,[boxes])
    b = render(new,[boxes],adaptive=True)
    assert b[60,84].mean() < a[60,84].mean()-20
    assert np.array_equal(a[3,3],b[3,3])
    texture(0,scene)
    texture(1,scene.reshape(H//16,16,W//16,16,4).mean(axis=(1,3)))
    print("Bright controls adaptive contrast and untouched background: OK")
    defaults = [(1,.62,0,1),(12,1,1,1),(1,1,1,0),(1,np.pi/4,0,0),(0,0,0,0)]
    classic = render(new,[boxes],profile=defaults)
    assert np.abs(classic-fixed).max() <= 1
    for index, param in enumerate([(1,.90,.85,1.7),(21,3,.1,2),(.45,.72,.80,1),(0,0,1,1),(.7,.1,.8,.65)]):
        profile = defaults.copy()
        profile[index]=param
        changed = render(new,[boxes],profile=profile)
        assert np.count_nonzero(changed!=fixed)>100
        assert np.array_equal(changed[:4],fixed[:4])
    assert np.array_equal(render(new,[boxes]),fixed)
    print("Custom optics, bevel, tone, highlights, tint and reset: OK")
    if len(sys.argv) == 2:
        author = program(Path(sys.argv[1]))
        original = render(author, [boxes], reference=True)
        diff = np.abs(fixed - original)
        print(f'Full preview / 7 shapes: mean |delta| {diff.mean():.5f}/255, max {diff.max()}/255')
        assert diff.mean() < .2 and diff.max() <= 3
    outer = [[(8,15,304,450,32)],[(15,30,290,420,24)]]
    rows = [[(32+54*col,50+64*row,42,42,21) for col in range(5)] for row in range(6)]
    base, full = render(new, outer), render(new, outer+rows)
    changes = [np.abs(full[t:t+h,l:l+w] - base[t:t+h,l:l+w]).mean() for row in rows for l,t,w,h,_ in row]
    print(f'Nested controls / 30 buttons: min change {min(changes):.2f}/255')
    assert min(changes) > 3
    assert np.array_equal(full[:15], base[:15])
    clipped = render(new, [[(50,80,68,68,34)]], clip=(50,113,118,148))
    assert np.array_equal(clipped[:113], plain[:113]) and not np.array_equal(clipped[113:], plain[113:])
    print('Scroll clip and opaque output: OK')
    edge = (x > 21) & (x < 285) & (y >= 305) & (y < 311)
    change = np.abs(fixed - render(new, [boxes], strength=.15))[edge].mean()
    assert change > 3
    print(f'Edge response to refraction strength: {change:.2f}/255')
    assert not np.array_equal(fixed, render(new,[boxes],clarity=1))
    for h in [320,426]:
        preview = (0,(H-h)//2,W,h)
        outside = render(new, [[(80,1,160,24,12)]],preview=preview)
        assert outside[8:18,103:218].std(axis=(0,1)).mean() > 7
    print('Clarity adjustment and letterboxed 1:1 / 4:3 sampling: OK')

    # Keep the blur input constant and turn on a stripe over 10 px inside
    # the lens. Only displacement of sharp scene texels can light the rim.
    signal = np.zeros_like(scene)
    signal[:,:,3] = 255
    texture(0, signal)
    control = render(new, [[boxes[4]]])
    signal[316:327,:,0:3] = 220
    texture(0, signal)
    probe = render(new, [[boxes[4]]])
    rim = (probe[306,130:190] - control[306,130:190]).mean()
    print(f'Inward stripe sampled at upper rim: +{rim:.1f}/255')
    assert rim > 80
    assert np.array_equal(probe[331], control[331])
    assert np.array_equal(probe[303], control[303])


if __name__ == '__main__':
    check()
