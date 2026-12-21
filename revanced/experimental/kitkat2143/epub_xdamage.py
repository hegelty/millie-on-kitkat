"""Optional XDamage capture for a dedicated 24-bit X11 emulator display."""
import ctypes as c
from contextlib import contextmanager
import os
import select
import time


class XImage(c.Structure):
    # Only the prefix needed to validate and copy a ZPixmap.
    _fields_ = [
        ("width", c.c_int), ("height", c.c_int), ("xoffset", c.c_int),
        ("format", c.c_int), ("data", c.c_void_p), ("byte_order", c.c_int),
        ("unit", c.c_int), ("bit_order", c.c_int), ("pad", c.c_int),
        ("depth", c.c_int), ("stride", c.c_int), ("bpp", c.c_int),
        ("red", c.c_ulong), ("green", c.c_ulong), ("blue", c.c_ulong),
    ]


def api(lib, name, result, *args):
    fn = getattr(lib, name)
    fn.restype = result
    fn.argtypes = args
    return fn


@contextmanager
def watch(box):
    """Subscribe to repaints and copy only the supplied book region into RAM."""
    from PIL import Image
    if not os.getenv("DISPLAY", "").startswith(":"):
        raise RuntimeError("XDamage requires a dedicated local X display")
    left, top, right, bottom = box
    w, h = right - left, bottom - top
    x, dx = c.CDLL("libX11.so.6"), c.CDLL("libXdamage.so.1")
    ptr, integer, xid = c.c_void_p, c.c_int, c.c_ulong
    open_display = api(x, "XOpenDisplay", ptr, c.c_char_p)
    close = api(x, "XCloseDisplay", integer, ptr)
    image = api(x, "XGetImage", c.POINTER(XImage), ptr, xid, integer, integer,
                c.c_uint, c.c_uint, xid, integer)
    release = api(x, "XDestroyImage", integer, ptr)
    pending = api(x, "XPending", integer, ptr)
    read_event = api(x, "XNextEvent", integer, ptr, ptr)
    subtract = api(dx, "XDamageSubtract", None, ptr, xid, xid, xid)
    query = api(dx, "XDamageQueryExtension", integer, ptr, ptr, ptr)
    display = open_display(None)
    if not display:
        raise RuntimeError("Cannot open X display")
    try:
        screen = api(x, "XDefaultScreen", integer, ptr)(display)
        width = api(x, "XDisplayWidth", integer, ptr, integer)(display, screen)
        height = api(x, "XDisplayHeight", integer, ptr, integer)(display, screen)
        if not (0 <= left < right <= width and 0 <= top < bottom <= height):
            raise ValueError("Comparison region must fit the display")
        root = api(x, "XDefaultRootWindow", xid, ptr)(display)
        fd = api(x, "XConnectionNumber", integer, ptr)(display)
        base, error = integer(), integer()
        if not query(display, c.byref(base), c.byref(error)):
            raise RuntimeError("X server does not support DAMAGE")
        damage = api(dx, "XDamageCreate", xid, ptr, xid, integer)(display, root, 3)
        event = (c.c_long * 24)()  # XEvent includes long pad[24].

        def capture():
            # Clear damage *before* copying so the next paint can signal us.
            subtract(display, damage, 0, 0)
            p = image(display, root, left, top, w, h, 0xffffffff, 2)
            if not p:
                raise RuntimeError("XGetImage failed")
            try:
                frame = p.contents
                if not (frame.width == w and frame.height == h and frame.data and
                        frame.depth == 24 and frame.bpp == 32 and frame.byte_order == 0 and
                        frame.stride == w * 4 and frame.xoffset == 0 and
                        (frame.red, frame.green, frame.blue) == (0xff0000, 0xff00, 0xff)):
                    raise RuntimeError("Expected little-endian BGRX on the emulator display")
                pixels = c.string_at(frame.data, h * frame.stride)
                return Image.frombytes("RGB", (w, h), pixels, "raw", "BGRX").convert("L")
            finally:
                release(p)

        def wait(timeout):
            # A notification only wakes the sampler. Its timestamp is never
            # used as a turn time. Always sample on timeout, even if X11 lost
            # a notification or the image has already stabilised.
            deadline = time.monotonic() + timeout
            while True:
                changed = False
                while pending(display):
                    read_event(display, event)
                    if c.c_int.from_buffer(event).value == base.value:
                        changed = True
                left = deadline - time.monotonic()
                if changed or left <= 0 or not select.select([fd], [], [], left)[0]:
                    return

        yield capture, wait
    finally:
        close(display)
