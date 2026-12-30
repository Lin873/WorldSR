"""Run PhotoResolve's two gap passes and final composite on Mesa without Android."""
import ctypes as c
import os
from pathlib import Path
import re

import numpy as np

os.environ.setdefault("EGL_PLATFORM", "surfaceless")
egl = c.CDLL("libEGL.so.1")
gl = c.CDLL("libGL.so.1")
ptr, integer = c.c_void_p, c.c_int
width, height = 256, 320


def context():
    egl.eglGetDisplay.restype = ptr
    display = ptr(egl.eglGetDisplay(None))
    assert egl.eglInitialize(display, None, None)
    # EGL_ALPHA_SIZE=8, EGL_SURFACE_TYPE=PBUFFER, EGL_RENDERABLE_TYPE=ES2
    attributes = (integer * 7)(0x3021, 8, 0x3033, 1, 0x3040, 4, 0x3038)
    config, count = ptr(), integer()
    assert egl.eglChooseConfig(display, attributes, c.byref(config), 1, c.byref(count))
    assert count.value
    egl.eglCreateContext.restype = egl.eglCreatePbufferSurface.restype = ptr
    version = (integer * 3)(0x3098, 2, 0x3038)
    ctx = ptr(egl.eglCreateContext(display, config, None, version))
    size = (integer * 5)(0x3057, width, 0x3056, height, 0x3038)
    surface = ptr(egl.eglCreatePbufferSurface(display, config, size))
    assert ctx and surface and egl.eglMakeCurrent(display, surface, surface, ctx)


def compile_program(name):
    folder = Path(__file__).resolve().parents[1] / "app/src/main/java/org/worldsr"
    source = (folder / (name + ".java")).read_text()
    program = gl.glCreateProgram()
    ok = integer()
    for stage, kind in [("VERTEX", 0x8B31), ("FRAGMENT", 0x8B30)]:
        block = source.split(f"compile(GL_{stage}_SHADER,", 1)[1].split('")', 1)[0] + '"'
        text = "".join(re.findall(r'"([^"]+)"', block)).encode()
        shader = gl.glCreateShader(kind)
        gl.glShaderSource(shader, 1, c.byref(c.c_char_p(text)), None)
        gl.glCompileShader(shader)
        gl.glGetShaderiv(shader, 0x8B81, c.byref(ok))
        if not ok.value:
            message = c.create_string_buffer(4096)
            gl.glGetShaderInfoLog(shader, len(message), None, message)
            raise AssertionError(message.value)
        gl.glAttachShader(program, shader)
    gl.glLinkProgram(program)
    gl.glGetProgramiv(program, 0x8B82, c.byref(ok))
    assert ok.value, name
    return program


def resolve(data):
    program = compile_program("PhotoResolve")
    gl.glUseProgram(program)
    pos = gl.glGetAttribLocation(program, b"a")
    pixel = gl.glGetUniformLocation(program, b"pixel")
    quad = (c.c_float * 8)(-1, -1, 1, -1, -1, 1, 1, 1)
    gl.glEnableVertexAttribArray(pos)
    gl.glVertexAttribPointer(pos, 2, 0x1406, 0, 0, quad)
    fb, tex = (integer * 2)(), (integer * 2)()
    gl.glGenFramebuffers(2, fb)
    gl.glGenTextures(2, tex)
    target, texture, rgba = 0x8D40, 0x0DE1, 0x1908
    for i in range(2):
        gl.glBindFramebuffer(target, fb[i])
        gl.glBindTexture(texture, tex[i])
        for key, val in [(10241, 9728), (10240, 9728), (10242, 33071), (10243, 33071)]:
            gl.glTexParameteri(texture, key, val)
        gl.glTexImage2D(texture, 0, rgba, width, height, 0, rgba, 0x1401,
                        ptr(data.ctypes.data) if i == 0 else None)
        gl.glFramebufferTexture2D(target, 0x8CE0, texture, tex[i], 0)
        assert gl.glCheckFramebufferStatus(target) == 0x8CD5
    for i, (dx, dy) in enumerate([(1, 0), (0, 1), (0, 0)]):
        gl.glBindFramebuffer(target, 0 if i == 2 else fb[1-i])
        gl.glClear(0x4000)
        gl.glBindTexture(texture, tex[i % 2])
        if i == 2:
            for key in [10241, 10240]:
                gl.glTexParameteri(texture, key, 9729)
        gl.glUniform2f(pixel, c.c_float(dx / width), c.c_float(dy / height))
        gl.glDrawArrays(5, 0, 4)
        assert gl.glGetError() == 0
    out = np.zeros_like(data)
    gl.glReadPixels(0, 0, width, height, rgba, 0x1401, ptr(out.ctypes.data))
    assert gl.glGetError() == 0
    return out


if __name__ == "__main__":
    if not __debug__:
        raise RuntimeError("This test requires enabled assertions")
    context()
    compile_program("TwinRenderer")
    # Alpha encodes eye depth in units of 12/255 m. Zero denotes missing data.
    samples = np.zeros((height, width, 4), np.uint8)
    for y, gap, left, right in [(10, 12, 115, 116), (65, 13, 115, 115),
                                (120, 5, 113, 121), (175, 5, 255, 255)]:
        samples[y:y+32, 80:140] = [40, 80, 50, left]
        samples[y:y+32, 140+gap:211] = [40, 80, 50, right]
    samples[235:310, 120:160] = [19, 21, 35, 113]
    samples[250:262] = samples[280:293] = 0
    out = resolve(samples)
    mask = out[:, :, 3] > 0
    assert mask[20, 80:211].all() and not mask[20, :80].any()
    assert not mask[75, 140:153].any()
    assert not mask[130, 140:145].any() and not mask[185, 140:145].any()
    assert mask[250:262, 140].all() and not mask[280:293, 140].any()
    valid = samples[:, :, 3] > 0
    assert np.array_equal(out[valid, :3], samples[valid, :3])
    print("Shaders, 12/13 px gaps, silhouettes, depth conflicts and measured RGB OK")
