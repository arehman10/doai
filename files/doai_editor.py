"""Read one Stata Do-file Editor via Windows text messages.

The only editing operation is accept(), invoked explicitly by the user.
No keyboard hook, clipboard sampling, DLL, or code execution in Stata.
"""
import os
import re
import ctypes as c
from ctypes import wintypes as w
from dataclasses import dataclass
from pathlib import Path

user = c.WinDLL("user32", use_last_error=True)
kernel = c.WinDLL("kernel32", use_last_error=True)
ptr = c.c_void_p
uint = w.UINT
word = c.c_size_t
signed = c.c_ssize_t
visitor = c.WINFUNCTYPE(w.BOOL, ptr, signed)


def api(lib, name, result, *types):
    fun = getattr(lib, name)
    fun.argtypes = types
    fun.restype = result
    return fun


foreground = api(user, "GetForegroundWindow", ptr)
activate = api(user, "SetForegroundWindow", w.BOOL, ptr)
_get_pid = api(user, "GetWindowThreadProcessId", uint, ptr, c.POINTER(uint))
_title = api(user, "GetWindowTextW", c.c_int, ptr, w.LPWSTR, c.c_int)
_class = api(user, "GetClassNameW", c.c_int, ptr, w.LPWSTR, c.c_int)
_visible = api(user, "IsWindowVisible", w.BOOL, ptr)
_minimized = api(user, "IsIconic", w.BOOL, ptr)
_rect = api(user, "GetWindowRect", w.BOOL, ptr, c.POINTER(w.RECT))
_screen = api(user, "ClientToScreen", w.BOOL, ptr, c.POINTER(w.POINT))
_windows = api(user, "EnumWindows", w.BOOL, visitor, signed)
_children = api(user, "EnumChildWindows", w.BOOL, ptr, visitor, signed)
_message = api(user, "SendMessageTimeoutW", signed, ptr, uint, word, signed, uint, uint, c.POINTER(word))
_open = api(kernel, "OpenProcess", ptr, w.DWORD, w.BOOL, w.DWORD)
_image = api(kernel, "QueryFullProcessImageNameW", w.BOOL, ptr, w.DWORD, w.LPWSTR, c.POINTER(w.DWORD))
_close = api(kernel, "CloseHandle", w.BOOL, ptr)
_make_event = api(kernel, "CreateEventW", ptr, ptr, w.BOOL, w.BOOL, w.LPCWSTR)
_event = api(kernel, "OpenEventW", ptr, w.DWORD, w.BOOL, w.LPCWSTR)
_set = api(kernel, "SetEvent", w.BOOL, ptr)
_wait = api(kernel, "WaitForSingleObject", w.DWORD, ptr, w.DWORD)

LIMIT = 4 * 1024 * 1024
WAIT = "Open a do-file in Stata and click its tab. You can start typing before you save."
LARGE = "This file exceeds the 4 MiB live limit. Check smaller sections separately."
BUSY = "Waiting for a stable copy of the editor. Switch to the intended tab."
TITLE = re.compile(r"^(?:\d+\s*-\s*)?Do-file Editor\s*-\s*(.+)$", re.I)


class Unavailable(Exception):
    """No safe, stable document is currently available."""


def pid(hwnd):
    p = uint()
    _get_pid(hwnd, c.byref(p))
    return p.value


def is_stata(process):
    # Query the executable name only, never inspect process memory.
    h = _open(0x1000, False, process)
    if not h:
        return False
    try:
        b = c.create_unicode_buffer(2048)
        length = w.DWORD(len(b))
        return bool(_image(h, 0, b, c.byref(length)) and
                    re.fullmatch(r"Stata(?:MP|SE|BE|IC|Now)?(?:-64)?\.exe", Path(b.value).name, re.I))
    finally:
        _close(h)


def title(hwnd):
    b = c.create_unicode_buffer(2048)
    _title(hwnd, b, len(b))
    return b.value


def _cls(hwnd):
    b = c.create_unicode_buffer(256)
    _class(hwnd, b, len(b))
    return b.value


def bounds(hwnd):
    r = w.RECT()
    _rect(hwnd, c.byref(r))
    return r.left, r.top, r.right, r.bottom


def _msg(hwnd, which, a=0, b=0):
    value = word()
    if not _message(hwnd, which, a, b, 0x22, 240, c.byref(value)):
        raise Unavailable(BUSY)
    return value.value


def _first(test, parent=None):
    found = []
    @visitor
    def visit(hwnd, _):
        if _visible(hwnd) and test(hwnd):
            found.append(hwnd)
            return False
        return True
    if parent is None:
        _windows(visit, 0)
    elif parent:
        _children(parent, visit, 0)
    return found[0] if found else 0


def _active(root):
    mdi = _first(lambda h: _cls(h) == "MDIClient", root)
    if not mdi:
        raise Unavailable(BUSY)
    child = _msg(mdi, 0x229)  # WM_MDIGETACTIVE
    control = _first(lambda h: _cls(h) == "Scintilla", child)
    if not control or pid(control) != pid(root):
        raise Unavailable(BUSY)
    return control


def _name(root):
    match = TITLE.match(title(root))
    return match[1].strip().strip("*").strip() if match else ""


@dataclass(frozen=True)
class Document:
    key: tuple
    name: str
    text: str
    root: int = 0
    editor: int = 0
    start: int = 0
    end: int = 0
    position: int = 0
    simple: bool = True

    @property
    def live(self):
        return bool(self.editor)

    @property
    def selected(self):
        return self.start != self.end

    @property
    def caret(self):
        return (self.live and self.simple and not self.selected and
                (self.end == len(self.text) or self.text[self.end] in "\r\n"))

    @property
    def prefix(self):
        begin = max(self.text.rfind("\n", 0, self.start), self.text.rfind("\r", 0, self.start))
        return self.text[begin+1:self.start]

    def line(self, pos):
        return 1 + self.text.count("\n", 0, pos) + self.text.count("\r", 0, pos) - self.text.count("\r\n", 0, pos)

    def same(self, other):
        return bool(other and self.key == other.key and self.text == other.text)

    def same_caret(self, other):
        return self.same(other) and self.caret and other.caret and self.start == other.start


def read(process, path=None):
    if path:
        path = Path(path).absolute()
        if path.suffix.lower() not in (".ado", ".do"):
            raise Unavailable("Choose a .do or .ado file.")
        try:
            with path.open("rb") as f:
                data = f.read(LIMIT + 1)
            if len(data) > LIMIT:
                raise Unavailable(LARGE)
            text = data.decode("utf-8-sig")
            if "\0" in text:
                raise Unavailable("Select a plain-text do-file.")
            return Document(("file", str(path)), path.name, text)
        except UnicodeError:
            raise Unavailable("Save this file as UTF-8 or open it in the native Do-file Editor.")
        except OSError:
            raise Unavailable("Cannot open this file. Check the path and permissions.")
    root = _first(lambda h: pid(h) == process and not _minimized(h) and _name(h) and
                  _cls(h).startswith("Afx:") and is_stata(process))
    if not root:
        raise Unavailable(WAIT)
    name = _name(root)
    ctrl = _active(root)
    count = _msg(ctrl, 2183)  # SCI_GETTEXTLENGTH, UTF-8 bytes
    if count > LIMIT:
        raise Unavailable(LARGE)
    size = _msg(ctrl, 14)  # WM_GETTEXTLENGTH in UTF-16 code units
    if size > LIMIT:
        raise Unavailable(LARGE)
    buf = c.create_unicode_buffer(size + 2)
    _msg(ctrl, 13, len(buf), c.addressof(buf))  # WM_GETTEXT
    text = buf.value
    raw = text.encode("utf-8")
    lo, hi = _msg(ctrl, 2143), _msg(ctrl, 2145)
    simple = _msg(ctrl, 2423) == 0 and _msg(ctrl, 2570) == 1 and 0 <= lo <= hi <= count
    if len(raw) != count or _active(root) != ctrl or _name(root) != name:
        raise Unavailable(BUSY)
    a = b = 0
    if simple:
        if len(text) == count:
            a, b = lo, hi
        elif _msg(ctrl, 2137) == 65001:
            try:
                a = len(raw[:lo].decode("utf-8"))
                b = a + len(raw[lo:hi].decode("utf-8"))
            except UnicodeError:
                simple = False
        else:
            simple = False
    return Document((process, root, ctrl, name), name, text, root, ctrl, a, b, hi, simple)


def go(doc, line):
    if not doc.live or not 1 <= line <= doc.line(len(doc.text)) or not doc.same(read(pid(doc.root))):
        return False
    _msg(doc.editor, 2232, line-1)  # SCI_ENSUREVISIBLE
    _msg(doc.editor, 2024, line-1)  # SCI_GOTOLINE
    activate(doc.root)
    return True


def accept(doc, suffix):
    """Explicit button only. Insert this displayed text without running or saving it."""
    if not doc.caret or not suffix.strip() or len(suffix) > 180 or any(not x.isprintable() for x in suffix):
        return False
    if not doc.same_caret(read(pid(doc.root))) or _msg(doc.editor, 2140):
        return False
    if not _msg(doc.editor, 2143) == _msg(doc.editor, 2145) == doc.position:
        return False
    # This build's Scintilla treats EM_REPLACESEL as narrow text. Use the
    # editor's character input for a single displayed line and group its undo.
    # Never submit Return, Tab, escapes, or another control character.
    if any(ord(ch)>0xFFFF for ch in suffix):
        return False
    if _msg(doc.editor,2102):_msg(doc.editor,2101)
    _msg(doc.editor, 2078)  # SCI_BEGINUNDOACTION
    try:
        for ch in suffix:
            _msg(doc.editor, 0x102, ord(ch), 1)  # WM_CHAR to this editor only
    finally:
        _msg(doc.editor, 2079)  # SCI_ENDUNDOACTION
    if _msg(doc.editor,2102):_msg(doc.editor,2101)  # close any list opened by inserting the suggestion
    after = read(pid(doc.root))
    ok = after.key == doc.key and after.text == doc.text[:doc.start] + suffix + doc.text[doc.start:]
    if ok:
        activate(doc.root)
    return ok


def tip_position(doc):
    if not doc.caret or foreground() != doc.root or _msg(doc.editor, 2102) or _msg(doc.editor, 2202):
        return None
    x = signed(_msg(doc.editor, 2164, 0, doc.position)).value
    y = signed(_msg(doc.editor, 2165, 0, doc.position)).value
    height = _msg(doc.editor, 2279)
    if x < 0 or y < 0 or not 0 < height < 500:
        return None
    p = w.POINT(x, y)
    if not _screen(doc.editor, c.byref(p)):
        return None
    left, top, right, bottom = bounds(doc.editor)
    return (p.x, p.y, height, right) if left <= p.x < right and top <= p.y and p.y+height <= bottom else None


class Signals:
    """Single editor panel per Stata session. Events carry only fixed action names."""
    def __init__(self, process, path=None):
        import hashlib
        part = hashlib.sha256(str(path).lower().encode()).hexdigest()[:20] if path else "editor"
        self.base = f"Local\\DoAI.v2.{process}."
        self.label = self.base + part + "."
        self.events = {}

    def name(self, action):
        return (self.base if action == "stop" else self.label) + action

    def send(self, action, probe=False):
        handle = _event(2, False, self.name(action))
        if not handle:
            return False
        try:
            return probe or bool(_set(handle))
        finally:
            _close(handle)

    def claim(self):
        for act in ("watch", "review", "predict", "library", "refresh", "dock", "float"):
            for provider in ("", "codex", "claude"):
                key = act + provider
                c.set_last_error(0)
                handle = _make_event(None, False, False, self.name(key))
                if not handle:
                    raise OSError("Cannot create the session event.")
                if key == "watch" and c.get_last_error() == 183:
                    _close(handle)
                    return False
                self.events[key] = handle
        self.events["stop"] = _make_event(None, True, False, self.name("stop"))
        return True

    def poll(self):
        for action, handle in self.events.items():
            if _wait(handle, 0) == 0:
                yield action

    def close(self):
        for handle in self.events.values():
            _close(handle)
        self.events.clear()
