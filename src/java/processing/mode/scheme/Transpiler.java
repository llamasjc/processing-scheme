package processing.mode.scheme;

import java.util.*;

/**
 * Transpiler — Scheme AST → Python mewnala script.
 *
 * No Kawa. No JNA. Pure Java 17.
 * Pipeline: .scm source → Parser → SExpr tree → this class → .py file → python3 + mewnala
 *
 * mewnala facts (0.0.8):
 *   - Colors 0-255 integers
 *   - run() discovers setup/draw by name in caller globals
 *   - mouse_x, width, etc. are dynamic module attributes (not functions)
 *   - Full API in mewnala/__init__.pyi
 */
public class Transpiler {
    private java.util.Map<SExpr, String> hoisted = new java.util.IdentityHashMap<>();
    private int lamN = 0;
    private int condN = 0;
    private int letN = 0;
    private String tcoName = null;
    private List<String> tcoParams = null;
    private java.util.Map<SExpr, String> hoistedLets = new java.util.IdentityHashMap<>();
    private java.util.Set<SExpr> tailLets = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    // mewnala functions: scheme-name → python_name (simple snake_case mapping)
    private static final Set<String> MEWNALA_FNS = Set.of(
        "ellipse","circle","rect","square","line","point","triangle","quad","arc",
        "bezier","curve","begin-shape","end-shape","begin-contour","end-contour",
        "vertex","bezier-vertex","curve-vertex","quadratic-vertex",
        "fill","no-fill","stroke","no-stroke","stroke-weight","stroke-cap","stroke-join",
        "tint","no-tint","background",
        "push-matrix","pop-matrix","reset-matrix","translate","rotate",
        "rotate-x","rotate-y","rotate-z","scale","shear-x","shear-y",
        "color-mode","color-hex","hsla","hsva","hwba","lab","lch","oklab","oklch",
        "srgb","linear-rgb","xyz",
        "text","text-size","text-align","text-leading","text-style","text-weight",
        "text-font","text-width","text-ascent","text-descent","text-bounds","text-wrap",
        "text-feature","no-text-feature","text-variation","text-to-paths","text-to-contours",
        "text-to-model","text-to-points","text-glyph-colors","text-glyph-rects",
        "text-lines","text-line-count",
        "image","image-mode","load-image","create-image",
        "size","full-screen","window-title","window-resize","window-move",
        "window-resizable","window-decorated","window-opacity","window-visible",
        "window-maximize","window-iconify","window-restore","window-always-on-top",
        "window-center-on","window-position-on",
        "mode-2d","mode-3d",
        "sphere","box","cylinder","cone","torus",
        "plane","capsule","draw-tetrahedron","draw-conical-frustum","draw-geometry",
        "camera-position","camera-look-at","camera-center","camera-distance","camera-speed",
        "camera-min-distance","camera-max-distance","camera-reset",
        "orbit-camera","pan-camera","free-camera","disable-camera",
        "directional-light","point-light","spot-light",
        "emissive","metallic","roughness","unlit","use-material","blend-mode",
        "ellipse-mode","rect-mode","no-loop","redraw","flush",
        "key-is-down","key-just-pressed","pixel-density","monitors","primary-monitor",
        "display-density","load-gltf","particles","kernel-noise","kernel-transform",
        "midi-connect","midi-disconnect","midi-list-ports","midi-note-on","midi-note-off",
        "midi-play-notes","midi-refresh-ports","create-color","vec2","vec3","vec4","quat"
    );

    // Dynamic attributes: accessed as plain variables in Python (no call)
    private static final Map<String,String> DYNATTR = new LinkedHashMap<>();
    static {
        DYNATTR.put("mouse-x","mouse_x"); DYNATTR.put("mouse-y","mouse_y");
        DYNATTR.put("pmouse-x","pmouse_x"); DYNATTR.put("pmouse-y","pmouse_y");
        DYNATTR.put("mouse-is-pressed","mouse_is_pressed");
        DYNATTR.put("mouse-button","mouse_button"); DYNATTR.put("mouse-wheel","mouse_wheel");
        DYNATTR.put("moved-x","moved_x"); DYNATTR.put("moved-y","moved_y");
        DYNATTR.put("key","key"); DYNATTR.put("key-code","key_code");
        DYNATTR.put("key-is-pressed","key_is_pressed");
        DYNATTR.put("width","width"); DYNATTR.put("height","height");
        DYNATTR.put("focused","focused"); DYNATTR.put("pixel-width","pixel_width");
        DYNATTR.put("pixel-height","pixel_height"); DYNATTR.put("frame-count","frame_count");
        DYNATTR.put("delta-time","delta_time"); DYNATTR.put("elapsed-time","elapsed_time");
        DYNATTR.put("display-width","display_width"); DYNATTR.put("display-height","display_height");
        DYNATTR.put("window-x","window_x"); DYNATTR.put("window-y","window_y");
    }

    // Constants
    private static final Map<String,String> CONST = new LinkedHashMap<>();
    static {
        CONST.put("PI","PI"); CONST.put("TWO-PI","TWO_PI"); CONST.put("HALF-PI","HALF_PI");
        CONST.put("QUARTER-PI","QUARTER_PI"); CONST.put("TAU","TAU");
        CONST.put("DEG-TO-RAD","DEG_TO_RAD"); CONST.put("RAD-TO-DEG","RAD_TO_DEG");
        CONST.put("CENTER","CENTER"); CONST.put("CORNER","CORNER"); CONST.put("CORNERS","CORNERS");
        CONST.put("RADIUS","RADIUS"); CONST.put("LEFT","LEFT"); CONST.put("RIGHT","RIGHT");
        CONST.put("OPEN","OPEN"); CONST.put("CHORD","CHORD"); CONST.put("PIE","PIE");
        CONST.put("CLOSE","CLOSE");
        CONST.put("POINTS","POINTS"); CONST.put("LINES","LINES");
        CONST.put("TRIANGLES","TRIANGLES"); CONST.put("TRIANGLE-FAN","TRIANGLE_FAN");
        CONST.put("TRIANGLE-STRIP","TRIANGLE_STRIP"); CONST.put("QUADS","QUADS");
        CONST.put("QUAD-STRIP","QUAD_STRIP"); CONST.put("POLYGON","POLYGON");
        CONST.put("ROUND","ROUND"); CONST.put("SQUARE","SQUARE"); CONST.put("PROJECT","PROJECT");
        CONST.put("MITER","MITER"); CONST.put("BEVEL","BEVEL");
        CONST.put("HSL","HSL"); CONST.put("HSV","HSV"); CONST.put("HWB","HWB");
        CONST.put("LAB","LAB"); CONST.put("LCH","LCH"); CONST.put("OKLAB","OKLAB");
        CONST.put("OKLCH","OKLCH"); CONST.put("SRGB","SRGB"); CONST.put("XYZ","XYZ");
        CONST.put("LINEAR","LINEAR");
        CONST.put("ENTER","ENTER"); CONST.put("BACKSPACE","BACKSPACE"); CONST.put("TAB","TAB");
        CONST.put("DELETE","DELETE"); CONST.put("ESCAPE","ESCAPE"); CONST.put("HOME","HOME");
        CONST.put("END","END"); CONST.put("INSERT","INSERT"); CONST.put("UP","UP");
        CONST.put("DOWN","DOWN"); CONST.put("LEFT-ARROW","LEFT_ARROW");
        CONST.put("RIGHT-ARROW","RIGHT_ARROW"); CONST.put("PAGE-UP","PAGE_UP");
        CONST.put("PAGE-DOWN","PAGE_DOWN"); CONST.put("SHIFT","SHIFT");
        CONST.put("CONTROL","CONTROL"); CONST.put("ALT","ALT"); CONST.put("SUPER","SUPER");
        for (int i = 1; i <= 12; i++) CONST.put("F"+i, "F"+i);
    }

    // ── State ─────────────────────────────────────────────────────────────────
    private final StringBuilder out = new StringBuilder();
    private int lastScmLine = -1;
    private boolean inFunction = false;
    private final Set<String> globalVars = new LinkedHashSet<>();
    private final Set<String> localVars  = new LinkedHashSet<>();

    // ── Entry point ───────────────────────────────────────────────────────────

    private SchemeTabs tabs;

    public Transpiler() {}

    /** For a sketch in tabs: errors while it runs name the tab when there are several. */
    Transpiler(SchemeTabs tabs) { this.tabs = tabs; }

    /** (lines before the tab, 'name') for each tab of a sketch with several, as Python. */
    private String tabTable() {
        if (tabs == null || tabs.names.size() < 2) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tabs.names.size(); i++) {
            sb.append('(').append(tabs.starts[i]).append(", '");
            for (char c : tabs.names.get(i).toCharArray()) sb.append(esc(c));
            sb.append("'), ");
        }
        return sb.toString();
    }

    public String transpile(List<SExpr> forms, String sketchName) throws SchemeException {
        // collect top-level define names
        for (SExpr f : forms)
            if (f.isForm("define")) { String n = f.defineName(); if (n != null) globalVars.add(snake(n)); }

        emit("# Generated by SchemeMode — " + sketchName + "\n");
        emit("from mewnala import *\n");
        emit("import sys; sys.setrecursionlimit(100000)\n");
        emit("import operator as _op\n");
        emit("_add = _op.add; _sub = _op.sub; _mul = _op.mul\n");
        emit("_div = _op.truediv; _mod = _op.mod; _pow = _op.pow\n");
        emit("_lt = _op.lt; _gt = _op.gt; _le = _op.le; _ge = _op.ge\n");
        emit("_eq = _op.eq; _ne = _op.ne\n");
        emit("import functools as _ft\n");
        emit("_add = lambda *a: sum(a) if len(a)>2 else _op.add(*a)\n");
        emit("_mul = lambda *a: _ft.reduce(_op.mul, a) if len(a)>2 else _op.mul(*a)\n");
        emit("_sub = lambda *a: _ft.reduce(_op.sub, a) if len(a)>2 else _op.sub(*a)\n");
        emit("_min = lambda *a: min(a)\n");
        emit("_max = lambda *a: max(a)\n");
        emit("import functools as _ft\n");
        emit("def _apply_op(op, args): return _ft.reduce(op, args)\n");
        emit("def even_p(n): return n % 2 == 0\n");
        emit("def odd_p(n): return n % 2 != 0\n");
        emit("def zero_p(n): return n == 0\n");
        emit("def positive_p(n): return n > 0\n");
        emit("def negative_p(n): return n < 0\n");
        emit("def number_p(n): return isinstance(n, (int, float))\n");
        emit("def string_p(n): return isinstance(n, str) and not isinstance(n, _Sym)\n");
        emit("def symbol_p(n): return isinstance(n, _Sym)\n");
        emit("def procedure_p(n): return callable(n)\n");
        emit("def char_gt_eq__p(a, b): return a >= b\n");
        emit("def char_lt_eq__p(a, b): return a <= b\n");
        emit("def char_gt__p(a, b): return a > b\n");
        emit("def char_lt__p(a, b): return a < b\n");
        emit("def char_eq__p(a, b): return a == b\n");
        emit("def char_to_integer(c): return ord(c)\n");
        emit("def integer_to_char(n): return chr(n)\n");
        emit("def char_alphabetic_p(c): return c.isalpha()\n");
        emit("def char_numeric_p(c): return c.isdigit()\n");
        emit("def char_whitespace_p(c): return c.isspace()\n");
        emit("def char_upper_case_p(c): return c.isupper()\n");
        emit("def char_lower_case_p(c): return c.islower()\n");
        emit("def list_to_string(lst): return ''.join(lst)\n");
        emit("def string_to_list(s): return list(s)\n\n");
        emit("from mewnala.math import *\n");
        emit("import math as _math\n\n");
        emit("def _err(*a): raise Exception(' '.join(str(x) for x in a))\n\n");
        emit("import random as _random\n");
        emit("def random(*args):\n");
        emit("    if len(args)==1: return _random.uniform(0, args[0])\n");
        emit("    return _random.uniform(args[0], args[1])\n\n");
        emit("def random_gaussian(): return _random.gauss(0, 1)\n\n");
        emit("def noise(*args): return _random.random()\n\n");
        emit("def text(*args): pass  # not yet in mewnala\n");
        emit("def text_size(*args): pass  # not yet in mewnala\n");
        emit("def text_align(*args): pass  # not yet in mewnala\n");
        emit("def text_leading(*args): pass  # not yet in mewnala\n");
        emit("def text_width(*args): return 0  # not yet in mewnala\n");
        emit("def text_ascent(*args): return 0  # not yet in mewnala\n");
        emit("def text_descent(*args): return 0  # not yet in mewnala\n\n");
        emit("# Scheme list primitives\n");
        emit("class _Pair:\n    __slots__ = ('car', 'cdr')\n    def __init__(s, a, d): s.car = a; s.cdr = d\n    def __getitem__(s, i): return (s.car, s.cdr)[i]\n    def __repr__(s): return f'({s.car!r} . {s.cdr!r})'\ndef car(p): return p[0]\n");
        emit("def cdr(p): return p.cdr if isinstance(p, _Pair) else list(p[1:])\n");
        emit("def cons(h, t): return [h] + list(t) if isinstance(t, _SEQ) else _Pair(h, t)\n");
        emit("def is_null(p): return p is None or (isinstance(p, _SEQ) and len(p) == 0)\n");
        emit("def is_pair(p): return isinstance(p, _Pair) or (isinstance(p, _SEQ) and len(p) > 0)\n");
        emit("def is_list(p): return isinstance(p, _SEQ)\n");
        emit("def append(*args): return [x for lst in args for x in (lst if isinstance(lst, _SEQ) else [lst])]\n");
        emit("def cadr(p): return p[1]\n");
        emit("def caddr(p): return p[2]\n");
        emit("def cadddr(p): return p[3]\n");
        emit("def caaar(p): return p[0][0][0]\n");
        emit("def caar(p): return p[0][0]\n");
        emit("def cadar(p): return p[0][1]\n");
        emit("def cddr(p): return p[2:]\n");
        emit("def cdar(p): return p[0][1:]\n");
        emit("def vector(*args): return list(args)\n");
        emit("def vector_ref(v, i): return v[i]\n");
        emit("def vector_set_x(v, i, x): v[i] = x\n");
        emit("def vector_length(v): return len(v)\n");
        emit("def make_vector(n, *args): return [args[0] if args else 0]*n\n");
        emit("def string_length(s): return len(s)\n");
        emit("def string_ref(s, i): return s[i]\n");
        emit("def substring(s, a, b): return s[a:b]\n");
        emit("def string_append(*args): return ''.join(args)\n");
        emit("def number_to_string(n, radix=10): return str(n) if radix == 10 else format(n, {2:'b', 8:'o', 16:'x'}[radix])\n");
        emit("def string_to_number(s, radix=10):\n"
             + "    try: return int(s, radix)\n"
             + "    except (ValueError, TypeError): pass\n"
             + "    if radix == 10:\n"
             + "        try: return float(s)\n"
             + "        except ValueError: pass\n"
             + "    return False\n\n");
        emit("def _quot(a, b):\n"
             + "    q = abs(a) // abs(b)\n"
             + "    return q if (a < 0) == (b < 0) else -q\n"
             + "def _rem(a, b): return a - b * _quot(a, b)\n"
             + "def _eqv(a, b):\n"
             + "    if a is b: return True\n"
             + "    if isinstance(a, _SEQ) and isinstance(b, _SEQ): return len(a) == 0 and len(b) == 0\n"
             + "    if type(a) is not type(b): return a == b if _ArrowCode in (type(a), type(b)) else False\n"
             + "    if isinstance(a, (str, int, float, bool)): return a == b\n"
             + "    return False\n"
             + "def _member(x, lst, test=lambda a, b: a == b):\n"
             + "    for i, y in enumerate(lst):\n"
             + "        if test(x, y): return lst[i:]\n"
             + "    return False\n\n");

        emit("def string_to_symbol(s): return _Sym(s)\n"
             + "def boolean_eq__p(a, *r): return all(x is a for x in r)\n"
             + "def vector_fill(v, x, start=0, end=None):\n"
             + "    for i in range(start, len(v) if end is None else end): v[i] = x\n\n");
        emit("def _for_each(f, *ls):\n"
             + "    for a in zip(*ls): f(*a)\n"
             + "def string_index(s, c):\n"
             + "    i = s.find(c)\n"
             + "    return i if i >= 0 else False\n"
             + "def vector_to_list(v, start=0, end=None): return list(v[start:end])\n"
             + "def list_to_vector(l): return list(l)\n\n");
        emit("def _show(x, w=False):\n"
             + "    if x is True: return '#t'\n"
             + "    if x is False: return '#f'\n"
             + "    if isinstance(x, _Sym): return str.__str__(x)\n"
             + "    if isinstance(x, str):\n"
             + "        return '\"' + x.replace('\\\\', '\\\\\\\\').replace('\"', '\\\\\"') + '\"' if w else x\n"
             + "    if isinstance(x, _SEQ + (_Pair,)):\n"
             + "        items = []\n"
             + "        while isinstance(x, _Pair): items.append(_show(x.car, w)); x = x.cdr\n"
             + "        if isinstance(x, _SEQ): return '(' + ' '.join(items + [_show(y, w) for y in x]) + ')'\n"
             + "        return '(' + ' '.join(items) + ' . ' + _show(x, w) + ')'\n"
             + "    return str(x)\n"
             + "def _display(x, port=None): print(_show(x), end='')\n"
             + "def write(x, port=None): print(_show(x, True), end='')\n"
             + "def _print(*a): print(*(_show(x) for x in a), end='')\n\n");
        emit("def exact_p(n): return isinstance(n, int) and not isinstance(n, bool)\n"
             + "def inexact_p(n): return isinstance(n, float)\n\n");
        emit("class _Raised(Exception):\n"
             + "    def __init__(s, obj): Exception.__init__(s, obj); s.obj = obj\n"
             + "def _raise(obj): raise _Raised(obj)\n"
             + "def _unwrap(ex): return ex.obj if isinstance(ex, _Raised) else ex\n\n");
        emit("class _Sym(str):\n"
             + "    _tab = {}\n"
             + "    def __new__(c, n):\n"
             + "        s = c._tab.get(n)\n"
             + "        if s is None: s = c._tab[n] = str.__new__(c, n)\n"
             + "        return s\n"
             + "    def __eq__(s, o): return s is o or (isinstance(o, _Sym) and str.__eq__(s, o))\n"
             + "    def __ne__(s, o): return not s.__eq__(o)\n"
             + "    __hash__ = str.__hash__\n"
             + "    def __repr__(s): return str.__str__(s)\n\n");
        emit("import sys as _sys, traceback as _tb, functools as _ft\n"
             + "_scm_src = {}\n"
             + "def _scm_line(fname, lineno):\n"
             + "    lines = _scm_src.get(fname)\n"
             + "    if lines is None:\n"
             + "        try:\n"
             + "            with open(fname) as fh: lines = fh.read().splitlines()\n"
             + "        except Exception: lines = []\n"
             + "        _scm_src[fname] = lines\n"
             + "    for i in range(min(lineno, len(lines)) - 1, -1, -1):\n"
             + "        t = lines[i].strip()\n"
             + "        if t.startswith('# scm:'):\n"
             + "            try: return int(t[6:])\n"
             + "            except ValueError: return None\n"
             + "    return None\n"
             + "def _scm_where(tb):\n"
             + "    for f in reversed(_tb.extract_tb(tb)):\n"
             + "        n = _scm_line(f.filename, f.lineno)\n"
             + "        if n is not None: return n\n"
             + "    return None\n"
             + "_scm_tabs = [" + tabTable() + "]\n"
             + "def _scm_at(n):\n"
             + "    for start, name in reversed(_scm_tabs):\n"
             + "        if n > start: return 'line %d of %s' % (n - start, name)\n"
             + "    return 'line %d' % n\n"
             + "def _scm_report(e):\n"
             + "    if getattr(e, '_scm_reported', False): return\n"
             + "    try: e._scm_reported = True\n"
             + "    except Exception: pass\n"
             + "    _sys.stdout.flush()\n"
             + "    n = _scm_where(e.__traceback__)\n"
             + "    what = _show(e.obj, True) if isinstance(e, _Raised) else str(e) if isinstance(e, _SchemeError) else type(e).__name__ + ': ' + str(e)\n"
             + "    print(('Error on ' + _scm_at(n) + ': ' if n else 'Error: ') + what, file=_sys.stderr)\n"
             + "def _scm_hook(t, v, tb):\n"
             + "    _scm_report(v)\n"
             + "    import os as _os\n"
             + "    if _os.environ.get('SCHEME_TRACEBACK'): _sys.__excepthook__(t, v, tb)\n"
             + "_sys.excepthook = _scm_hook\n"
             + "def _scm_guard(f):\n"
             + "    @_ft.wraps(f)\n"
             + "    def w(*a, **k):\n"
             + "        try: return f(*a, **k)\n"
             + "        except Exception as e:\n"
             + "            _scm_report(e)\n"
             + "            raise\n"
             + "    return w\n"
             + "def _scm_wrap(g):\n"
             + "    for k, f in list(g.items()):\n"
             + "        if callable(f) and not isinstance(f, type) and getattr(f, '__module__', None) == g.get('__name__') \\\n"
             + "           and (k in ('setup', 'draw', 'settings') or k.startswith(('mouse_', 'key_', 'window_'))):\n"
             + "            g[k] = _scm_guard(f)\n"
             + "\n");
        emit("class _SchemeError(Exception): pass\n"
             + "def _bad(fn, want, got): raise _SchemeError(fn + ': expected ' + want + ', got ' + _show(got, True))\n"
             + "def car(p):\n"
             + "    if isinstance(p, _Pair): return p.car\n"
             + "    if isinstance(p, _SEQ) and len(p): return p[0]\n"
             + "    _bad('car', 'a pair', p)\n"
             + "def cdr(p):\n"
             + "    if isinstance(p, _Pair): return p.cdr\n"
             + "    if isinstance(p, _SEQ) and len(p): return _tail(p, 1)\n"
             + "    pass\n"
             + "    _bad('cdr', 'a pair', p)\n"
             + "def cadr(p):\n"
             + "    if isinstance(p, _SEQ) and len(p) > 1: return p[1]\n"
             + "    return car(cdr(p))\n"
             + "def _whole(v): return int(v) if type(v) is float else v\n"
             + "def vector_ref(v, i):\n"
             + "    if not isinstance(v, _SEQ): _bad('vector-ref', 'a vector', v)\n"
             + "    if not (isinstance(i, int) and 0 <= i < len(v)):\n"
             + "        raise _SchemeError('vector-ref: index ' + _show(i) + ' out of range for a vector of length ' + str(len(v)))\n"
             + "    return v[i]\n"
             + "\n");
        emit("class _Tail:\n"
             + "    # cdr of a list: shares the list, remembers a start offset. O(1) instead of a copy.\n"
             + "    __slots__ = ('b', 's')\n"
             + "    def __init__(t, b, s): t.b = b; t.s = s\n"
             + "    def __len__(t): return len(t.b) - t.s\n"
             + "    def __bool__(t): return len(t.b) > t.s\n"
             + "    def __iter__(t):\n"
             + "        b = t.b\n"
             + "        for i in range(t.s, len(b)): yield b[i]\n"
             + "    def __reversed__(t):\n"
             + "        b = t.b\n"
             + "        for i in range(len(b) - 1, t.s - 1, -1): yield b[i]\n"
             + "    def __getitem__(t, i):\n"
             + "        n = len(t.b) - t.s\n"
             + "        if isinstance(i, slice):\n"
             + "            a, e, st = i.indices(n)\n"
             + "            if st == 1 and e == n: return _Tail(t.b, t.s + a)\n"
             + "            return list(t)[i]\n"
             + "        if i < 0: i += n\n"
             + "        if not 0 <= i < n: raise IndexError('list index out of range')\n"
             + "        return t.b[t.s + i]\n"
             + "    def __setitem__(t, i, v):\n"
             + "        n = len(t.b) - t.s\n"
             + "        if i < 0: i += n\n"
             + "        if not 0 <= i < n: raise IndexError('list assignment index out of range')\n"
             + "        t.b[t.s + i] = v\n"
             + "    def __eq__(t, o):\n"
             + "        if isinstance(o, (list, tuple, _Tail)): return len(t) == len(o) and all(x == y for x, y in zip(t, o))\n"
             + "        return NotImplemented\n"
             + "    def __ne__(t, o):\n"
             + "        r = t.__eq__(o)\n"
             + "        return r if r is NotImplemented else not r\n"
             + "    __hash__ = None\n"
             + "    def __add__(t, o): return list(t) + list(o)\n"
             + "    def __radd__(t, o): return list(o) + list(t)\n"
             + "    def __contains__(t, x): return any(y == x for y in t)\n"
             + "    def __repr__(t): return repr(list(t))\n"
             + "_SEQ = (list, tuple, _Tail)\n"
             + "def _tail(p, k): return _Tail(p.b, p.s + k) if isinstance(p, _Tail) else _Tail(p, k)\n"
             + "\n");
        emit("def caar(p): return car(car(p))\n"
             + "def cdar(p): return cdr(car(p))\n"
             + "def cddr(p): return cdr(cdr(p))\n"
             + "def caddr(p): return car(cdr(cdr(p)))\n"
             + "def cdddr(p): return cdr(cdr(cdr(p)))\n"
             + "def cadddr(p): return car(cdr(cdr(cdr(p))))\n"
             + "def cadar(p): return car(cdr(car(p)))\n"
             + "def caaar(p): return car(car(car(p)))\n"
             + "def string_ref(s, i):\n"
             + "    if not isinstance(s, str): _bad('string-ref', 'a string', s)\n"
             + "    if not (isinstance(i, int) and 0 <= i < len(s)):\n"
             + "        raise _SchemeError('string-ref: index ' + _show(i) + ' out of range for a string of length ' + str(len(s)))\n"
             + "    return s[i]\n"
             + "\n");
        emit("_add = lambda *a: _ft.reduce(_op.add, a, 0)\n"
             + "_mul = lambda *a: _ft.reduce(_op.mul, a, 1)\n"
             + "def char_upcase(c): return c.upper()\n"
             + "def char_downcase(c): return c.lower()\n"
             + "def set_car(p, v):\n"
             + "    if isinstance(p, _Pair): p.car = v\n"
             + "    elif isinstance(p, _SEQ) and len(p): p[0] = v\n"
             + "    else: _bad('set-car!', 'a pair', p)\n"
             + "def set_cdr(p, v):\n"
             + "    if isinstance(p, _Pair): p.cdr = v\n"
             + "    elif isinstance(p, list) and p: p[1:] = list(v)\n"
             + "    elif isinstance(p, _Tail) and len(p): p.b[p.s + 1:] = list(v)\n"
             + "    else: _bad('set-cdr!', 'a pair', p)\n"
             + "def vector_map(f, *vs): return [f(*a) for a in zip(*vs)]\n"
             + "def vector_for_each(f, *vs):\n"
             + "    for a in zip(*vs): f(*a)\n"
             + "def values(*a): return a[0] if len(a) == 1 else a\n"
             + "def call_with_values(producer, consumer):\n"
             + "    r = producer()\n"
             + "    return consumer(*r) if isinstance(r, tuple) else consumer(r)\n"
             + "\n");
        emit("def _div(a, *r):\n"
             + "    if not r: a, r = 1, (a,)\n"
             + "    for b in r:\n"
             + "        if type(a) is int and type(b) is int and b != 0 and a % b == 0: a = a // b\n"
             + "        else: a = a / b\n"
             + "    return a\n"
             + "def _chain(op): return lambda *a: all(op(x, y) for x, y in zip(a, a[1:]))\n"
             + "_lt = _chain(_op.lt); _gt = _chain(_op.gt); _le = _chain(_op.le); _ge = _chain(_op.ge); _eq = _chain(_op.eq)\n"
             + "\n");
        emit("_mw_square = globals().get('square')\n"
             + "def square(*a):\n"
             + "    if len(a) == 1: return a[0] * a[0]\n"
             + "    return _mw_square(*a)\n"
             + "class _Escape(BaseException): pass\n"
             + "def call_with_current_continuation(f):\n"
             + "    e = _Escape()\n"
             + "    def k(*v):\n"
             + "        e.v = v[0] if len(v) == 1 else v\n"
             + "        raise e\n"
             + "    try: return f(k)\n"
             + "    except _Escape as x:\n"
             + "        if x is e: return x.v\n"
             + "        raise\n"
             + "def dynamic_wind(before, thunk, after):\n"
             + "    before()\n"
             + "    try: return thunk()\n"
             + "    finally: after()\n"
             + "class _ErrorObject(_SchemeError):\n"
             + "    def __init__(s, msg, irritants):\n"
             + "        _SchemeError.__init__(s, ' '.join([str(msg)] + [_show(x, True) for x in irritants]))\n"
             + "        s.message = msg; s.irritants = list(irritants)\n"
             + "def _err(msg='', *irritants): raise _ErrorObject(msg, irritants)\n"
             + "def error_object_p(x): return isinstance(x, _ErrorObject)\n"
             + "def error_object_message(e): return e.message\n"
             + "def error_object_irritants(e): return e.irritants\n"
             + "_handlers = []\n"
             + "def raise_continuable(obj):\n"
             + "    if not _handlers: raise _Raised(obj)\n"
             + "    h = _handlers.pop()\n"
             + "    try: return h(obj)\n"
             + "    finally: _handlers.append(h)\n"
             + "def with_exception_handler(handler, thunk):\n"
             + "    _handlers.append(handler)\n"
             + "    n = len(_handlers)\n"
             + "    try:\n"
             + "        return thunk()\n"
             + "    except Exception as ex:\n"
             + "        del _handlers[n - 1:]\n"
             + "        handler(_unwrap(ex))\n"
             + "        raise\n"
             + "    finally:\n"
             + "        del _handlers[n - 1:]\n"
             + "def fold(f, init, *ls):\n"
             + "    acc = init\n"
             + "    for a in zip(*ls): acc = f(*(a + (acc,)))\n"
             + "    return acc\n"
             + "def fold_left(f, init, *ls):\n"
             + "    acc = init\n"
             + "    for a in zip(*ls): acc = f(acc, *a)\n"
             + "    return acc\n"
             + "def fold_right(f, init, *ls):\n"
             + "    acc = init\n"
             + "    for a in reversed(list(zip(*ls))): acc = f(*(a + (acc,)))\n"
             + "    return acc\n"
             + "def reduce(f, ridentity, lst):\n"
             + "    lst = list(lst)\n"
             + "    if not lst: return ridentity\n"
             + "    acc = lst[0]\n"
             + "    for x in lst[1:]: acc = f(x, acc)\n"
             + "    return acc\n"
             + "def string_map(f, *ss): return ''.join(f(*a) for a in zip(*ss))\n"
             + "def string_for_each(f, *ss):\n"
             + "    for a in zip(*ss): f(*a)\n"
             + "def string_copy(s, start=0, end=None): return s[start:end]\n"
             + "def exact_integer_p(n): return type(n) is int\n"
             + "def digit_value(c): return int(c) if len(c) == 1 and c.isdigit() else False\n"
             + "def _sort_by(lst, less):\n"
             + "    return sorted(lst, key=_ft.cmp_to_key(lambda x, y: -1 if less(x, y) else (1 if less(y, x) else 0)))\n"
             + "def list_sort(a, b): return _sort_by(b, a) if callable(a) else _sort_by(a, b)\n"
             + "\n");
        emit("def _vals(r): return r if isinstance(r, tuple) else (r,)\n"
             + "_np = list(range(256)); _random.Random(0).shuffle(_np); _np = _np + _np\n"
             + "_noise_oct = 4; _noise_fall = 0.5\n"
             + "_noise_off = (0.31, 0.57, 0.83, 0.19, 0.71, 0.43, 0.97, 0.13)\n"
             + "def _fade(t): return t * t * t * (t * (t * 6 - 15) + 10)\n"
             + "def _grad(h, x, y, z):\n"
             + "    h &= 15\n"
             + "    u = x if h < 8 else y\n"
             + "    v = y if h < 4 else (x if h in (12, 14) else z)\n"
             + "    return (u if (h & 1) == 0 else -u) + (v if (h & 2) == 0 else -v)\n"
             + "def _perlin(x, y, z):\n"
             + "    fx, fy, fz = _math.floor(x), _math.floor(y), _math.floor(z)\n"
             + "    X, Y, Z = int(fx) & 255, int(fy) & 255, int(fz) & 255\n"
             + "    x, y, z = x - fx, y - fy, z - fz\n"
             + "    u, v, w = _fade(x), _fade(y), _fade(z)\n"
             + "    p = _np\n"
             + "    A = p[X] + Y; AA = p[A] + Z; AB = p[A + 1] + Z\n"
             + "    B = p[X + 1] + Y; BA = p[B] + Z; BB = p[B + 1] + Z\n"
             + "    def L(t, a, b): return a + t * (b - a)\n"
             + "    return L(w, L(v, L(u, _grad(p[AA], x, y, z), _grad(p[BA], x - 1, y, z)),\n"
             + "                     L(u, _grad(p[AB], x, y - 1, z), _grad(p[BB], x - 1, y - 1, z))),\n"
             + "                L(v, L(u, _grad(p[AA + 1], x, y, z - 1), _grad(p[BA + 1], x - 1, y, z - 1)),\n"
             + "                     L(u, _grad(p[AB + 1], x, y - 1, z - 1), _grad(p[BB + 1], x - 1, y - 1, z - 1))))\n"
             + "def noise(x, y=0.0, z=0.0):\n"
             + "    tot = 0.0; amp = 0.5; f = 1.0; norm = 0.0\n"
             + "    for k in range(_noise_oct):\n"
             + "        o = _noise_off[k % 8]\n"
             + "        tot += amp * (_perlin(x * f + o, y * f + o, z * f + o) * 0.5 + 0.5)\n"
             + "        norm += amp; amp *= _noise_fall; f *= 2\n"
             + "    return min(1.0, max(0.0, tot / norm))\n"
             + "def noise_detail(lod, falloff=None):\n"
             + "    global _noise_oct, _noise_fall\n"
             + "    _noise_oct = max(1, int(lod))\n"
             + "    if falloff is not None: _noise_fall = falloff\n"
             + "def noise_seed(seed):\n"
             + "    global _np\n"
             + "    q = list(range(256)); _random.Random(seed).shuffle(q); _np = q + q\n"
             + "class _OutPort:\n"
             + "    def __init__(s): s.buf = []\n"
             + "    def write(s, t): s.buf.append(t)\n"
             + "class _InPort:\n"
             + "    def __init__(s, t): s.t = t; s.i = 0\n"
             + "class _EofObject:\n"
             + "    def __repr__(s): return '#<eof>'\n"
             + "_eof = _EofObject()\n"
             + "def eof_object(): return _eof\n"
             + "def eof_object_p(x): return x is _eof\n"
             + "def open_output_string(): return _OutPort()\n"
             + "def get_output_string(p): return ''.join(p.buf)\n"
             + "def open_input_string(t): return _InPort(t)\n"
             + "def current_output_port(): return None\n"
             + "def _emit_to(s, port):\n"
             + "    if port is None: print(s, end='')\n"
             + "    else: port.write(s)\n"
             + "def _display(x, port=None): _emit_to(_show(x), port)\n"
             + "def write(x, port=None): _emit_to(_show(x, True), port)\n"
             + "def _newline(port=None): _emit_to(chr(10), port)\n"
             + "def write_string(s, port=None): _emit_to(s, port)\n"
             + "def write_char(c, port=None): _emit_to(c, port)\n"
             + "def flush_output_port(port=None): _sys.stdout.flush()\n"
             + "def read_char(p):\n"
             + "    if p.i >= len(p.t): return _eof\n"
             + "    c = p.t[p.i]; p.i += 1; return c\n"
             + "def peek_char(p): return _eof if p.i >= len(p.t) else p.t[p.i]\n"
             + "def read_line(p):\n"
             + "    if p.i >= len(p.t): return _eof\n"
             + "    j = p.t.find(chr(10), p.i)\n"
             + "    if j < 0: j = len(p.t)\n"
             + "    line = p.t[p.i:j]; p.i = j + 1; return line\n"
             + "def read_string(k, p):\n"
             + "    if p.i >= len(p.t): return _eof\n"
             + "    r = p.t[p.i:p.i + k]; p.i += len(r); return r\n"
             + "def with_output_to_string(thunk):\n"
             + "    import io, contextlib\n"
             + "    buf = io.StringIO()\n"
             + "    with contextlib.redirect_stdout(buf): thunk()\n"
             + "    return buf.getvalue()\n"
             + "def call_with_output_string(proc):\n"
             + "    p = _OutPort(); proc(p); return ''.join(p.buf)\n"
             + "def _hkey(k): return tuple(_hkey(x) for x in k) if isinstance(k, _SEQ) else k\n"
             + "def make_hash_table(*a): return {}\n"
             + "make_equal_hash_table = make_hash_table; make_strong_eqv_hash_table = make_hash_table; make_eqv_hash_table = make_hash_table\n"
             + "def hash_table_p(h): return isinstance(h, dict)\n"
             + "def hash_table_set(h, k, v): h[_hkey(k)] = v\n"
             + "def hash_table_ref(h, k, fail=None, succeed=None):\n"
             + "    kk = _hkey(k)\n"
             + "    if kk in h: return succeed(h[kk]) if succeed else h[kk]\n"
             + "    if fail: return fail()\n"
             + "    raise _SchemeError('hash-table-ref: no value for key ' + _show(k, True))\n"
             + "def hash_table_ref_default(h, k, d): return h.get(_hkey(k), d)\n"
             + "def hash_table_delete(h, k): h.pop(_hkey(k), None)\n"
             + "def hash_table_contains_p(h, k): return _hkey(k) in h\n"
             + "hash_table_exists_p = hash_table_contains_p\n"
             + "def hash_table_count(h): return len(h)\n"
             + "hash_table_size = hash_table_count\n"
             + "def hash_table_keys(h): return list(h.keys())\n"
             + "def hash_table_values(h): return list(h.values())\n"
             + "def hash_table_to_alist(h): return [[k, v] for k, v in h.items()]\n"
             + "def hash_table_update(h, k, f, fail=None):\n"
             + "    kk = _hkey(k)\n"
             + "    if kk in h: h[kk] = f(h[kk])\n"
             + "    elif fail: h[kk] = f(fail())\n"
             + "    else: raise _SchemeError('hash-table-update!: no value for key ' + _show(k, True))\n"
             + "def hash_table_update_default(h, k, f, d):\n"
             + "    kk = _hkey(k); h[kk] = f(h.get(kk, d))\n"
             + "def hash_table_walk(h, f):\n"
             + "    for k, v in list(h.items()): f(k, v)\n"
             + "def hash_table_copy(h, *a): return dict(h)\n"
             + "def hash_table_clear(h): h.clear()\n"
             + "\n");
        emit("class _Char(str):\n"
             + "    __slots__ = ()\n"
             + "    def __repr__(s): return _show(s, True)\n"
             + "_CHAR_NAMES = {' ': 'space', chr(10): 'newline', chr(9): 'tab', chr(13): 'return', chr(0): 'null'}\n"
             + "def char_p(x): return isinstance(x, _Char)\n"
             + "def string_p(n): return isinstance(n, str) and not isinstance(n, (_Sym, _Char))\n"
             + "_show_base = _show\n"
             + "def _show(x, w=False):\n"
             + "    if isinstance(x, _Char):\n"
             + "        return '#' + chr(92) + _CHAR_NAMES.get(str.__str__(x), str.__str__(x)) if w else str.__str__(x)\n"
             + "    if isinstance(x, _SEQ + (_Pair,)) and not isinstance(x, str):\n"
             + "        items = []\n"
             + "        while isinstance(x, _Pair): items.append(_show(x.car, w)); x = x.cdr\n"
             + "        if isinstance(x, _SEQ): return '(' + ' '.join(items + [_show(y, w) for y in x]) + ')'\n"
             + "        return '(' + ' '.join(items) + ' . ' + _show(x, w) + ')'\n"
             + "    return _show_base(x, w)\n"
             + "def string_ref(s, i):\n"
             + "    if not isinstance(s, str): _bad('string-ref', 'a string', s)\n"
             + "    if not (isinstance(i, int) and 0 <= i < len(s)):\n"
             + "        raise _SchemeError('string-ref: index ' + _show(i) + ' out of range for a string of length ' + str(len(s)))\n"
             + "    return _Char(s[i])\n"
             + "def string_to_list(s, start=0, end=None): return [_Char(c) for c in s[start:end]]\n"
             + "def integer_to_char(n): return _Char(chr(n))\n"
             + "def char_upcase(c): return _Char(c.upper())\n"
             + "def char_downcase(c): return _Char(c.lower())\n"
             + "def string_map(f, *ss): return ''.join(f(*[_Char(c) for c in a]) for a in zip(*ss))\n"
             + "def string_for_each(f, *ss):\n"
             + "    for a in zip(*ss): f(*[_Char(c) for c in a])\n"
             + "_read_char_base = read_char\n"
             + "_peek_char_base = peek_char\n"
             + "def read_char(p):\n"
             + "    c = _read_char_base(p)\n"
             + "    return _Char(c) if isinstance(c, str) else c\n"
             + "def peek_char(p):\n"
             + "    c = _peek_char_base(p)\n"
             + "    return _Char(c) if isinstance(c, str) else c\n"
             + "\n");
        emit("_scm_wrap_base = _scm_wrap\n"
             + "def _scm_wrap(g):\n"
             + "    _scm_wrap_base(g)\n"
             + "    user = {k: g.get(k) for k in ('mouse_released', 'mouse_clicked', 'key_pressed', 'key_released', 'key_typed', 'draw')}\n"
             + "    down = __import__('builtins').set()\n"
             + "    def ident():\n"
             + "        k = g.get('key')\n"
             + "        return k if k is not None else g.get('key_code')\n"
             + "    def kp():\n"
             + "        down.add(ident())\n"
             + "        if user['key_pressed']: user['key_pressed']()\n"
             + "        k = g.get('key')\n"
             + "        if user['key_typed'] and isinstance(k, str) and len(k) == 1 and k.isprintable(): user['key_typed']()\n"
             + "    def kr():\n"
             + "        i = ident()\n"
             + "        if i in down: down.discard(i)\n"
             + "        else: down.clear()\n"
             + "        if user['key_released']: user['key_released']()\n"
             + "    def mr():\n"
             + "        if user['mouse_released']: user['mouse_released']()\n"
             + "        if user['mouse_clicked']: user['mouse_clicked']()\n"
             + "    g['key_pressed'] = _scm_guard(kp)\n"
             + "    g['key_released'] = _scm_guard(kr)\n"
             + "    if user['mouse_released'] or user['mouse_clicked']: g['mouse_released'] = _scm_guard(mr)\n"
             + "    if user['draw']:\n"
             + "        d = user['draw']\n"
             + "        def dw():\n"
             + "            g['key_is_pressed'] = bool(down)\n"
             + "            return d()\n"
             + "        g['draw'] = dw\n"
             + "\n");
        emit("_scm_wrap_base2 = _scm_wrap\n"
             + "def _scm_wrap(g):\n"
             + "    _scm_wrap_base2(g)\n"
             + "    def charify():\n"
             + "        k = g.get('key')\n"
             + "        if isinstance(k, str) and len(k) == 1 and not isinstance(k, _Char): g['key'] = _Char(k)\n"
             + "    for name in ('key_pressed', 'key_released', 'draw'):\n"
             + "        f = g.get(name)\n"
             + "        if f:\n"
             + "            def w(f=f):\n"
             + "                charify()\n"
             + "                return f()\n"
             + "            g[name] = w\n"
             + "\n");
        emit("import time as _time, colorsys as _colorsys, datetime as _dt\n"
             + "_builtin_map = __builtins__['map'] if isinstance(__builtins__, dict) else __builtins__.map\n"
             + "_t0 = _time.perf_counter()\n"
             + "def _map(f, *a):\n"
             + "    if callable(f): return list(_builtin_map(f, *a))\n"
             + "    v, a1, b1, a2, b2 = (f,) + a\n"
             + "    return a2 + (b2 - a2) * ((v - a1) / (b1 - a1))\n"
             + "def lerp(a, b, t): return a + (b - a) * t\n"
             + "def constrain(v, lo, hi): return lo if v < lo else hi if v > hi else v\n"
             + "def norm(v, lo, hi): return (v - lo) / (hi - lo)\n"
             + "def mag(*a): return _math.sqrt(sum(x * x for x in a))\n"
             + "def dist(*a):\n"
             + "    h = len(a) // 2\n"
             + "    return _math.sqrt(sum((a[i] - a[i + h]) ** 2 for i in range(h)))\n"
             + "def radians(d): return d * _math.pi / 180.0\n"
             + "def degrees(r): return r * 180.0 / _math.pi\n"
             + "def millis(): return int((_time.perf_counter() - _t0) * 1000)\n"
             + "def second(): return _dt.datetime.now().second\n"
             + "def minute(): return _dt.datetime.now().minute\n"
             + "def hour(): return _dt.datetime.now().hour\n"
             + "def _rgba(c):\n"
             + "    if isinstance(c, (int, float)): v = c / 255.0; return v, v, v, 1.0\n"
             + "    return c.r, c.g, c.b, c.a\n"
             + "def red(c): return _rgba(c)[0] * 255.0\n"
             + "def green(c): return _rgba(c)[1] * 255.0\n"
             + "def blue(c): return _rgba(c)[2] * 255.0\n"
             + "def alpha(c): return _rgba(c)[3] * 255.0\n"
             + "def _hsv(c): r, g, b, _a = _rgba(c); return _colorsys.rgb_to_hsv(r, g, b)\n"
             + "def hue(c): return _hsv(c)[0] * 255.0\n"
             + "def saturation(c): return _hsv(c)[1] * 255.0\n"
             + "def brightness(c): return _hsv(c)[2] * 255.0\n"
             + "def lerp_color(c1, c2, t):\n"
             + "    a, b = _rgba(c1), _rgba(c2)\n"
             + "    return color(*[(a[i] + (b[i] - a[i]) * t) * 255.0 for i in range(4)])\n"
             + "_warned = __import__('builtins').set()\n"
             + "def _unsupported(name):\n"
             + "    def f(*a, **k):\n"
             + "        if name not in _warned:\n"
             + "            _warned.add(name)\n"
             + "            _sys.stdout.flush()\n"
             + "            print(name + ' is not supported yet in SchemeMode', file=_sys.stderr)\n"
             + "        return 0\n"
             + "    return f\n"
             + "for _n in ('text', 'text_size', 'text_align', 'text_font', 'text_leading', 'load_font', 'create_font', 'text_width',\n"
             + "           'text_ascent', 'text_descent', 'cursor', 'no_cursor', 'smooth', 'no_smooth', 'save_frame', 'save',\n"
             + "           'create_graphics', 'perspective', 'ortho'):\n"
             + "    globals()[_n] = _unsupported(_n.replace('_', '-'))\n"
             + "_fps_target = [None]; _fps_last = [None]; _fps_measured = [60.0]\n"
             + "def frame_rate(n=None):\n"
             + "    if n is None: return _fps_measured[0]\n"
             + "    _fps_target[0] = n\n"
             + "_scm_wrap_base3 = _scm_wrap\n"
             + "def _scm_wrap(g):\n"
             + "    _scm_wrap_base3(g)\n"
             + "    d = g.get('draw')\n"
             + "    if d:\n"
             + "        def dw():\n"
             + "            now = _time.perf_counter()\n"
             + "            if _fps_last[0] is not None:\n"
             + "                dt = now - _fps_last[0]\n"
             + "                if _fps_target[0]:\n"
             + "                    wait = 1.0 / _fps_target[0] - dt\n"
             + "                    if wait > 0:\n"
             + "                        _time.sleep(wait); now = _time.perf_counter(); dt = now - _fps_last[0]\n"
             + "                if dt > 0: _fps_measured[0] = 0.9 * _fps_measured[0] + 0.1 / dt\n"
             + "            _fps_last[0] = now\n"
             + "            return d()\n"
             + "        g['draw'] = dw\n"
             + "\n");
        emit("_mw_color = color; _mw_fill = fill; _mw_stroke = stroke; _mw_background = background\n"
             + "_mw_tint = globals().get('tint'); _mw_color_mode = color_mode\n"
             + "_RGB_MODE = globals().get('RGB')\n"
             + "_cm = {'rgb255': True}\n"
             + "def color_mode(mode, *mx):\n"
             + "    _cm['rgb255'] = (mode == _RGB_MODE) and all(m == 255 for m in mx)\n"
             + "    return _mw_color_mode(mode, *mx)\n"
             + "def _cn(a):\n"
             + "    if not _cm['rgb255']: return tuple(float(x) if isinstance(x, int) and not isinstance(x, bool) else x for x in a)\n"
             + "    return tuple(float(x) / 255.0 if isinstance(x, (int, float)) and not isinstance(x, bool) else x for x in a)\n"
             + "def color(*a): return _mw_color(*_cn(a))\n"
             + "def fill(*a): return _mw_fill(*_cn(a))\n"
             + "def stroke(*a): return _mw_stroke(*_cn(a))\n"
             + "def background(*a): return _mw_background(*_cn(a))\n"
             + "if _mw_tint:\n"
             + "    def tint(*a): return _mw_tint(*_cn(a))\n"
             + "def lerp_color(c1, c2, t):\n"
             + "    a, b = _rgba(c1), _rgba(c2)\n"
             + "    return _mw_color(*[float(a[i] + (b[i] - a[i]) * t) for i in range(4)])\n"
             + "for _n in ('camera', 'lights', 'ambient_light', 'begin_camera', 'end_camera'):\n"
             + "    globals()[_n] = _unsupported(_n.replace('_', '-'))\n"
             + "\n");
        emit("import mewnala as _mewnala\n"
             + "def _gfx():\n"
             + "    g = _mewnala._get_graphics()\n"
             + "    if g is None: raise _SchemeError('text drawing needs a window: call size first')\n"
             + "    return g\n"
             + "def _txt(x): return x if isinstance(x, str) else _show(x)\n"
             + "_TA_H = {'left': 0, 'center': 1, 'right': 2}\n"
             + "_TA_V = {'baseline': 0, 'top': 1, 'center': 2, 'bottom': 3}\n"
             + "def text(c, x, y, *r): return _gfx().text(_txt(c), x, y, *r)\n"
             + "def text_size(n): return _gfx().text_size(n)\n"
             + "def text_align(h, v=None):\n"
             + "    hv = _TA_H.get(str(h).lower(), h) if isinstance(h, str) else h\n"
             + "    vv = None if v is None else (_TA_V.get(str(v).lower(), v) if isinstance(v, str) else v)\n"
             + "    return _gfx().text_align(hv, vv)\n"
             + "def text_leading(n): return _gfx().text_leading(n)\n"
             + "def text_width(c): return _gfx().text_width(_txt(c))\n"
             + "def text_ascent(): return _gfx().text_ascent()\n"
             + "def text_descent(): return _gfx().text_descent()\n"
             + "def text_style(n): return _gfx().text_style(n)\n"
             + "def text_weight(n): return _gfx().text_weight(n)\n"
             + "def text_font(f=None): return _gfx().text_font(f)\n"
             + "for _k, _v in (('LEFT', 'left'), ('CENTER', 'center'), ('RIGHT', 'right'),\n"
             + "               ('TOP', 'top'), ('BOTTOM', 'bottom'), ('BASELINE', 'baseline')):\n"
             + "    globals().setdefault(_k, _v)\n"
             + "\n");
        emit("_mw_dir_light = globals().get('directional_light'); _mw_point_light = globals().get('point_light')\n"
             + "_mw_spot_light = globals().get('spot_light')\n"
             + "_mw_cam_pos = globals().get('camera_position'); _mw_cam_look = globals().get('camera_look_at')\n"
             + "_mw_cam_reset = globals().get('camera_reset')\n"
             + "_LIGHT_POINT_INTENSITY = 2000000.0; _LIGHT_SPOT_INTENSITY = 15000000.0\n"
             + "_LIGHT_DIR_ILLUMINANCE = 3000.0; _LIGHT_RANGE = 2000.0; _LIGHT_RADIUS = 0.25\n"
             + "_lights = {'dir': [], 'point': [], 'spot': []}\n"
             + "_light_slot = {'dir': 0, 'point': 0, 'spot': 0}\n"
             + "def _native(a): return bool(a) and not isinstance(a[0], (int, float))\n"
             + "def _rgb01(r, g, b): return (r / 255.0, g / 255.0, b / 255.0)\n"
             + "def _light(kind, make, pos, look):\n"
             + "    i = _light_slot[kind]; _light_slot[kind] += 1\n"
             + "    lst = _lights[kind]\n"
             + "    if i < len(lst): L = lst[i]\n"
             + "    else:\n"
             + "        L = make(); lst.append(L)\n"
             + "    if pos is not None: L.position(*pos)\n"
             + "    if look is not None: L.look_at(*look)\n"
             + "    return L\n"
             + "def directional_light(*a, **k):\n"
             + "    if _native(a) or k: return _mw_dir_light(*a, **k)\n"
             + "    r, g, b, nx, ny, nz = a\n"
             + "    return _light('dir', lambda: _mw_dir_light(_rgb01(r, g, b), _LIGHT_DIR_ILLUMINANCE), (0.0, 0.0, 0.0), (nx, ny, nz))\n"
             + "def point_light(*a, **k):\n"
             + "    if _native(a) or k: return _mw_point_light(*a, **k)\n"
             + "    r, g, b, x, y, z = a\n"
             + "    return _light('point', lambda: _mw_point_light(_rgb01(r, g, b), _LIGHT_POINT_INTENSITY, _LIGHT_RANGE, _LIGHT_RADIUS), (x, y, z), None)\n"
             + "def spot_light(*a, **k):\n"
             + "    if _native(a) or k: return _mw_spot_light(*a, **k)\n"
             + "    r, g, b, x, y, z, nx, ny, nz = a[:9]\n"
             + "    angle = a[9] if len(a) > 9 else _math.pi / 3\n"
             + "    return _light('spot', lambda: _mw_spot_light(_rgb01(r, g, b), _LIGHT_SPOT_INTENSITY, _LIGHT_RANGE, _LIGHT_RADIUS, 0.0, angle),\n"
             + "                  (x, y, z), (x + nx, y + ny, z + nz))\n"
             + "def lights():\n"
             + "    directional_light(255, 255, 255, 0.0, 0.0, -1.0)\n"
             + "def camera(*a):\n"
             + "    if not a: return _mw_cam_reset()\n"
             + "    _mw_cam_pos(a[0], a[1], a[2])\n"
             + "    if len(a) >= 6: _mw_cam_look(a[3], a[4], a[5])\n"
             + "for _n in ('ambient_light', 'no_lights', 'light_falloff', 'light_specular'):\n"
             + "    globals()[_n] = _unsupported(_n.replace('_', '-'))\n"
             + "_scm_wrap_base4 = _scm_wrap\n"
             + "def _scm_wrap(g):\n"
             + "    _scm_wrap_base4(g)\n"
             + "    d = g.get('draw')\n"
             + "    if d:\n"
             + "        def dw():\n"
             + "            for _k in _light_slot: _light_slot[_k] = 0\n"
             + "            return d()\n"
             + "        g['draw'] = dw\n"
             + "\n");
        emit("_mw_mode_3d = globals().get('mode_3d'); _mw_mode_2d = globals().get('mode_2d')\n"
             + "_mw_size = size; _mw_translate = translate; _mw_scale = scale\n"
             + "_mode3d = [False]\n"
             + "for _k, _v in (('P3D', 'P3D'), ('P2D', 'P2D')): globals().setdefault(_k, _v)\n"
             + "# In 3D mewnala draws like Processing's P3D: y goes down, and the camera stays where it was put.\n"
             + "_cam3 = [None]; _cam_corner = [None]; _cam_size = [None]\n"
             + "_cam_calls = [0]\n"
             + "def _cam_apply():\n"
             + "    w, h = _cam_size[0]\n"
             + "    e = [w / 2.0, h / 2.0, (h / 2.0) / _math.tan(_math.pi / 6)]; c = [w / 2.0, h / 2.0, 0.0]\n"
             + "    if _cam3[0]:\n"
             + "        e = [float(v) for v in _cam3[0][:3]]\n"
             + "        if len(_cam3[0]) >= 6: c = [float(v) for v in _cam3[0][3:6]]\n"
             + "    if _cam_corner[0]:\n"
             + "        # mewnala's ortho starts at the camera instead of around it: move the camera to the corner\n"
             + "        fx, fy, fz = (c[i] - e[i] for i in range(3)); n = _math.sqrt(fx * fx + fy * fy + fz * fz) or 1.0\n"
             + "        fx, fy, fz = fx / n, fy / n, fz / n; m = _math.sqrt(fx * fx + fz * fz) or 1.0\n"
             + "        r = (-fz / m, 0.0, fx / m); u = (r[1] * fz - r[2] * fy, r[2] * fx - r[0] * fz, r[0] * fy - r[1] * fx)\n"
             + "        x, y = _cam_corner[0]\n"
             + "        for i in range(3): d = r[i] * x + u[i] * y; e[i] += d; c[i] += d\n"
             + "    _mw_cam_pos(*e); _mw_cam_look(*c)\n"
             + "def _cam_default(w, h):\n"
             + "    _cam3[0] = None; _cam_corner[0] = None; _cam_size[0] = (w, h)\n"
             + "    r = _mw_mode_3d()\n"
             + "    _cam_apply()\n"
             + "    return r\n"
             + "def mode_3d():\n"
             + "    _mode3d[0] = True\n"
             + "    return _cam_default(globals().get('width') or 100, globals().get('height') or 100)\n"
             + "def mode_2d():\n"
             + "    _mode3d[0] = False\n"
             + "    return _mw_mode_2d()\n"
             + "def size(w, h, *r):\n"
             + "    out = _mw_size(w, h)\n"
             + "    if r and r[0] == 'P3D': _mode3d[0] = True; _cam_default(w, h)\n"
             + "    return out\n"
             + "_mw_full_screen = full_screen\n"
             + "def full_screen(*r):\n"
             + "    # mewnala's full_screen only makes an open window bigger: open it at the screen's size\n"
             + "    if _mewnala._get_graphics() is None: size(100, 100)\n"
             + "    mon = [x for x in r if not isinstance(x, (str, int))]; ms = _mewnala.monitors()\n"
             + "    for x in r:  # (full-screen 2): the second screen\n"
             + "        if isinstance(x, int) and 1 <= x <= len(ms): mon = [ms[x - 1]]\n"
             + "    m = mon[0] if mon else _mewnala.primary_monitor()\n"
             + "    if m is not None: size(m.width, m.height, *[x for x in r if isinstance(x, str)])\n"
             + "    return _mw_full_screen(m) if m is not None else _mw_full_screen()\n"
             + "def translate(x, y, z=0):\n"
             + "    return _mw_translate(x, y, z) if _mode3d[0] else _mw_translate(x, y)\n"
             + "def _light(kind, make, pos, look):\n"
             + "    i = _light_slot[kind]; _light_slot[kind] += 1\n"
             + "    lst = _lights[kind]\n"
             + "    if i < len(lst): L = lst[i]\n"
             + "    else:\n"
             + "        L = make(); lst.append(L)\n"
             + "    if pos is not None: L.position(*pos)\n"
             + "    if look is not None: L.look_at(*look)\n"
             + "    return L\n"
             + "def camera(*a):\n"
             + "    _cam3[0] = a if a else None\n"
             + "    if not _cam_size[0]: _cam_size[0] = (globals().get('width') or 100, globals().get('height') or 100)\n"
             + "    _cam_calls[0] += 1\n"
             + "    if _cam_calls[0] > 1 and _mode3d[0]: _gfx().flush()  # a second camera in this frame: draw what came before it\n"
             + "    _cam_apply()\n"
             + "_cam_set = camera\n"
             + "_scm_wrap_base5 = _scm_wrap\n"
             + "def _scm_wrap(g):\n"
             + "    _scm_wrap_base5(g)\n"
             + "    d = g.get('draw')\n"
             + "    if d:\n"
             + "        def dw():\n"
             + "            _cam_calls[0] = 0\n"
             + "            if _mode3d[0]:\n"
             + "                now = (g.get('width', 0), g.get('height', 0))\n"
             + "                if now[0] and now[1] and now != _cam_size[0]: _cam_default(*now)\n"
             + "            return d()\n"
             + "        g['draw'] = dw\n"
             + "\n");
        emit("_mw_roughness = globals().get('roughness')\n"
             + "_lit_frame = [False]\n"
             + "def _enable_lit():\n"
             + "    if not _lit_frame[0] and _mw_roughness:\n"
             + "        _mw_roughness(0.9)\n"
             + "        _lit_frame[0] = True\n"
             + "_light_base = _light\n"
             + "def _light(kind, make, pos, look):\n"
             + "    _enable_lit()\n"
             + "    return _light_base(kind, make, pos, look)\n"
             + "_scm_wrap_base7 = _scm_wrap\n"
             + "def _scm_wrap(g):\n"
             + "    _scm_wrap_base7(g)\n"
             + "    d = g.get('draw')\n"
             + "    if d:\n"
             + "        def dw():\n"
             + "            _lit_frame[0] = False\n"
             + "            return d()\n"
             + "        g['draw'] = dw\n"
             + "\n");
        emit("import os as _os, re as _re, json as _json, csv as _csv\n"
             + "_EXPORT = ('push pop push_style pop_style shape_mode create_shape shape load_shape arc_mode '\n"
             + "           'get set load_pixels update_pixels pixels filter blend copy mask exit is_looping '\n"
             + "           'random_seed PVector').split()\n"
             + "for _n in _EXPORT:\n"
             + "    if _n not in globals() and hasattr(_mewnala, _n): globals()[_n] = getattr(_mewnala, _n)\n"
             + "for _a, _b in (('push', 'push_matrix'), ('pop', 'pop_matrix')):\n"
             + "    if _a not in globals() and _b in globals(): globals()[_a] = globals()[_b]\n"
             + "for _n in ('push_style', 'pop_style', 'shape_mode', 'create_shape', 'shape', 'load_shape', 'arc_mode',\n"
             + "           'get', 'set', 'load_pixels', 'update_pixels', 'filter', 'blend', 'copy', 'mask'):\n"
             + "    if _n not in globals(): globals()[_n] = _unsupported(_n.replace('_', '-'))\n"
             + "def sq(x): return x * x\n"
             + "def atan2(y, x): return _math.atan2(y, x)\n"
             + "def ceil(x): return _math.ceil(x)\n"
             + "for _n in ('sqrt', 'exp', 'log', 'floor', 'sin', 'cos', 'tan', 'asin', 'acos', 'atan'):\n"
             + "    globals().setdefault(_n, getattr(_math, _n))\n"
             + "def random_seed(n): _random.seed(n)\n"
             + "def _nf1(x, left=0, right=None):\n"
             + "    if right is None and isinstance(x, int) and not isinstance(x, bool):\n"
             + "        return str(abs(x)).rjust(left, '0')\n"
             + "    r = 0 if right is None else right\n"
             + "    s = ('%.' + str(r) + 'f') % abs(x)\n"
             + "    i, _, f = s.partition('.')\n"
             + "    return i.rjust(left, '0') + ('.' + f if f else '')\n"
             + "def _nfmap(fn, x, *a): return [fn(v, *a) for v in x] if isinstance(x, _SEQ) else fn(x, *a)\n"
             + "def nf(x, left=0, right=None): return _nfmap(lambda v, l, r: ('-' if v < 0 else '') + _nf1(v, l, r), x, left, right)\n"
             + "def nfs(x, left=0, right=None): return _nfmap(lambda v, l, r: ('-' if v < 0 else ' ') + _nf1(v, l, r), x, left, right)\n"
             + "def nfp(x, left=0, right=None): return _nfmap(lambda v, l, r: ('-' if v < 0 else '+') + _nf1(v, l, r), x, left, right)\n"
             + "def nfc(x, right=None):\n"
             + "    def one(v, r):\n"
             + "        s = ('{:,.' + str(r) + 'f}').format(v) if r is not None else '{:,}'.format(v)\n"
             + "        return s\n"
             + "    return _nfmap(one, x, right)\n"
             + "def split(s, delim): return s.split(delim)\n"
             + "def split_tokens(s, delims=None):\n"
             + "    if delims is None: return s.split()\n"
             + "    return [t for t in _re.split('[' + _re.escape(delims) + ']', s) if t]\n"
             + "def join(lst, sep): return sep.join(_txt(x) for x in lst)\n"
             + "def trim(x): return [v.strip() for v in x] if isinstance(x, _SEQ) else x.strip()\n"
             + "def match(s, pattern):\n"
             + "    m = _re.search(pattern, s)\n"
             + "    return False if m is None else [m.group(0)] + list(m.groups())\n"
             + "def match_all(s, pattern):\n"
             + "    ms = list(_re.finditer(pattern, s))\n"
             + "    return False if not ms else [[m.group(0)] + list(m.groups()) for m in ms]\n"
             + "def hex(v, digits=None):\n"
             + "    s = format(v & 0xFFFFFFFF if v < 0 else v, 'X')\n"
             + "    return s.rjust(digits, '0')[-digits:] if digits else s.rjust(8, '0') if isinstance(v, int) and v > 0xFFFF else s\n"
             + "def unhex(s): return int(s, 16)\n"
             + "def binary(v, digits=None):\n"
             + "    s = format(v, 'b')\n"
             + "    return s.rjust(digits, '0')[-digits:] if digits else s\n"
             + "def unbinary(s): return int(s, 2)\n"
             + "def day(): return _dt.datetime.now().day\n"
             + "def month(): return _dt.datetime.now().month\n"
             + "def year(): return _dt.datetime.now().year\n"
             + "_looping = [True]\n"
             + "_mw_loop = globals().get('loop'); _mw_no_loop = globals().get('no_loop')\n"
             + "if _mw_loop:\n"
             + "    def loop(): _looping[0] = True; return _mw_loop()\n"
             + "if _mw_no_loop:\n"
             + "    def no_loop(): _looping[0] = False; return _mw_no_loop()\n"
             + "if 'is_looping' not in globals():\n"
             + "    def is_looping(): return _looping[0]\n"
             + "if 'exit' not in globals():\n"
             + "    def exit(): _sys.stdout.flush(); _os._exit(0)\n"
             + "def _find_data(name):\n"
             + "    for c in (name, _os.path.join('assets', name), _os.path.join('..', 'data', name), _os.path.join('..', name)):\n"
             + "        if _os.path.exists(c): return c\n"
             + "    raise _SchemeError('file not found: ' + name + ' (put it in the data folder of the sketch)')\n"
             + "def _out_path(name): return name if _os.path.isabs(name) else _os.path.join('..', name)\n"
             + "def load_strings(name):\n"
             + "    with open(_find_data(name), encoding='utf-8') as fh: return fh.read().splitlines()\n"
             + "def save_strings(name, lines):\n"
             + "    with open(_out_path(name), 'w', encoding='utf-8') as fh: fh.write(chr(10).join(_txt(x) for x in lines) + chr(10))\n"
             + "def load_bytes(name):\n"
             + "    with open(_find_data(name), 'rb') as fh: return list(fh.read())\n"
             + "def save_bytes(name, data):\n"
             + "    with open(_out_path(name), 'wb') as fh: fh.write(bytes(int(b) & 255 for b in data))\n"
             + "def _from_json(v):\n"
             + "    if isinstance(v, dict): return {k: _from_json(x) for k, x in v.items()}\n"
             + "    if isinstance(v, list): return [_from_json(x) for x in v]\n"
             + "    return v\n"
             + "def _to_json(v):\n"
             + "    if isinstance(v, dict): return {str(k): _to_json(x) for k, x in v.items()}\n"
             + "    if isinstance(v, (_SEQ, _Pair)) and not isinstance(v, str): return [_to_json(x) for x in v]\n"
             + "    if v is None: return None\n"
             + "    return v\n"
             + "def load_json(name):\n"
             + "    with open(_find_data(name), encoding='utf-8') as fh: return _from_json(_json.load(fh))\n"
             + "def save_json(name, value):\n"
             + "    with open(_out_path(name), 'w', encoding='utf-8') as fh: _json.dump(_to_json(value), fh, indent=2)\n"
             + "def load_table(name, options=''):\n"
             + "    with open(_find_data(name), encoding='utf-8', newline='') as fh:\n"
             + "        delim = chr(9) if ('tsv' in options or name.endswith('.tsv')) else ','\n"
             + "        return [row for row in _csv.reader(fh, delimiter=delim)]\n"
             + "for _k, _v in (('RETURN', chr(13)), ('ESC', chr(27)), ('CODED', 65535)): globals().setdefault(_k, _v)\n"
             + "if 'PVector' not in globals() and 'vec3' in globals():\n"
             + "    _mw_vec3 = vec3\n"
             + "    def PVector(x=0.0, y=0.0, z=0.0): return _mw_vec3(x, y, z)\n"
             + "\n");
        emit("_builtin_filter = __import__('builtins').filter\n"
             + "_filter_notice = _unsupported('filter')\n"
             + "def filter(*a):\n"
             + "    if a and callable(a[0]): return list(_builtin_filter(a[0], *a[1:]))\n"
             + "    return _filter_notice(*a)\n"
             + "\n");
        emit("_builtins = __import__('builtins')\n"
             + "def round(x, *n): return _builtins.round(x, *n)\n"
             + "_TA_HN = {0: 'left', 1: 'center', 2: 'right'}\n"
             + "_TA_VN = {0: 'baseline', 1: 'top', 2: 'center', 3: 'bottom'}\n"
             + "def text_align(h, v=None):\n"
             + "    hs = h.lower() if isinstance(h, str) else _TA_HN.get(h, h)\n"
             + "    vs = None if v is None else (v.lower() if isinstance(v, str) else _TA_VN.get(v, v))\n"
             + "    g = _gfx()\n"
             + "    try:\n"
             + "        return g.text_align(hs) if vs is None else g.text_align(hs, vs)\n"
             + "    except TypeError:\n"
             + "        return g.text_align(_TA_H.get(hs, hs), None if vs is None else _TA_V.get(vs, vs))\n"
             + "\n");
        emit("# mewnala reads whole numbers as 0-255 but decimals as 0-1, so colors go through Color objects\n"
             + "_NATIVE255 = False\n"
             + "_cn_base = _cn\n"
             + "def _cn(a): return a if _NATIVE255 else _cn_base(a)\n"
             + "def lerp_color(c1, c2, t):\n"
             + "    a, b = _rgba(c1), _rgba(c2)\n"
             + "    k = 255.0 if _NATIVE255 else 1.0\n"
             + "    return _mw_color(*[float(a[i] + (b[i] - a[i]) * t) * k for i in range(4)])\n"
             + "\n");
        emit("def _c255(v): return _builtins.round(v * 255.0, 3)\n"
             + "def red(c): return _c255(_rgba(c)[0])\n"
             + "def green(c): return _c255(_rgba(c)[1])\n"
             + "def blue(c): return _c255(_rgba(c)[2])\n"
             + "def alpha(c): return _c255(_rgba(c)[3])\n"
             + "def hue(c): return _c255(_hsv(c)[0])\n"
             + "def saturation(c): return _c255(_hsv(c)[1])\n"
             + "def brightness(c): return _c255(_hsv(c)[2])\n"
             + "\n");
        emit("def _as_color(a):\n"
             + "    if len(a) == 2 and hasattr(a[0], 'with_alpha') and isinstance(a[1], (int, float)):\n"
             + "        return (a[0].with_alpha(_mw_color(*_cn_base((0, a[1]))).a),)\n"
             + "    if not a or isinstance(a[0], bool) or not isinstance(a[0], (int, float)): return a\n"
             + "    return (_mw_color(*_cn_base(a)),)\n"
             + "def fill(*a): return _mw_fill(*_as_color(a))\n"
             + "def stroke(*a): return _mw_stroke(*_as_color(a))\n"
             + "def background(*a): return _mw_background(*_as_color(a))\n"
             + "if _mw_tint:\n"
             + "    def tint(*a): return _mw_tint(*_as_color(a))\n"
             + "def color(*a): return _as_color(a)[0] if a and (len(a) == 2 or isinstance(a[0], (int, float))) and not isinstance(a[0], bool) else _mw_color(*a)\n"
             + "\n");
        emit("_PROVIDED = ('load_font create_font cursor no_cursor smooth no_smooth save_frame save create_graphics '\n"
             + "             'push_style pop_style get set load_pixels update_pixels blend copy mask shape_mode create_shape '\n"
             + "             'shape load_shape arc_mode ambient_light no_lights light_falloff light_specular').split()\n"
             + "for _n in _PROVIDED:\n"
             + "    if hasattr(_mewnala, _n): globals()[_n] = getattr(_mewnala, _n)\n"
             + "if hasattr(_mewnala, 'filter'): _filter_notice = _mewnala.filter\n"
             + "for _n in ('perspective', 'ortho'):\n"
             + "    if hasattr(_mewnala, _n): globals()[_n] = getattr(_mewnala, _n)\n"
             + "    elif hasattr(_mewnala.Graphics, _n):\n"
             + "        globals()[_n] = (lambda name: lambda *a: getattr(_gfx(), name)(*a))(_n)\n"
             + "_mw_perspective = perspective; _mw_ortho = ortho\n"
             + "def _cam_wh(): return _cam_size[0] or (globals().get('width') or 100, globals().get('height') or 100)\n"
             + "def perspective(*a):\n"
             + "    w, h = _cam_wh(); z = (h / 2.0) / _math.tan(_math.pi / 6)\n"
             + "    a = a + (_math.pi / 3, w / float(h), z / 10.0, z * 10.0)[len(a):]\n"
             + "    _mw_perspective(*[float(v) for v in a])\n"
             + "    if _cam_corner[0]: _cam_corner[0] = None; _cam_apply()\n"
             + "def ortho(*a):\n"
             + "    w, h = _cam_wh()\n"
             + "    l, r, b, t, n, f = [float(v) for v in a + (-w / 2.0, w / 2.0, -h / 2.0, h / 2.0, 0.0, 10.0 * h)[len(a):]]\n"
             + "    _mw_ortho(l, r, b, t, n, f)\n"
             + "    if _mode3d[0]:\n"
             + "        _cam_size[0] = (w, h); _cam_corner[0] = (l, -t); _cam_apply()\n"
             + "_persp_set = perspective; _ortho_set = ortho\n"
             + "\n");
        emit("_mw_ambient = getattr(_mewnala, 'ambient_light', None)\n"
             + "_AMBIENT_BRIGHTNESS = 400.0\n"
             + "_LIGHT_DIR_ILLUMINANCE = 6000.0\n"
             + "_amb = {'now': False, 'before': False}\n"
             + "_amb_notice = _unsupported('ambient-light')\n"
             + "def ambient_light(*a, **k):\n"
             + "    if not _mw_ambient: return _amb_notice()\n"
             + "    if _native(a) or k: return _mw_ambient(*a, **k)\n"
             + "    r, g, b = (a[0], a[0], a[0]) if len(a) == 1 else a[:3]\n"
             + "    _enable_lit()\n"
             + "    _amb['now'] = True\n"
             + "    return _mw_ambient(_rgb01(r, g, b), _AMBIENT_BRIGHTNESS)\n"
             + "def lights():\n"
             + "    ambient_light(128, 128, 128)\n"
             + "    directional_light(128, 128, 128, 0.0, 0.0, -1.0)\n"
             + "_scm_wrap_base8 = _scm_wrap\n"
             + "def _scm_wrap(g):\n"
             + "    _scm_wrap_base8(g)\n"
             + "    d = g.get('draw')\n"
             + "    if d:\n"
             + "        def dw():\n"
             + "            _amb['now'] = False\n"
             + "            r = d()\n"
             + "            if _mw_ambient and _amb['before'] and not _amb['now']:\n"
             + "                _mw_ambient((0.0, 0.0, 0.0), 0.0)\n"
             + "            _amb['before'] = _amb['now']\n"
             + "            return r\n"
             + "        g['draw'] = dw\n"
             + "\n");
        emit("_mw_cursor = getattr(_mewnala, 'cursor', None)\n"
             + "_mw_no_cursor = getattr(_mewnala, 'no_cursor', None)\n"
             + "_cursor_shape_notice = _unsupported('cursor shapes')\n"
             + "for _k in ('ARROW', 'CROSS', 'HAND', 'MOVE', 'TEXT', 'WAIT'): globals().setdefault(_k, _k.lower())\n"
             + "if _mw_cursor:\n"
             + "    def cursor(*a):\n"
             + "        if a:\n"
             + "            try: return _mw_cursor(a[0])\n"
             + "            except TypeError: _cursor_shape_notice()\n"
             + "        return _mw_cursor()\n"
             + "if _mw_no_cursor:\n"
             + "    def no_cursor(): return _mw_no_cursor()\n"
             + "\n");
        emit("class _PShape:\n"
             + "    __slots__ = ('kind', 'prim', 'args', 'verts', 'skind', 'close', 'fill', 'stroke', 'sweight',\n"
             + "                 'children', 'visible', 'ops', 'name', 'plain')\n"
             + "    def __init__(s, kind, prim=None, args=()):\n"
             + "        s.kind = kind; s.prim = prim; s.args = tuple(args); s.verts = []; s.skind = None; s.close = False\n"
             + "        s.fill = None; s.stroke = None; s.sweight = None; s.children = []; s.visible = True; s.ops = []; s.name = None; s.plain = False\n"
             + "    def __repr__(s): return '#<shape ' + s.kind + '>'\n"
             + "_PRIM_NAMES = {'RECT': 'rect', 'ELLIPSE': 'ellipse', 'ARC': 'arc', 'TRIANGLE': 'triangle', 'QUAD': 'quad',\n"
             + "               'LINE': 'line', 'POINT': 'point', 'BOX': 'box', 'SPHERE': 'sphere'}\n"
             + "for _k in list(_PRIM_NAMES) + ['GROUP', 'PATH']: globals().setdefault(_k, _k.lower())\n"
             + "GROUP = globals().get('GROUP', 'group'); PATH = globals().get('PATH', 'path')\n"
             + "_PRIM_BY = {globals()[_k]: _v for _k, _v in _PRIM_NAMES.items()}\n"
             + "def _is_shape(a): return bool(a) and isinstance(a[0], _PShape)\n"
             + "def create_shape(*a):\n"
             + "    if not a: return _PShape('path')\n"
             + "    k = a[0]\n"
             + "    if k == GROUP: return _PShape('group')\n"
             + "    if k == PATH: return _PShape('path')\n"
             + "    fn = _PRIM_BY.get(k)\n"
             + "    if fn is None: raise _SchemeError('create-shape: unknown kind ' + _show(k, True))\n"
             + "    return _PShape('prim', fn, a[1:])\n"
             + "_mw_begin_shape = begin_shape; _mw_end_shape = end_shape; _mw_vertex = vertex\n"
             + "_mw_bezier_vertex = globals().get('bezier_vertex'); _mw_curve_vertex = globals().get('curve_vertex')\n"
             + "_mw_quadratic_vertex = globals().get('quadratic_vertex')\n"
             + "def begin_shape(*a):\n"
             + "    if _is_shape(a):\n"
             + "        sh = a[0]; sh.verts = []; sh.skind = a[1] if len(a) > 1 else None\n"
             + "        return None\n"
             + "    return _mw_begin_shape(*a)\n"
             + "def end_shape(*a):\n"
             + "    if _is_shape(a):\n"
             + "        a[0].close = len(a) > 1 and a[1] == globals().get('CLOSE')\n"
             + "        return None\n"
             + "    return _mw_end_shape(*a)\n"
             + "def _rec(tag, base):\n"
             + "    def f(*a):\n"
             + "        if _is_shape(a):\n"
             + "            a[0].verts.append((tag,) + tuple(a[1:]))\n"
             + "            return None\n"
             + "        return base(*a)\n"
             + "    return f\n"
             + "vertex = _rec('v', _mw_vertex)\n"
             + "if _mw_bezier_vertex: bezier_vertex = _rec('b', _mw_bezier_vertex)\n"
             + "if _mw_curve_vertex: curve_vertex = _rec('c', _mw_curve_vertex)\n"
             + "if _mw_quadratic_vertex: quadratic_vertex = _rec('q', _mw_quadratic_vertex)\n"
             + "_fill0 = fill; _stroke0 = stroke; _nofill0 = no_fill; _nostroke0 = no_stroke; _sw0 = stroke_weight\n"
             + "def _styler(attr, base, off=False):\n"
             + "    def f(*a):\n"
             + "        if _is_shape(a):\n"
             + "            setattr(a[0], attr, False if off else tuple(a[1:]))\n"
             + "            return None\n"
             + "        return base(*a)\n"
             + "    return f\n"
             + "fill = _styler('fill', _fill0); stroke = _styler('stroke', _stroke0)\n"
             + "no_fill = _styler('fill', _nofill0, True); no_stroke = _styler('stroke', _nostroke0, True)\n"
             + "stroke_weight = _styler('sweight', _sw0)\n"
             + "def set_fill(sh, *c): sh.fill = False if c == (False,) else tuple(c)\n"
             + "def set_stroke(sh, *c): sh.stroke = False if c == (False,) else tuple(c)\n"
             + "def set_stroke_weight(sh, w): sh.sweight = (w,)\n"
             + "def _xform(op, base):\n"
             + "    def f(*a):\n"
             + "        if not _is_shape(a): return base(*a)\n"
             + "        sh = a[0]; args = list(a[1:])\n"
             + "        if sh.ops and sh.ops[-1][0] == op:\n"
             + "            last = list(sh.ops[-1][1])\n"
             + "            if op == 'scale':\n"
             + "                if len(args) == 1: args = [args[0], args[0]]\n"
             + "                if len(last) == 1: last = [last[0], last[0]]\n"
             + "                if len(last) == len(args):\n"
             + "                    sh.ops[-1] = (op, [x * y for x, y in zip(last, args)])\n"
             + "                    return None\n"
             + "            elif len(last) == len(args):\n"
             + "                sh.ops[-1] = (op, [x + y for x, y in zip(last, args)])\n"
             + "                return None\n"
             + "        sh.ops.append((op, args))\n"
             + "        return None\n"
             + "    return f\n"
             + "_XF = {'translate': translate, 'rotate': rotate, 'scale': scale}\n"
             + "translate = _xform('translate', translate); rotate = _xform('rotate', rotate); scale = _xform('scale', scale)\n"
             + "for _n in ('rotate_x', 'rotate_y', 'rotate_z'):\n"
             + "    if _n in globals():\n"
             + "        _XF[_n] = globals()[_n]\n"
             + "        globals()[_n] = _xform(_n, globals()[_n])\n"
             + "_mw_reset_matrix = globals().get('reset_matrix')\n"
             + "def reset_matrix(*a):\n"
             + "    if _is_shape(a):\n"
             + "        a[0].ops = []\n"
             + "        return None\n"
             + "    return _mw_reset_matrix(*a)\n"
             + "def _replay(sh):\n"
             + "    if not sh.visible: return\n"
             + "    push_matrix()\n"
             + "    for op, args in sh.ops: _XF[op](*args)\n"
             + "    fl, st, sw = (None, None, None) if sh.plain else (sh.fill, sh.stroke, sh.sweight)\n"
             + "    styled = fl is not None or st is not None or sw is not None\n"
             + "    if styled: push_style()\n"
             + "    if fl is False: _nofill0()\n"
             + "    elif fl is not None: _fill0(*fl)\n"
             + "    if st is False: _nostroke0()\n"
             + "    elif st is not None: _stroke0(*st)\n"
             + "    if sw is not None: _sw0(*sw)\n"
             + "    if sh.kind == 'group':\n"
             + "        for c in sh.children: _replay(c)\n"
             + "    elif sh.kind == 'prim':\n"
             + "        globals()[sh.prim](*sh.args)\n"
             + "    else:\n"
             + "        if sh.skind is not None: _mw_begin_shape(sh.skind)\n"
             + "        else: _mw_begin_shape()\n"
             + "        for v in sh.verts:\n"
             + "            t = v[0]\n"
             + "            if t == 'v': _mw_vertex(*v[1:])\n"
             + "            elif t == 'b': _mw_bezier_vertex(*v[1:])\n"
             + "            elif t == 'c': _mw_curve_vertex(*v[1:])\n"
             + "            elif t == 'q': _mw_quadratic_vertex(*v[1:])\n"
             + "        if sh.close: _mw_end_shape(CLOSE)\n"
             + "        else: _mw_end_shape()\n"
             + "    if styled: pop_style()\n"
             + "    pop_matrix()\n"
             + "_shape_mode = [globals().get('CORNER')]\n"
             + "def shape_mode(m): _shape_mode[0] = m\n"
             + "def _bounds(sh):\n"
             + "    pts = [v[1:3] for v in sh.verts if v[0] == 'v']\n"
             + "    if not pts: return None\n"
             + "    xs = [q[0] for q in pts]; ys = [q[1] for q in pts]\n"
             + "    return min(xs), min(ys), max(xs), max(ys)\n"
             + "def shape(sh, x=0, y=0, *wh):\n"
             + "    push_matrix()\n"
             + "    _XF['translate'](x, y)\n"
             + "    b = _bounds(sh) if sh.kind == 'path' else None\n"
             + "    if b and wh and len(wh) >= 2 and b[2] > b[0] and b[3] > b[1]:\n"
             + "        _XF['scale'](wh[0] / (b[2] - b[0]), wh[1] / (b[3] - b[1]))\n"
             + "        _XF['translate'](-b[0], -b[1])\n"
             + "    elif b and _shape_mode[0] == globals().get('CENTER'):\n"
             + "        _XF['translate'](-(b[0] + b[2]) / 2.0, -(b[1] + b[3]) / 2.0)\n"
             + "    _replay(sh)\n"
             + "    pop_matrix()\n"
             + "def add_child(g, c): g.children.append(c)\n"
             + "def _find_child(g, name):\n"
             + "    for c in g.children:\n"
             + "        if c.name == name: return c\n"
             + "    for c in g.children:\n"
             + "        f = _find_child(c, name)\n"
             + "        if f is not False: return f\n"
             + "    return False\n"
             + "def get_child(g, i): return _find_child(g, i) if isinstance(i, str) else g.children[i]\n"
             + "def get_child_count(g): return len(g.children)\n"
             + "def _vidx(sh): return [i for i, v in enumerate(sh.verts) if v[0] == 'v']\n"
             + "def get_vertex_count(sh): return len(_vidx(sh))\n"
             + "def get_vertex(sh, i): return list(sh.verts[_vidx(sh)[i]][1:])\n"
             + "def set_vertex(sh, i, *xy): sh.verts[_vidx(sh)[i]] = ('v',) + tuple(xy)\n"
             + "def set_visible(sh, b): sh.visible = b is not False\n"
             + "def is_visible(sh): return sh.visible\n"
             + "def _set_plain(sh, b):\n"
             + "    sh.plain = b\n"
             + "    for c in sh.children: _set_plain(c, b)\n"
             + "def disable_style(sh): _set_plain(sh, True)\n"
             + "def enable_style(sh): _set_plain(sh, False)\n"
             + "\n");
        emit("_SVG_NAMED = {'black': (0, 0, 0), 'white': (255, 255, 255), 'red': (255, 0, 0), 'green': (0, 128, 0),\n"
             + "              'lime': (0, 255, 0), 'blue': (0, 0, 255), 'yellow': (255, 255, 0), 'gray': (128, 128, 128),\n"
             + "              'grey': (128, 128, 128), 'orange': (255, 165, 0), 'purple': (128, 0, 128), 'cyan': (0, 255, 255),\n"
             + "              'magenta': (255, 0, 255), 'brown': (165, 42, 42), 'pink': (255, 192, 203), 'navy': (0, 0, 128)}\n"
             + "def _svg_color(v):\n"
             + "    if v is None: return None\n"
             + "    v = v.strip().lower()\n"
             + "    if v in ('none', 'transparent'): return False\n"
             + "    if v.startswith('#'):\n"
             + "        h = v[1:]\n"
             + "        if len(h) == 3: h = ''.join(c * 2 for c in h)\n"
             + "        try: return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16))\n"
             + "        except ValueError: return None\n"
             + "    if v.startswith('rgb'):\n"
             + "        parts = [q.strip() for q in v[v.find('(') + 1:v.rfind(')')].split(',')]\n"
             + "        try: return tuple(int(float(q[:-1]) * 2.55) if q.endswith('%') else int(float(q)) for q in parts[:3])\n"
             + "        except ValueError: return None\n"
             + "    return _SVG_NAMED.get(v)\n"
             + "def _svg_style(el, parent):\n"
             + "    st = dict(parent)\n"
             + "    for k in ('fill', 'stroke', 'stroke-width', 'fill-opacity', 'stroke-opacity', 'opacity'):\n"
             + "        if el.get(k) is not None: st[k] = el.get(k)\n"
             + "    for part in (el.get('style') or '').split(';'):\n"
             + "        if ':' in part:\n"
             + "            k, v = part.split(':', 1)\n"
             + "            st[k.strip()] = v.strip()\n"
             + "    return st\n"
             + "def _svg_float(v, d=1.0):\n"
             + "    try: return float(str(v).replace('px', ''))\n"
             + "    except (TypeError, ValueError): return d\n"
             + "def _svg_apply_style(sh, st):\n"
             + "    op = _svg_float(st.get('opacity', 1))\n"
             + "    f = _svg_color(st.get('fill', 'black'))\n"
             + "    if f is False: sh.fill = False\n"
             + "    elif f is not None:\n"
             + "        fo = _svg_float(st.get('fill-opacity', 1)) * op\n"
             + "        sh.fill = f + ((int(fo * 255),) if fo < 1 else ())\n"
             + "    s = _svg_color(st.get('stroke', 'none'))\n"
             + "    if s is False: sh.stroke = False\n"
             + "    elif s is not None:\n"
             + "        so = _svg_float(st.get('stroke-opacity', 1)) * op\n"
             + "        sh.stroke = s + ((int(so * 255),) if so < 1 else ())\n"
             + "        sh.sweight = (_svg_float(st.get('stroke-width', 1)),)\n"
             + "def _svg_transform(t):\n"
             + "    ops = []\n"
             + "    t = t or ''\n"
             + "    while '(' in t and ')' in t:\n"
             + "        name, rest = t.split('(', 1)\n"
             + "        args_s, t = rest.split(')', 1)\n"
             + "        name = name.strip().strip(',').strip()\n"
             + "        try: nums = [float(q) for q in args_s.replace(',', ' ').split()]\n"
             + "        except ValueError: continue\n"
             + "        if not nums: continue\n"
             + "        if name == 'translate': ops.append(('translate', [nums[0], nums[1] if len(nums) > 1 else 0.0]))\n"
             + "        elif name == 'scale': ops.append(('scale', [nums[0], nums[1] if len(nums) > 1 else nums[0]]))\n"
             + "        elif name == 'rotate':\n"
             + "            a = _math.radians(nums[0])\n"
             + "            if len(nums) == 3: ops += [('translate', [nums[1], nums[2]]), ('rotate', [a]), ('translate', [-nums[1], -nums[2]])]\n"
             + "            else: ops.append(('rotate', [a]))\n"
             + "        elif name == 'matrix' and len(nums) == 6:\n"
             + "            a, b, c, d, e, f = nums\n"
             + "            sx = _math.hypot(a, b)\n"
             + "            sy = (a * d - b * c) / sx if sx else 0.0\n"
             + "            ops += [('translate', [e, f]), ('rotate', [_math.atan2(b, a)]), ('scale', [sx, sy])]\n"
             + "    return ops\n"
             + "def _svg_tokens(d):\n"
             + "    out = []; i = 0; n = len(d)\n"
             + "    while i < n:\n"
             + "        c = d[i]\n"
             + "        if c.isalpha() and c not in 'eE':\n"
             + "            out.append(c); i += 1\n"
             + "        elif c in '+-.0123456789':\n"
             + "            j = i\n"
             + "            if d[j] in '+-': j += 1\n"
             + "            dot = False; exp = False\n"
             + "            while j < n:\n"
             + "                ch = d[j]\n"
             + "                if ch.isdigit(): j += 1\n"
             + "                elif ch == '.' and not dot and not exp:\n"
             + "                    dot = True; j += 1\n"
             + "                elif ch in 'eE' and not exp:\n"
             + "                    exp = True; j += 1\n"
             + "                    if j < n and d[j] in '+-': j += 1\n"
             + "                else: break\n"
             + "            try: out.append(float(d[i:j]))\n"
             + "            except ValueError: pass\n"
             + "            i = max(j, i + 1)\n"
             + "        else: i += 1\n"
             + "    return out\n"
             + "def _svg_arc(x1, y1, rx, ry, phi, fa, fs, x2, y2):\n"
             + "    if rx == 0 or ry == 0: return [(x2, y2)]\n"
             + "    phi = _math.radians(phi); cp = _math.cos(phi); sp = _math.sin(phi)\n"
             + "    dx2 = (x1 - x2) / 2.0; dy2 = (y1 - y2) / 2.0\n"
             + "    x1p = cp * dx2 + sp * dy2; y1p = -sp * dx2 + cp * dy2\n"
             + "    rx = abs(rx); ry = abs(ry)\n"
             + "    lam = x1p * x1p / (rx * rx) + y1p * y1p / (ry * ry)\n"
             + "    if lam > 1:\n"
             + "        k = _math.sqrt(lam); rx *= k; ry *= k\n"
             + "    num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p\n"
             + "    den = rx * rx * y1p * y1p + ry * ry * x1p * x1p\n"
             + "    co = _math.sqrt(max(0.0, num / den)) if den else 0.0\n"
             + "    if bool(fa) == bool(fs): co = -co\n"
             + "    cxp = co * rx * y1p / ry; cyp = -co * ry * x1p / rx\n"
             + "    cx = cp * cxp - sp * cyp + (x1 + x2) / 2.0; cy = sp * cxp + cp * cyp + (y1 + y2) / 2.0\n"
             + "    def ang(ux, uy, vx, vy): return _math.atan2(ux * vy - uy * vx, ux * vx + uy * vy)\n"
             + "    t1 = ang(1.0, 0.0, (x1p - cxp) / rx, (y1p - cyp) / ry)\n"
             + "    dt = ang((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)\n"
             + "    if not fs and dt > 0: dt -= 2 * _math.pi\n"
             + "    elif fs and dt < 0: dt += 2 * _math.pi\n"
             + "    n = max(4, int(abs(dt) / (_math.pi / 16)) + 1)\n"
             + "    pts = []\n"
             + "    for k in range(1, n + 1):\n"
             + "        t = t1 + dt * k / n\n"
             + "        pts.append((cx + rx * _math.cos(t) * cp - ry * _math.sin(t) * sp,\n"
             + "                    cy + rx * _math.cos(t) * sp + ry * _math.sin(t) * cp))\n"
             + "    return pts\n"
             + "def _svg_path(d):\n"
             + "    toks = _svg_tokens(d)\n"
             + "    subs = []; st = {'i': 0, 'cur': None, 'x': 0.0, 'y': 0.0, 'sx': 0.0, 'sy': 0.0, 'lc': None, 'lq': None}\n"
             + "    def num():\n"
             + "        v = toks[st['i']]; st['i'] += 1\n"
             + "        if isinstance(v, str): raise IndexError\n"
             + "        return v\n"
             + "    def add(v):\n"
             + "        if st['cur'] is None:\n"
             + "            st['cur'] = [[('v', st['x'], st['y'])], False]; subs.append(st['cur'])\n"
             + "        st['cur'][0].append(v)\n"
             + "    cmd = None\n"
             + "    while st['i'] < len(toks):\n"
             + "        t = toks[st['i']]\n"
             + "        if isinstance(t, str):\n"
             + "            cmd = t; st['i'] += 1\n"
             + "            if cmd.upper() != 'Z' and st['i'] < len(toks) and isinstance(toks[st['i']], str): continue\n"
             + "        elif cmd is None:\n"
             + "            st['i'] += 1; continue\n"
             + "        C = cmd.upper(); rel = cmd.islower(); x = st['x']; y = st['y']\n"
             + "        ox = x if rel else 0.0; oy = y if rel else 0.0\n"
             + "        try:\n"
             + "            if C == 'Z':\n"
             + "                if st['cur'] is not None: st['cur'][1] = True\n"
             + "                st['x'], st['y'] = st['sx'], st['sy']; st['cur'] = None\n"
             + "                if not isinstance(t, str): st['i'] += 1\n"
             + "            elif C == 'M':\n"
             + "                nx = num() + ox; ny = num() + oy\n"
             + "                st['cur'] = [[('v', nx, ny)], False]; subs.append(st['cur'])\n"
             + "                st['x'], st['y'], st['sx'], st['sy'] = nx, ny, nx, ny\n"
             + "                cmd = 'l' if rel else 'L'\n"
             + "            elif C == 'L':\n"
             + "                nx = num() + ox; ny = num() + oy\n"
             + "                add(('v', nx, ny)); st['x'], st['y'] = nx, ny\n"
             + "            elif C == 'H':\n"
             + "                nx = num() + ox; add(('v', nx, y)); st['x'] = nx\n"
             + "            elif C == 'V':\n"
             + "                ny = num() + oy; add(('v', x, ny)); st['y'] = ny\n"
             + "            elif C in 'CS':\n"
             + "                if C == 'C':\n"
             + "                    x1 = num() + ox; y1 = num() + oy\n"
             + "                else:\n"
             + "                    x1, y1 = (2 * x - st['lc'][0], 2 * y - st['lc'][1]) if st['lc'] else (x, y)\n"
             + "                x2 = num() + ox; y2 = num() + oy; nx = num() + ox; ny = num() + oy\n"
             + "                add(('b', x1, y1, x2, y2, nx, ny)); st['lc'] = (x2, y2); st['x'], st['y'] = nx, ny\n"
             + "            elif C in 'QT':\n"
             + "                if C == 'Q':\n"
             + "                    qx = num() + ox; qy = num() + oy\n"
             + "                else:\n"
             + "                    qx, qy = (2 * x - st['lq'][0], 2 * y - st['lq'][1]) if st['lq'] else (x, y)\n"
             + "                nx = num() + ox; ny = num() + oy\n"
             + "                add(('b', x + 2.0 / 3 * (qx - x), y + 2.0 / 3 * (qy - y),\n"
             + "                     nx + 2.0 / 3 * (qx - nx), ny + 2.0 / 3 * (qy - ny), nx, ny))\n"
             + "                st['lq'] = (qx, qy); st['x'], st['y'] = nx, ny\n"
             + "            elif C == 'A':\n"
             + "                rx = num(); ry = num(); rot = num(); fa = num(); fs = num()\n"
             + "                nx = num() + ox; ny = num() + oy\n"
             + "                for q in _svg_arc(x, y, rx, ry, rot, fa, fs, nx, ny): add(('v',) + q)\n"
             + "                st['x'], st['y'] = nx, ny\n"
             + "            else:\n"
             + "                st['i'] += 1\n"
             + "        except IndexError:\n"
             + "            break\n"
             + "        if C not in 'CS': st['lc'] = None\n"
             + "        if C not in 'QT': st['lq'] = None\n"
             + "    return [(v, c) for v, c in subs if len(v) > 1]\n"
             + "def _svg_build(el, st):\n"
             + "    tag = el.tag.split('}')[-1]\n"
             + "    st = _svg_style(el, st)\n"
             + "    def fnum(k): return _svg_float(el.get(k, 0), 0.0)\n"
             + "    sh = None\n"
             + "    if tag in ('svg', 'g'):\n"
             + "        sh = _PShape('group')\n"
             + "        for ch in el:\n"
             + "            c = _svg_build(ch, st)\n"
             + "            if c is not None: sh.children.append(c)\n"
             + "    elif tag == 'path':\n"
             + "        sh = _PShape('group')\n"
             + "        for verts, closed in _svg_path(el.get('d', '')):\n"
             + "            q = _PShape('path'); q.verts = verts; q.close = closed\n"
             + "            _svg_apply_style(q, st); sh.children.append(q)\n"
             + "    elif tag == 'rect':\n"
             + "        x, y, w, h = fnum('x'), fnum('y'), fnum('width'), fnum('height')\n"
             + "        sh = _PShape('path'); sh.verts = [('v', x, y), ('v', x + w, y), ('v', x + w, y + h), ('v', x, y + h)]\n"
             + "        sh.close = True; _svg_apply_style(sh, st)\n"
             + "    elif tag == 'circle':\n"
             + "        r = fnum('r'); sh = _PShape('prim', 'ellipse', (fnum('cx'), fnum('cy'), 2 * r, 2 * r)); _svg_apply_style(sh, st)\n"
             + "    elif tag == 'ellipse':\n"
             + "        sh = _PShape('prim', 'ellipse', (fnum('cx'), fnum('cy'), 2 * fnum('rx'), 2 * fnum('ry'))); _svg_apply_style(sh, st)\n"
             + "    elif tag == 'line':\n"
             + "        sh = _PShape('path'); sh.verts = [('v', fnum('x1'), fnum('y1')), ('v', fnum('x2'), fnum('y2'))]\n"
             + "        _svg_apply_style(sh, st); sh.fill = False\n"
             + "    elif tag in ('polyline', 'polygon'):\n"
             + "        try: nums = [float(q) for q in (el.get('points') or '').replace(',', ' ').split()]\n"
             + "        except ValueError: nums = []\n"
             + "        sh = _PShape('path'); sh.verts = [('v', nums[k], nums[k + 1]) for k in range(0, len(nums) - 1, 2)]\n"
             + "        sh.close = tag == 'polygon'; _svg_apply_style(sh, st)\n"
             + "        if tag == 'polyline': sh.fill = False\n"
             + "    if sh is not None: sh.ops = _svg_transform(el.get('transform')); sh.name = el.get('id')\n"
             + "    return sh\n"
             + "def _load_svg(path):\n"
             + "    import xml.etree.ElementTree as _ET\n"
             + "    root = _ET.parse(path).getroot()\n"
             + "    sh = _svg_build(root, {})\n"
             + "    w = _svg_float(root.get('width'), 0.0); h = _svg_float(root.get('height'), 0.0)\n"
             + "    if (not w or not h) and root.get('viewBox'):\n"
             + "        try: vb = [float(q) for q in root.get('viewBox').replace(',', ' ').split()]\n"
             + "        except ValueError: vb = []\n"
             + "        if len(vb) == 4: w, h = vb[2], vb[3]\n"
             + "    if w and h: sh.args = (w, h)\n"
             + "    return sh\n"
             + "def _load_obj(path):\n"
             + "    mk = globals().get('create_geometry')\n"
             + "    if mk is None: raise _SchemeError('load-shape: OBJ files need a mewnala build with create-geometry')\n"
             + "    vs = []; tris = []\n"
             + "    with open(path) as fh:\n"
             + "        for line in fh:\n"
             + "            q = line.split()\n"
             + "            if not q: continue\n"
             + "            if q[0] == 'v' and len(q) >= 4: vs.append((float(q[1]), float(q[2]), float(q[3])))\n"
             + "            elif q[0] == 'f' and len(q) >= 4:\n"
             + "                idx = []\n"
             + "                for item in q[1:]:\n"
             + "                    k = int(item.split('/')[0]); idx.append(k - 1 if k > 0 else len(vs) + k)\n"
             + "                for k in range(1, len(idx) - 1): tris.append((idx[0], idx[k], idx[k + 1]))\n"
             + "    g = mk(); n = 0\n"
             + "    for a, b, c in tris:\n"
             + "        A, B, C = vs[a], vs[b], vs[c]\n"
             + "        ux, uy, uz = B[0] - A[0], B[1] - A[1], B[2] - A[2]\n"
             + "        wx, wy, wz = C[0] - A[0], C[1] - A[1], C[2] - A[2]\n"
             + "        nx, ny, nz = uy * wz - uz * wy, uz * wx - ux * wz, ux * wy - uy * wx\n"
             + "        ln = _math.sqrt(nx * nx + ny * ny + nz * nz) or 1.0\n"
             + "        for P in (A, B, C):\n"
             + "            g.normal(nx / ln, ny / ln, nz / ln); g.vertex(*P); g.index(n); n += 1\n"
             + "    return _PShape('geom', g)\n"
             + "def load_shape(name, *a):\n"
             + "    path = _find_data(name)\n"
             + "    low = name.lower()\n"
             + "    if low.endswith('.svg'): return _load_svg(path)\n"
             + "    if low.endswith('.obj'): return _load_obj(path)\n"
             + "    raise _SchemeError('load-shape: only .svg and .obj files are supported, got ' + name)\n"
             + "_replay_base = _replay\n"
             + "def _replay(sh):\n"
             + "    if sh.kind != 'geom': return _replay_base(sh)\n"
             + "    if not sh.visible: return\n"
             + "    push_matrix()\n"
             + "    for op, args in sh.ops: _XF[op](*args)\n"
             + "    fl = None if sh.plain else sh.fill\n"
             + "    styled = fl is not None or (sh.stroke is not None and not sh.plain)\n"
             + "    if styled: push_style()\n"
             + "    if fl is False: _nofill0()\n"
             + "    elif fl is not None: _fill0(*fl)\n"
             + "    globals()['draw_geometry'](sh.prim)\n"
             + "    if styled: pop_style()\n"
             + "    pop_matrix()\n"
             + "_shape_base = shape\n"
             + "def shape(sh, x=0, y=0, *wh):\n"
             + "    if sh.kind == 'group' and len(sh.args) == 2 and len(wh) >= 2 and sh.args[0] and sh.args[1]:\n"
             + "        push_matrix()\n"
             + "        _XF['translate'](x, y)\n"
             + "        _XF['scale'](wh[0] / sh.args[0], wh[1] / sh.args[1])\n"
             + "        _replay(sh)\n"
             + "        pop_matrix()\n"
             + "        return None\n"
             + "    return _shape_base(sh, x, y, *wh)\n"
             + "\n");
        emit("def _mt3(a, b, c, d, t): return a, b, c, d, t, 1.0 - t\n"
             + "if 'bezier_point' not in globals():\n"
             + "    def bezier_point(a, b, c, d, t):\n"
             + "        mt = 1.0 - t\n"
             + "        return mt * mt * mt * a + 3 * mt * mt * t * b + 3 * mt * t * t * c + t * t * t * d\n"
             + "if 'bezier_tangent' not in globals():\n"
             + "    def bezier_tangent(a, b, c, d, t):\n"
             + "        return 3 * t * t * (-a + 3 * b - 3 * c + d) + 6 * t * (a - 2 * b + c) + 3 * (-a + b)\n"
             + "if 'curve_point' not in globals():\n"
             + "    def curve_point(a, b, c, d, t):\n"
             + "        return 0.5 * (2 * b + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (-a + 3 * b - 3 * c + d) * t * t * t)\n"
             + "if 'curve_tangent' not in globals():\n"
             + "    def curve_tangent(a, b, c, d, t):\n"
             + "        return 0.5 * ((-a + c) + 2 * (2 * a - 5 * b + 4 * c - d) * t + 3 * (-a + 3 * b - 3 * c + d) * t * t)\n"
             + "if 'println' not in globals():\n"
             + "    def println(*a):\n"
             + "        _sys.stdout.write(' '.join(_show(x) for x in a) + chr(10)); _sys.stdout.flush()\n"
             + "_mw_emissive = getattr(_mewnala, 'emissive', None)\n"
             + "if _mw_emissive:\n"
             + "    def emissive(*a): return _mw_emissive(*_as_color(a))\n"
             + "if _mw_roughness and 'shininess' not in dir(_mewnala):\n"
             + "    def shininess(s): return _mw_roughness(max(0.0, min(1.0, 1.0 - float(s) / 128.0)))\n"
             + "for _n in ('specular', 'ambient'):\n"
             + "    if _n not in dir(_mewnala): globals()[_n] = _unsupported(_n)\n"
             + "_OBJ_TYPES = tuple(t for t in (getattr(_mewnala, 'Graphics', None), getattr(_mewnala, 'Image', None),\n"
             + "                               getattr(_mewnala, 'Geometry', None)) if isinstance(t, type))\n"
             + "_COLOR_FNS = ('fill', 'stroke', 'background', 'tint')\n"
             + "_DATA_FIRST = ('image', 'texture', 'copy', 'blend', 'mask')\n"
             + "def _on_gpu(f):\n"
             + "    # an image loaded or made in this frame is only on the graphics card after a flush\n"
             + "    try: return f()\n"
             + "    except RuntimeError as e:\n"
             + "        if str(e) != 'Image not found': raise\n"
             + "        _mewnala._get_graphics().flush()\n"
             + "        return f()\n"
             + "_IMG_T = getattr(_mewnala, 'Image', ())\n"
             + "_img_read = [False]\n"
             + "def _img_access(name):\n"
             + "    # reading an image's pixels makes mewnala upload them again on the next flush, over anything\n"
             + "    # written after the read: get that flush done before writing\n"
             + "    if name in ('get', 'load_pixels', 'pixels'): _img_read[0] = True\n"
             + "    elif name in ('set', 'update_pixels', 'update_raw') and _img_read[0]:\n"
             + "        _mewnala._get_graphics().flush(); _img_read[0] = False\n"
             + "def _objfirst(name, base):\n"
             + "    def f(*a, **k):\n"
             + "        if name in _DATA_FIRST and not isinstance(a[0], _VEC_T) and not (len(a) > 1 and isinstance(a[1], _OBJ_TYPES)):\n"
             + "            if base is not None: return base(*a, **k)\n"
             + "        if name == 'background' and len(a) == 1 and base is not None: return base(*a, **k)\n"
             + "        if a and isinstance(a[0], _OBJ_TYPES) and hasattr(a[0], name):\n"
             + "            rest = a[1:]\n"
             + "            if name in _COLOR_FNS: rest = _as_color(rest)\n"
             + "            if isinstance(a[0], _IMG_T): _img_access(name)\n"
             + "            return _on_gpu(lambda: getattr(a[0], name)(*rest, **k))\n"
             + "        if base is None:\n"
             + "            raise _SchemeError(name.replace('_', '-') + ': needs an image, graphics or geometry as its first argument')\n"
             + "        return base(*a, **k)\n"
             + "    return f\n"
             + "_obj_methods = _builtins.set()\n"
             + "for _t in _OBJ_TYPES: _obj_methods |= {m for m in dir(_t) if not m.startswith('_') and callable(getattr(_t, m, None))}\n"
             + "for _n in sorted(_obj_methods):\n"
             + "    _cur = globals().get(_n)\n"
             + "    if _cur is None: globals()[_n] = _objfirst(_n, None)\n"
             + "    elif callable(_cur) and not isinstance(_cur, type): globals()[_n] = _objfirst(_n, _cur)\n"
             + "\n");
        emit("_GFX_T = getattr(_mewnala, 'Graphics', None)\n"
             + "_pg_images = {}\n"
             + "def _dim(x, *names):\n"
             + "    for n in names:\n"
             + "        v = getattr(x, n, None)\n"
             + "        if callable(v):\n"
             + "            try: v = v()\n"
             + "            except Exception: v = None\n"
             + "        if isinstance(v, (int, float)) and v > 0: return int(v)\n"
             + "    return None\n"
             + "def _as_image(x):\n"
             + "    if _GFX_T is None or not isinstance(x, _GFX_T): return x\n"
             + "    img = _pg_images.get(id(x))\n"
             + "    if img is None:\n"
             + "        w = _dim(x, 'width', 'pixel_width'); h = _dim(x, 'height', 'pixel_height')\n"
             + "        if not w or not h: raise _SchemeError('image: could not tell the size of this graphics buffer')\n"
             + "        img = globals()['create_image'](w, h)\n"
             + "        _pg_images[id(x)] = img\n"
             + "    img.copy_from(x)\n"
             + "    return img\n"
             + "def _gfx_as_data(base):\n"
             + "    def f(*a, **k):\n"
             + "        if a and _GFX_T is not None:\n"
             + "            if len(a) > 1 and isinstance(a[0], _OBJ_TYPES) and isinstance(a[1], _GFX_T):\n"
             + "                a = (a[0], _as_image(a[1])) + a[2:]\n"
             + "            elif isinstance(a[0], _GFX_T) and not (len(a) > 1 and isinstance(a[1], _OBJ_TYPES)):\n"
             + "                a = (_as_image(a[0]),) + a[1:]\n"
             + "        return base(*a, **k)\n"
             + "    return f\n"
             + "for _n in ('image', 'texture'):\n"
             + "    if callable(globals().get(_n)): globals()[_n] = _gfx_as_data(globals()[_n])\n"
             + "\n");
        emit("_VEC_T = ()\n"
             + "def _defv0(name, fn): return globals().get(name, fn)\n"
             + "def _defv(name, fn):\n"
             + "    if name not in globals(): globals()[name] = fn\n"
             + "_abs = _defv0('_abs', lambda x: _builtins.abs(x))\n"
             + "assoc = _defv0('assoc', lambda x, al, eq=None: next((q for q in al if (eq or _op.eq)(car(q), x)), False))\n"
             + "assq = _defv0('assq', lambda x, al: next((q for q in al if _eqv(car(q), x)), False))\n"
             + "assv = _defv0('assv', lambda x, al: next((q for q in al if _eqv(car(q), x)), False))\n"
             + "boolean_p = _defv0('boolean_p', lambda x: isinstance(x, bool))\n"
             + "ceiling = _defv0('ceiling', lambda x: _math.ceil(x))\n"
             + "eq_p = _defv0('eq_p', lambda a, b: _eqv(a, b))\n"
             + "eqv_p = _defv0('eqv_p', lambda a, b: _eqv(a, b))\n"
             + "equal_p = _defv0('equal_p', lambda a, b: a == b)\n"
             + "error = _defv0('error', _err)\n"
             + "exact = _defv0('exact', lambda x: int(_builtins.round(x)) if isinstance(x, float) else x)\n"
             + "inexact = _defv0('inexact', lambda x: float(x))\n"
             + "expt = _defv0('expt', lambda a, b: a ** b)\n"
             + "for_each = _defv0('for_each', _for_each)\n"
             + "gcd = _defv0('gcd', lambda *a: _math.gcd(*[int(x) for x in a]))\n"
             + "lcm = _defv0('lcm', lambda *a: _math.lcm(*[int(x) for x in a]) if a else 1)\n"
             + "integer_p = _defv0('integer_p', lambda x: not isinstance(x, bool) and (isinstance(x, int) or (isinstance(x, float) and x.is_integer())))\n"
             + "iota = _defv0('iota', lambda n, start=0, step=1: [start + i * step for i in range(int(n))])\n"
             + "last_pair = _defv0('last_pair', lambda l: list(l)[-1:])\n"
             + "_list = _defv0('_list', lambda *a: list(a))\n"
             + "list_copy = _defv0('list_copy', lambda l: list(l))\n"
             + "list_ref = _defv0('list_ref', lambda l, k: l[k])\n"
             + "list_tail = _defv0('list_tail', lambda l, k: _tail(l, k) if k else l)\n"
             + "list_p = _defv0('list_p', lambda x: isinstance(x, _SEQ))\n"
             + "make_string = _defv0('make_string', lambda n, c=' ': str(c) * int(n))\n"
             + "member = _defv0('member', lambda x, l, test=None: _member(x, l, test or (lambda a, b: a == b)))\n"
             + "memq = _defv0('memq', lambda x, l: _member(x, l, _eqv))\n"
             + "memv = _defv0('memv', lambda x, l: _member(x, l, _eqv))\n"
             + "modulo = _defv0('modulo', lambda a, b: a % b)\n"
             + "newline = _defv0('newline', _newline)\n"
             + "_not = _defv0('_not', lambda x: x is False)\n"
             + "null_p = _defv0('null_p', is_null)\n"
             + "pair_p = _defv0('pair_p', is_pair)\n"
             + "quotient = _defv0('quotient', _quot)\n"
             + "remainder = _defv0('remainder', _rem)\n"
             + "rational_p = _defv0('rational_p', lambda x: isinstance(x, (int, float)) and not isinstance(x, bool))\n"
             + "real_p = _defv0('real_p', lambda x: isinstance(x, (int, float)) and not isinstance(x, bool))\n"
             + "reverse = _defv0('reverse', lambda l: list(reversed(list(l))))\n"
             + "_round = _defv0('_round', lambda x: _builtins.round(x))\n"
             + "string_downcase = _defv0('string_downcase', lambda t: t.lower())\n"
             + "string_upcase = _defv0('string_upcase', lambda t: t.upper())\n"
             + "def _no_string_set(*a): raise _SchemeError('string-set!: strings cannot be changed in place; build a new string instead')\n"
             + "string_set = _defv0('string_set', _no_string_set)\n"
             + "string_lt__p = _defv0('string_lt__p', _chain(_op.lt)); string_eq__p = _defv0('string_eq__p', _chain(_op.eq)); string_gt__p = _defv0('string_gt__p', _chain(_op.gt))\n"
             + "symbol_to_string = _defv0('symbol_to_string', lambda t: str.__str__(t))\n"
             + "truncate = _defv0('truncate', lambda x: _math.trunc(x))\n"
             + "vector_set = _defv0('vector_set', lambda v, i, x: v.__setitem__(i, x))\n"
             + "apply = _defv0('apply', lambda f, *a: f(*(list(a[:-1]) + list(a[-1]))) if a else f())\n"
             + "_exit = _defv0('_exit', lambda *a: exit())\n"
             + "_filter = _defv0('_filter', lambda f, l: list(_builtin_filter(f, l)))\n"
             + "def _sort_any(x, *r):\n"
             + "    if callable(x): return list_sort(x, r[0])\n"
             + "    if r and callable(r[0]): return list_sort(r[0], x)\n"
             + "    if r: n = int(r[0]); return sorted(list(x)[:n]) + list(x)[n:]\n"
             + "    return sorted(x)\n"
             + "sort = _defv0('sort', _sort_any)\n"
             + "_set = _defv0('_set', lambda *a: globals()['set'](*a))\n"
             + "_hex = _defv0('_hex', lambda *a: globals()['hex'](*a))\n"
             + "_V2 = globals().get('Vec2'); _V3 = globals().get('Vec3')\n"
             + "_VEC_T = tuple(t for t in (_V2, _V3) if isinstance(t, type))\n"
             + "_OBJ_TYPES = _OBJ_TYPES + _VEC_T\n"
             + "for _t in _VEC_T:\n"
             + "    for _n in dir(_t):\n"
             + "        if _n.startswith('_') or not callable(getattr(_t, _n, None)): continue\n"
             + "        _cur = globals().get(_n)\n"
             + "        if _cur is not None and getattr(_cur, '__qualname__', '').startswith('_objfirst'): continue\n"
             + "        if _cur is None: _cur = getattr(_builtins, _n, None)\n"
             + "        if isinstance(_cur, type): continue\n"
             + "        globals()[_n] = _objfirst(_n, _cur)\n"
             + "def _vstatic(cls, name, *a):\n"
             + "    if cls is None: raise _SchemeError(name.replace('_', '-') + ': vectors need the fork build of mewnala')\n"
             + "    return getattr(cls, name)(*a)\n"
             + "def from_angle(a, *r): return _vstatic(_V2, 'from_angle', a)\n"
             + "def random2_d(): return _vstatic(_V2, 'random')\n"
             + "def random3_d(): return _vstatic(_V3, 'random')\n"
             + "add = globals().get('add')\n"
             + "sub = globals().get('sub')\n"
             + "mult = globals().get('mult')\n"
             + "div = globals().get('div')\n"
             + "normalize = globals().get('normalize')\n"
             + "limit = globals().get('limit')\n"
             + "set_mag = globals().get('set_mag')\n"
             + "mag_sq = globals().get('mag_sq')\n"
             + "cross = globals().get('cross')\n"
             + "dot = globals().get('dot')\n"
             + "angle_between = globals().get('angle_between')\n"
             + "heading = globals().get('heading')\n"
             + "equals = globals().get('equals')\n"
             + "def vec_x(v): return v.x\n"
             + "def vec_y(v): return v.y\n"
             + "def vec_z(v): return v.z\n"
             + "def set_vec_x(v, a): v.x = a\n"
             + "def set_vec_y(v, a): v.y = a\n"
             + "def set_vec_z(v, a): v.z = a\n"
             + "if 'link' not in globals():\n"
             + "    def link(url, *a):\n"
             + "        import webbrowser; webbrowser.open(str(url))\n"
             + "def _obj_attr(n, o):\n"
             + "    if type(o).__name__ == '_PShape' and n in ('width', 'height'):\n"
             + "        return o.args[0 if n == 'width' else 1] if o.kind == 'group' and len(o.args) >= 2 else 0\n"
             + "    if n == 'pixels' and isinstance(o, _IMG_T): _img_access(n)\n"
             + "    v = _on_gpu(lambda: getattr(o, n))\n"
             + "    return v() if callable(v) else v\n"
             + "_mw_vec2 = globals().get('vec2'); _mw_vec3b = globals().get('vec3')\n"
             + "if _mw_vec2 and _mw_vec3b:\n"
             + "    def PVector(x=0.0, y=0.0, *z):\n"
             + "        return _mw_vec3b(float(x), float(y), float(z[0])) if z else _mw_vec2(float(x), float(y))\n"
             + "P_vector = globals().get('PVector')\n"
             + "\n");
        emit("import xml.etree.ElementTree as _ET, threading as _threading, subprocess as _sp\n"
             + "class _Table:\n"
             + "    __slots__ = ('columns', 'data')\n"
             + "    def __init__(t, columns=None, data=None):\n"
             + "        t.columns = list(columns or []); t.data = data if data is not None else []\n"
             + "    def __repr__(t): return '#<table ' + str(len(t.data)) + ' rows>'\n"
             + "class _TableRow:\n"
             + "    __slots__ = ('table', 'i')\n"
             + "    def __init__(r, table, i): r.table = table; r.i = i\n"
             + "    def __repr__(r): return '#<table-row ' + str(r.i) + '>'\n"
             + "class _XML:\n"
             + "    __slots__ = ('el',)\n"
             + "    def __init__(x, el): x.el = el\n"
             + "    def __repr__(x): return '#<xml ' + str(x.el.tag) + '>'\n"
             + "class _Writer:\n"
             + "    __slots__ = ('fh',)\n"
             + "    def __init__(w, fh): w.fh = fh\n"
             + "    def write(w, t): w.fh.write(t)\n"
             + "    def __repr__(w): return '#<writer>'\n"
             + "def _tcol(t, c):\n"
             + "    if isinstance(c, str):\n"
             + "        if c not in t.columns: raise _SchemeError('table: no column named ' + c)\n"
             + "        return t.columns.index(c)\n"
             + "    return int(c)\n"
             + "def _tcell(t, row, col):\n"
             + "    vals = t.data[int(row)]; k = _tcol(t, col)\n"
             + "    return vals[k] if k < len(vals) else ''\n"
             + "def _tset(t, row, col, v):\n"
             + "    row = int(row)\n"
             + "    while len(t.data) <= row: t.data.append([])\n"
             + "    vals = t.data[row]; k = _tcol(t, col)\n"
             + "    while len(vals) <= k: vals.append('')\n"
             + "    vals[k] = v\n"
             + "def load_table(name, options=''):\n"
             + "    delim = chr(9) if ('tsv' in options or name.endswith('.tsv')) else ','\n"
             + "    with open(_find_data(name), encoding='utf-8', newline='') as fh:\n"
             + "        rows = [r for r in _csv.reader(fh, delimiter=delim)]\n"
             + "    if 'header' in options and rows: return _Table(rows[0], rows[1:])\n"
             + "    return _Table([], rows)\n"
             + "def create_table(): return _Table()\n"
             + "def save_table(t, name, options=''):\n"
             + "    delim = chr(9) if ('tsv' in options or name.endswith('.tsv')) else ','\n"
             + "    with open(_out_path(name), 'w', encoding='utf-8', newline='') as fh:\n"
             + "        w = _csv.writer(fh, delimiter=delim)\n"
             + "        if t.columns: w.writerow(t.columns)\n"
             + "        for r in t.data: w.writerow([x if isinstance(x, str) else _txt(x) for x in r])\n"
             + "def get_row_count(t): return len(t.data)\n"
             + "def get_column_count(t): return len(t.columns) if t.columns else max((len(r) for r in t.data), default=0)\n"
             + "def get_column_title(t, i): return t.columns[int(i)] if int(i) < len(t.columns) else ''\n"
             + "def add_column(t, title=''):\n"
             + "    t.columns.append(title)\n"
             + "    for r in t.data: r.append('')\n"
             + "def add_row(t, *vals):\n"
             + "    if vals and isinstance(vals[0], _TableRow): row = list(vals[0].table.data[vals[0].i])\n"
             + "    elif vals and isinstance(vals[0], _SEQ): row = list(vals[0])\n"
             + "    elif vals: row = list(vals)\n"
             + "    else: row = [''] * len(t.columns)\n"
             + "    t.data.append(row)\n"
             + "    return _TableRow(t, len(t.data) - 1)\n"
             + "def remove_row(t, i): del t.data[int(i)]\n"
             + "def get_row(t, i): return _TableRow(t, int(i))\n"
             + "def rows(t): return [_TableRow(t, i) for i in range(len(t.data))]\n"
             + "def find_row(t, value, col):\n"
             + "    k = _tcol(t, col)\n"
             + "    for i, r in enumerate(t.data):\n"
             + "        if k < len(r) and _txt(r[k]) == _txt(value): return _TableRow(t, i)\n"
             + "    return False\n"
             + "def _to_int(v):\n"
             + "    try: return int(float(v))\n"
             + "    except (TypeError, ValueError): return 0\n"
             + "def _to_float(v):\n"
             + "    try: return float(v)\n"
             + "    except (TypeError, ValueError): return float('nan')\n"
             + "def _to_str(v): return v if isinstance(v, str) else _txt(v)\n"
             + "def _to_bool(v): return v if isinstance(v, bool) else str(v).strip().lower() == 'true'\n"
             + "def _same(v): return v\n"
             + "def _get(x, a, conv, fname):\n"
             + "    if isinstance(x, _Table): return conv(_tcell(x, a[0], a[1]))\n"
             + "    if isinstance(x, _TableRow): return conv(_tcell(x.table, x.i, a[0]))\n"
             + "    if isinstance(x, dict):\n"
             + "        if a[0] in x: return conv(x[a[0]])\n"
             + "        if len(a) > 1: return a[1]\n"
             + "        raise _SchemeError(fname + ': no key ' + _show(a[0], True))\n"
             + "    if isinstance(x, _XML):\n"
             + "        v = x.el.get(a[0])\n"
             + "        if v is None: return a[1] if len(a) > 1 else (False if conv is _to_str else conv(0))\n"
             + "        return conv(v)\n"
             + "    if isinstance(x, _SEQ): return conv(x[int(a[0])])\n"
             + "    raise _SchemeError(fname + ': expects a table, table row, JSON object, XML or list, got ' + _show(x, True))\n"
             + "def _put(x, a, conv, fname):\n"
             + "    if isinstance(x, _Table): _tset(x, a[0], a[1], conv(a[2])); return None\n"
             + "    if isinstance(x, _TableRow): _tset(x.table, x.i, a[0], conv(a[1])); return None\n"
             + "    if isinstance(x, dict): x[a[0]] = conv(a[1]); return None\n"
             + "    if isinstance(x, _XML): x.el.set(a[0], _to_str(a[1])); return None\n"
             + "    if isinstance(x, list):\n"
             + "        idx = int(a[0])\n"
             + "        while len(x) <= idx: x.append(None)\n"
             + "        x[idx] = conv(a[1]); return None\n"
             + "    raise _SchemeError(fname + ': expects a table, table row, JSON object, XML or list, got ' + _show(x, True))\n"
             + "def get_int(x, *a): return _get(x, a, _to_int, 'get-int')\n"
             + "def get_float(x, *a): return _get(x, a, _to_float, 'get-float')\n"
             + "def get_string(x, *a): return _get(x, a, _to_str, 'get-string')\n"
             + "def get_boolean(x, *a): return _get(x, a, _to_bool, 'get-boolean')\n"
             + "def get_json_object(x, *a): return _get(x, a, _same, 'get-json-object')\n"
             + "def get_json_array(x, *a): return _get(x, a, _same, 'get-json-array')\n"
             + "def set_int(x, *a): return _put(x, a, _to_int, 'set-int')\n"
             + "def set_float(x, *a): return _put(x, a, _to_float, 'set-float')\n"
             + "def set_string(x, *a): return _put(x, a, _to_str, 'set-string')\n"
             + "def set_boolean(x, *a): return _put(x, a, _to_bool, 'set-boolean')\n"
             + "def set_json_object(x, *a): return _put(x, a, _same, 'set-json-object')\n"
             + "def set_json_array(x, *a): return _put(x, a, _same, 'set-json-array')\n"
             + "def has_key(d, k): return k in d\n"
             + "def keys(d): return list(d.keys())\n"
             + "def has_value(x, v): return v in (x.values() if isinstance(x, dict) else x)\n"
             + "def remove(x, k):\n"
             + "    if isinstance(x, dict): return x.pop(k, False)\n"
             + "    return x.pop(int(k))\n"
             + "def increment(d, k, n=1): d[k] = d.get(k, 0) + n\n"
             + "def parse_json_object(t): return _from_json(_json.loads(t))\n"
             + "parse_json_array = parse_json_object\n"
             + "load_json_object = load_json; load_json_array = load_json\n"
             + "def save_json_object(a, b): return save_json(a, b) if isinstance(a, str) else save_json(b, a)\n"
             + "save_json_array = save_json_object\n"
             + "def load_xml(name): return _XML(_ET.parse(_find_data(name)).getroot())\n"
             + "def parse_xml(t): return _XML(_ET.fromstring(t))\n"
             + "def save_xml(x, name): _ET.ElementTree(x.el).write(_out_path(name), encoding='utf-8', xml_declaration=True)\n"
             + "def get_name(x): return x.el.tag\n"
             + "def get_content(x): return x.el.text or ''\n"
             + "def set_content(x, t): x.el.text = _to_str(t)\n"
             + "def get_children(x, name=None): return [_XML(c) for c in (x.el.findall(name) if name else list(x.el))]\n"
             + "def has_attribute(x, k): return k in x.el.attrib\n"
             + "def list_attributes(x): return list(x.el.attrib)\n"
             + "_get_child_shape = get_child; _get_child_count_shape = get_child_count\n"
             + "def get_child(x, k):\n"
             + "    if isinstance(x, _XML):\n"
             + "        if isinstance(k, int):\n"
             + "            kids = list(x.el)\n"
             + "            return _XML(kids[k]) if 0 <= k < len(kids) else False\n"
             + "        c = x.el.find(k)\n"
             + "        return _XML(c) if c is not None else False\n"
             + "    return _get_child_shape(x, k)\n"
             + "def get_child_count(x): return len(list(x.el)) if isinstance(x, _XML) else _get_child_count_shape(x)\n"
             + "def concat(a, b): return list(a) + list(b)\n"
             + "def subset(a, start, count=None):\n"
             + "    lst = list(a); start = int(start)\n"
             + "    return lst[start:] if count is None else lst[start:start + int(count)]\n"
             + "def shuffle(a):\n"
             + "    b = list(a); _random.shuffle(b); return b\n"
             + "def sort_reverse(a): return sorted(a, reverse=True)\n"
             + "def print_array(a):\n"
             + "    for i, v in enumerate(a): _sys.stdout.write('[' + str(i) + '] ' + _show(v, True) + chr(10))\n"
             + "    _sys.stdout.flush()\n"
             + "def lower(x): return [v.lower() for v in x] if isinstance(x, _SEQ) else x.lower()\n"
             + "def upper(x): return [v.upper() for v in x] if isinstance(x, _SEQ) else x.upper()\n"
             + "def to_string(x): return _show(x)\n"
             + "def create_writer(name): return _Writer(open(_out_path(name), 'w', encoding='utf-8'))\n"
             + "def create_reader(name):\n"
             + "    with open(_find_data(name), encoding='utf-8') as fh: return open_input_string(fh.read())\n"
             + "_println_base = println\n"
             + "def println(*a):\n"
             + "    if a and isinstance(a[0], _Writer):\n"
             + "        a[0].fh.write(' '.join(_show(x) for x in a[1:]) + chr(10)); return None\n"
             + "    return _println_base(*a)\n"
             + "_flush_base = globals().get('flush')\n"
             + "def flush(*a):\n"
             + "    if a and isinstance(a[0], _Writer): a[0].fh.flush(); return None\n"
             + "    if _flush_base: return _flush_base(*a)\n"
             + "def close(x):\n"
             + "    if isinstance(x, _Writer): x.fh.close()\n"
             + "def launch(*a):\n"
             + "    try:\n"
             + "        if len(a) == 1:\n"
             + "            if _sys.platform == 'darwin': _sp.Popen(['open', str(a[0])])\n"
             + "            elif _os.name == 'nt': _os.startfile(str(a[0]))\n"
             + "            else: _sp.Popen(['xdg-open', str(a[0])])\n"
             + "        else: _sp.Popen([str(x) for x in a])\n"
             + "        return True\n"
             + "    except Exception:\n"
             + "        return False\n"
             + "def thread(f):\n"
             + "    fn = globals().get(f.replace('-', '_')) if isinstance(f, str) else f\n"
             + "    if not callable(fn): raise _SchemeError('thread: no function named ' + _show(f, True))\n"
             + "    _threading.Thread(target=fn, daemon=True).start()\n"
             + "def request_image(name, *a): return load_image(name)\n"
             + "def get_clipboard():\n"
             + "    for cmd in (['xclip', '-o', '-selection', 'clipboard'], ['xsel', '-ob'], ['wl-paste', '-n'], ['pbpaste']):\n"
             + "        try: return _sp.run(cmd, capture_output=True, text=True, timeout=2).stdout\n"
             + "        except Exception: pass\n"
             + "    return ''\n"
             + "def set_clipboard(t):\n"
             + "    for cmd in (['xclip', '-selection', 'clipboard'], ['xsel', '-ib'], ['wl-copy'], ['pbcopy']):\n"
             + "        try:\n"
             + "            _sp.run(cmd, input=_to_str(t), text=True, timeout=2, check=True); return True\n"
             + "        except Exception: pass\n"
             + "    return False\n"
             + "def print_matrix(*a):\n"
             + "    gm = globals().get('get_matrix')\n"
             + "    _sys.stdout.write(_show(gm()) if gm else '(no matrix available)')\n"
             + "    _sys.stdout.write(chr(10)); _sys.stdout.flush()\n"
             + "for _n in ('bezier_detail', 'curve_detail', 'sphere_detail', 'curve_tightness', 'hint', 'clip', 'no_clip',\n"
             + "           'text_mode', 'texture_mode', 'texture_wrap', 'shader', 'reset_shader', 'frustum', 'print_camera',\n"
             + "           'print_projection', 'begin_raw', 'end_raw', 'begin_record', 'end_record', 'disable_style',\n"
             + "           'enable_style', 'select_input', 'select_output', 'select_folder', 'create_input', 'create_output',\n"
             + "           'save_stream'):\n"
             + "    if _n not in globals(): globals()[_n] = _unsupported(_n.replace('_', '-'))\n"
             + "\n");
        emit("_mw_create_material = globals().get('create_material'); _mw_material_fn = globals().get('material')\n"
             + "_mw_unlit = globals().get('unlit')\n"
             + "_shader_mats = {}\n"
             + "if _mw_create_material and _mw_material_fn:\n"
             + "    def shader(sh, *a):\n"
             + "        m = _shader_mats.get(id(sh))\n"
             + "        if m is None:\n"
             + "            m = _mw_create_material(sh); _shader_mats[id(sh)] = (sh, m)\n"
             + "        else:\n"
             + "            m = m[1]\n"
             + "        return _mw_material_fn(m)\n"
             + "    def reset_shader(*a):\n"
             + "        if _lit_frame[0] and _mw_roughness: return _mw_roughness(0.9)\n"
             + "        if _mw_unlit: return _mw_unlit()\n"
             + "def hint(*a): return None\n"
             + "def frustum(left, right, bottom, top, near, far):\n"
             + "    pf = globals().get('perspective')\n"
             + "    if pf and abs(left + right) < 1e-9 and abs(bottom + top) < 1e-9 and near > 0:\n"
             + "        return pf(2.0 * _math.atan(top / near), (right - left) / (top - bottom), near, far)\n"
             + "    return _unsupported('frustum (asymmetric)')()\n"
             + "_tight = [0.0]\n"
             + "_tight_notice = _unsupported('curve-tightness for drawn curves')\n"
             + "def curve_tightness(t):\n"
             + "    _tight[0] = float(t)\n"
             + "    return None\n"
             + "def curve_point(a, b, c, d, t):\n"
             + "    k = (1.0 - _tight[0]) / 2.0\n"
             + "    m1 = k * (c - a); m2 = k * (d - b); t2 = t * t; t3 = t2 * t\n"
             + "    return (2 * t3 - 3 * t2 + 1) * b + (t3 - 2 * t2 + t) * m1 + (-2 * t3 + 3 * t2) * c + (t3 - t2) * m2\n"
             + "def curve_tangent(a, b, c, d, t):\n"
             + "    k = (1.0 - _tight[0]) / 2.0\n"
             + "    m1 = k * (c - a); m2 = k * (d - b); t2 = t * t\n"
             + "    return (6 * t2 - 6 * t) * b + (3 * t2 - 4 * t + 1) * m1 + (-6 * t2 + 6 * t) * c + (3 * t2 - 2 * t) * m2\n"
             + "\n");
        emit("def _restore_builtin_bases():\n"
             + "    fixed = []\n"
             + "    for n in dir(_builtins):\n"
             + "        if n.startswith('_'): continue\n"
             + "        cur = globals().get(n)\n"
             + "        if cur is None or not getattr(cur, '__qualname__', '').startswith('_objfirst'): continue\n"
             + "        cells = [c.cell_contents for c in (cur.__closure__ or ())]\n"
             + "        if None in cells:\n"
             + "            globals()[n] = _objfirst(n, getattr(_builtins, n)); fixed.append(n)\n"
             + "    return fixed\n"
             + "_restore_builtin_bases()\n"
             + "\n");
        emit("for _k, _v in (('SHAPE', 'shape'), ('MODEL', 'model'), ('IMAGE', 'image')): globals().setdefault(_k, _v)\n"
             + "SHAPE = globals().get('SHAPE'); MODEL = globals().get('MODEL'); IMAGE = globals().get('IMAGE')\n"
             + "_vnotice_z = _unsupported('vertex with z (3D shape vertices)')\n"
             + "_vnotice_uv = _unsupported('vertex with texture coordinates')\n"
             + "_vtx_raw = _mw_vertex\n"
             + "_last_pt = [None]\n"
             + "_bdetail = [None]; _cdetail = [None]; _curve_buf = []\n"
             + "def _T_vertex(*a):\n"
             + "    n = len(a)\n"
             + "    if n == 3: _vnotice_z()\n"
             + "    elif n == 4: _vnotice_uv()\n"
             + "    elif n >= 5: _vnotice_z(); _vnotice_uv()\n"
             + "    _last_pt[0] = (a[0], a[1])\n"
             + "    return _vtx_raw(a[0], a[1])\n"
             + "_bez_raw = _mw_bezier_vertex; _curve_raw = _mw_curve_vertex\n"
             + "def _T_bezier_vertex(cx1, cy1, cx2, cy2, x, y):\n"
             + "    n = _bdetail[0]; p0 = _last_pt[0]\n"
             + "    if not n or p0 is None:\n"
             + "        _last_pt[0] = (x, y)\n"
             + "        return _bez_raw(cx1, cy1, cx2, cy2, x, y) if _bez_raw else _T_vertex(x, y)\n"
             + "    for i in range(1, n + 1):\n"
             + "        t = i / float(n)\n"
             + "        _T_vertex(bezier_point(p0[0], cx1, cx2, x, t), bezier_point(p0[1], cy1, cy2, y, t))\n"
             + "def _T_curve_vertex(x, y):\n"
             + "    if not _cdetail[0] and _tight[0] == 0.0 and _curve_raw:\n"
             + "        return _curve_raw(x, y)\n"
             + "    _curve_buf.append((x, y))\n"
             + "    if len(_curve_buf) < 4: return None\n"
             + "    a, b, c, d = _curve_buf[-4:]; n = _cdetail[0] or 20\n"
             + "    for i in range(0 if len(_curve_buf) == 4 else 1, n + 1):\n"
             + "        t = i / float(n)\n"
             + "        _T_vertex(curve_point(a[0], b[0], c[0], d[0], t), curve_point(a[1], b[1], c[1], d[1], t))\n"
             + "_bs_raw = _mw_begin_shape; _es_raw = _mw_end_shape\n"
             + "def _T_begin_shape(*a):\n"
             + "    _last_pt[0] = None; del _curve_buf[:]\n"
             + "    return _bs_raw(*a)\n"
             + "def _T_end_shape(*a):\n"
             + "    del _curve_buf[:]\n"
             + "    return _es_raw(*a)\n"
             + "_mw_vertex = _T_vertex; _mw_bezier_vertex = _T_bezier_vertex; _mw_curve_vertex = _T_curve_vertex\n"
             + "_mw_begin_shape = _T_begin_shape; _mw_end_shape = _T_end_shape\n"
             + "def _rewrap(name, fn): return _objfirst(name, fn) if name in _obj_methods else fn\n"
             + "vertex = _rewrap('vertex', _rec('v', _T_vertex))\n"
             + "bezier_vertex = _rewrap('bezier_vertex', _rec('b', _T_bezier_vertex))\n"
             + "curve_vertex = _rewrap('curve_vertex', _rec('c', _T_curve_vertex))\n"
             + "def bezier_detail(n): _bdetail[0] = max(1, int(n))\n"
             + "def curve_detail(n): _cdetail[0] = max(1, int(n))\n"
             + "_sdetail = [None]\n"
             + "def sphere_detail(ures, vres=None): _sdetail[0] = (int(ures), int(vres if vres is not None else ures))\n"
             + "_sphere_base = globals().get('sphere')\n"
             + "if _sphere_base:\n"
             + "    def sphere(*a):\n"
             + "        if a and isinstance(a[0], _OBJ_TYPES): return _sphere_base(*a)\n"
             + "        if _sdetail[0] and len(a) == 1: return _sphere_base(a[0], *_sdetail[0])\n"
             + "        return _sphere_base(*a)\n"
             + "_tex_wrap = [None]; _tex_wrapped = {}\n"
             + "_tex_mode = [IMAGE]\n"
             + "def texture_wrap(mode): _tex_wrap[0] = mode\n"
             + "def texture_mode(mode): _tex_mode[0] = mode\n"
             + "_texture_base = globals().get('texture')\n"
             + "_Sampler = getattr(_mewnala, 'Sampler', None)\n"
             + "if _texture_base:\n"
             + "    def texture(*a, **k):\n"
             + "        if a and _tex_wrap[0] is not None and _Sampler is not None and hasattr(a[0], 'sampler'):\n"
             + "            key = (id(a[0]), _tex_wrap[0])\n"
             + "            if key not in _tex_wrapped:\n"
             + "                try:\n"
             + "                    a[0].sampler(_Sampler(wrap=_tex_wrap[0])); _tex_wrapped[key] = True\n"
             + "                except Exception: _tex_wrapped[key] = False\n"
             + "        return _texture_base(*a, **k)\n"
             + "_text_mode = [MODEL]\n"
             + "def text_mode(m): _text_mode[0] = m\n"
             + "_text_base = text\n"
             + "_bc = globals().get('begin_contour'); _ec = globals().get('end_contour')\n"
             + "def _text_shape(c, x, y):\n"
             + "    paths = _gfx().text_to_paths(_txt(c), float(x), float(y))\n"
             + "    groups = [paths] if (_bc and _ec) else [[q] for q in paths]\n"
             + "    for grp in groups:\n"
             + "        _T_begin_shape()\n"
             + "        for i, path in enumerate(grp):\n"
             + "            if i > 0: _bc()\n"
             + "            cur = None\n"
             + "            for cmd in path:\n"
             + "                op = cmd[0]\n"
             + "                if op in ('M', 'L'):\n"
             + "                    _vtx_raw(cmd[1], cmd[2]); cur = (cmd[1], cmd[2])\n"
             + "                elif op == 'Q' and cur is not None and _bez_raw:\n"
             + "                    qx, qy, ex, ey = cmd[1], cmd[2], cmd[3], cmd[4]\n"
             + "                    _bez_raw(cur[0] + 2.0 / 3 * (qx - cur[0]), cur[1] + 2.0 / 3 * (qy - cur[1]),\n"
             + "                             ex + 2.0 / 3 * (qx - ex), ey + 2.0 / 3 * (qy - ey), ex, ey); cur = (ex, ey)\n"
             + "                elif op == 'C' and _bez_raw:\n"
             + "                    _bez_raw(*cmd[1:7]); cur = (cmd[5], cmd[6])\n"
             + "            if i > 0: _ec()\n"
             + "        _T_end_shape(CLOSE)\n"
             + "def text(c, *r):\n"
             + "    if True:  # SHAPE only matters for vector output, which SchemeMode does not have\n"
             + "        return _text_base(c, *r)\n"
             + "    return _text_shape(c, r[0], r[1])\n"
             + "_scm_wrap_base10 = _scm_wrap\n"
             + "def _scm_wrap(g):\n"
             + "    _scm_wrap_base10(g)\n"
             + "    wm = g.get('window_moved'); d = g.get('draw')\n"
             + "    if wm and d:\n"
             + "        lastp = [None]\n"
             + "        def dw():\n"
             + "            now = (getattr(_mewnala, 'window_x', None), getattr(_mewnala, 'window_y', None))\n"
             + "            if lastp[0] is not None and now != lastp[0]: wm()\n"
             + "            lastp[0] = now\n"
             + "            return d()\n"
             + "        g['draw'] = dw\n"
             + "\n");
        emit("_cur_tex = [None]\n"
             + "def _T_vertex(*a):\n"
             + "    a = list(a)\n"
             + "    if len(a) in (4, 5) and _tex_mode[0] == IMAGE and _cur_tex[0]:\n"
             + "        w, h = _cur_tex[0]\n"
             + "        a[-2] = a[-2] / float(w); a[-1] = a[-1] / float(h)\n"
             + "    _last_pt[0] = (a[0], a[1])\n"
             + "    return _vtx_raw(*a)\n"
             + "_mw_vertex = _T_vertex\n"
             + "vertex = _rewrap('vertex', _rec('v', _T_vertex))\n"
             + "_texture_base2 = texture\n"
             + "def _texture_track(*a, **k):\n"
             + "    if a and not isinstance(a[0], (int, float)) and not isinstance(a[0], _PShape):\n"
             + "        w = _dim(a[0], 'width', 'pixel_width'); h = _dim(a[0], 'height', 'pixel_height')\n"
             + "        _cur_tex[0] = (w, h) if w and h else None\n"
             + "    return _texture_base2(*a, **k)\n"
             + "texture = _rewrap('texture', _texture_track)\n"
             + "_no_texture_base = globals().get('no_texture')\n"
             + "if _no_texture_base:\n"
             + "    def _no_texture_track(*a):\n"
             + "        _cur_tex[0] = None\n"
             + "        return _no_texture_base(*a)\n"
             + "    no_texture = _rewrap('no_texture', _no_texture_track)\n"
             + "\n");
        emit("_shape_open = [False]; _tex_in_shape = [False]\n"
             + "_bs_prev = _mw_begin_shape; _es_prev = _mw_end_shape\n"
             + "def _T_begin_shape2(*a):\n"
             + "    _shape_open[0] = True; _tex_in_shape[0] = False\n"
             + "    return _bs_prev(*a)\n"
             + "def _T_end_shape2(*a):\n"
             + "    r = _es_prev(*a)\n"
             + "    if _tex_in_shape[0] and _no_texture_base:\n"
             + "        _no_texture_base(); _cur_tex[0] = None\n"
             + "    _shape_open[0] = False; _tex_in_shape[0] = False\n"
             + "    return r\n"
             + "_mw_begin_shape = _T_begin_shape2; _mw_end_shape = _T_end_shape2\n"
             + "_texture_track_prev = _texture_track\n"
             + "def _texture_track2(*a, **k):\n"
             + "    if _shape_open[0]: _tex_in_shape[0] = True\n"
             + "    return _texture_track_prev(*a, **k)\n"
             + "texture = _rewrap('texture', _texture_track2)\n"
             + "\n");
        emit("_frustum_fallback = frustum\n"
             + "def frustum(left, right, bottom, top, near, far):\n"
             + "    g = _gfx()\n"
             + "    if hasattr(g, 'frustum'):\n"
             + "        return g.frustum(float(left), float(right), float(bottom), float(top), float(near), float(far))\n"
             + "    return _frustum_fallback(left, right, bottom, top, near, far)\n"
             + "\n");
        emit("_Q = chr(34); _BS = chr(92); _NL = chr(10)\n"
             + "_io = __import__('io')\n"
             + "for _k, _v in (('PDF', 'pdf'), ('SVG', 'svg'), ('DXF', 'dxf')): globals().setdefault(_k, _v)\n"
             + "PDF = globals().get('PDF'); SVG = globals().get('SVG'); DXF = globals().get('DXF')\n"
             + "class _Rec:\n"
             + "    def __init__(r, kind, path, w, h):\n"
             + "        r.kind = kind; r.path = path; r.w = w; r.h = h; r.ops = []\n"
             + "        r.fill = (1.0, 1.0, 1.0, 1.0); r.stroke = (0.0, 0.0, 0.0, 1.0); r.weight = 1.0\n"
             + "        r.m = [1.0, 0.0, 0.0, 1.0, 0.0, 0.0]; r.stack = []; r.tsize = 12.0\n"
             + "        r.rmode = globals().get('CORNER'); r.emode = globals().get('CENTER'); r.shape = None\n"
             + "    def __repr__(r): return '#<recorder ' + str(r.kind) + '>'\n"
             + "_rec = [None]\n"
             + "def _rec_col(*a):\n"
             + "    c = a[0] if (len(a) == 1 and not isinstance(a[0], (int, float))) else color(*a)\n"
             + "    return tuple(float(x) for x in _rgba(c))\n"
             + "def _rec_mul(m, n):\n"
             + "    a, b, c, d, e, f = m; A, B, C, D, E, F = n\n"
             + "    return [a * A + c * B, b * A + d * B, a * C + c * D, b * C + d * D, a * E + c * F + e, b * E + d * F + f]\n"
             + "def _rec_op(kind, geom, fill=True, stroke=True, fill_override=None):\n"
             + "    r = _rec[0]\n"
             + "    if r is None: return\n"
             + "    f = fill_override if fill_override is not None else (r.fill if fill else None)\n"
             + "    r.ops.append((kind, list(r.m), f, r.stroke if stroke else None, r.weight, geom, r.tsize))\n"
             + "def _rec_wrap(name, hook):\n"
             + "    base = globals().get(name)\n"
             + "    if base is None: return\n"
             + "    def f(*a, **k):\n"
             + "        res = base(*a, **k)\n"
             + "        if _rec[0] is not None and not (a and isinstance(a[0], _OBJ_TYPES + (_PShape,))):\n"
             + "            try: hook(*a)\n"
             + "            except Exception: pass\n"
             + "        return res\n"
             + "    globals()[name] = f\n"
             + "def _h_fill(*a): _rec[0].fill = _rec_col(*a)\n"
             + "def _h_nofill(*a): _rec[0].fill = None\n"
             + "def _h_stroke(*a): _rec[0].stroke = _rec_col(*a)\n"
             + "def _h_nostroke(*a): _rec[0].stroke = None\n"
             + "def _h_weight(w, *a): _rec[0].weight = float(w)\n"
             + "def _h_background(*a):\n"
             + "    r = _rec[0]; col = _rec_col(*a)\n"
             + "    r.ops.append(('rect', [1.0, 0.0, 0.0, 1.0, 0.0, 0.0], col, None, 0.0, (0.0, 0.0, r.w, r.h), r.tsize))\n"
             + "def _h_translate(x, y, *z): _rec[0].m = _rec_mul(_rec[0].m, [1.0, 0.0, 0.0, 1.0, float(x), float(y)])\n"
             + "def _h_rotate(t, *a):\n"
             + "    c = _math.cos(t); s = _math.sin(t)\n"
             + "    _rec[0].m = _rec_mul(_rec[0].m, [c, s, -s, c, 0.0, 0.0])\n"
             + "def _h_scale(sx, sy=None, *a):\n"
             + "    sy = sx if sy is None else sy\n"
             + "    _rec[0].m = _rec_mul(_rec[0].m, [float(sx), 0.0, 0.0, float(sy), 0.0, 0.0])\n"
             + "def _h_pushm(*a): _rec[0].stack.append(('m', list(_rec[0].m)))\n"
             + "def _h_push(*a):\n"
             + "    r = _rec[0]; r.stack.append(('all', list(r.m), r.fill, r.stroke, r.weight))\n"
             + "def _h_pop(*a):\n"
             + "    r = _rec[0]\n"
             + "    if not r.stack: return\n"
             + "    top = r.stack.pop(); r.m = top[1]\n"
             + "    if top[0] == 'all': r.fill, r.stroke, r.weight = top[2], top[3], top[4]\n"
             + "def _h_resetm(*a): _rec[0].m = [1.0, 0.0, 0.0, 1.0, 0.0, 0.0]\n"
             + "def _h_rmode(m): _rec[0].rmode = m\n"
             + "def _h_emode(m): _rec[0].emode = m\n"
             + "def _box(mode, x, y, w, h, default_center):\n"
             + "    C = globals().get('CENTER'); CS = globals().get('CORNERS'); R = globals().get('RADIUS')\n"
             + "    if mode == C: return x - w / 2.0, y - h / 2.0, w, h\n"
             + "    if mode == CS: return x, y, w - x, h - y\n"
             + "    if mode == R: return x - w, y - h, w * 2, h * 2\n"
             + "    return x, y, w, h\n"
             + "def _h_rect(x, y, w, h, *rad):\n"
             + "    bx, by, bw, bh = _box(_rec[0].rmode, x, y, w, h, False)\n"
             + "    _rec_op('rect', (bx, by, bw, bh))\n"
             + "def _h_ellipse(x, y, w, h):\n"
             + "    bx, by, bw, bh = _box(_rec[0].emode, x, y, w, h, True)\n"
             + "    _rec_op('ellipse', (bx + bw / 2.0, by + bh / 2.0, bw / 2.0, bh / 2.0))\n"
             + "def _h_circle(x, y, d): _h_ellipse(x, y, d, d)\n"
             + "def _h_square(*a):\n"
             + "    if len(a) == 3: _h_rect(a[0], a[1], a[2], a[2])\n"
             + "def _h_line(*a):\n"
             + "    if len(a) >= 4: _rec_op('poly', ([(a[0], a[1]), (a[2], a[3])], False), fill=False)\n"
             + "def _h_point(x, y, *a):\n"
             + "    r = _rec[0]\n"
             + "    if r.stroke is None: return\n"
             + "    _rec_op('ellipse', (x, y, r.weight / 2.0, r.weight / 2.0), stroke=False, fill_override=r.stroke)\n"
             + "def _h_triangle(x1, y1, x2, y2, x3, y3): _rec_op('poly', ([(x1, y1), (x2, y2), (x3, y3)], True))\n"
             + "def _h_quad(x1, y1, x2, y2, x3, y3, x4, y4): _rec_op('poly', ([(x1, y1), (x2, y2), (x3, y3), (x4, y4)], True))\n"
             + "def _h_arc(x, y, w, h, a0, a1, *mode):\n"
             + "    bx, by, bw, bh = _box(_rec[0].emode, x, y, w, h, True)\n"
             + "    cx = bx + bw / 2.0; cy = by + bh / 2.0; n = max(8, int(abs(a1 - a0) / (_math.pi / 24)) + 1)\n"
             + "    pts = [(cx + bw / 2.0 * _math.cos(a0 + (a1 - a0) * i / n), cy + bh / 2.0 * _math.sin(a0 + (a1 - a0) * i / n)) for i in range(n + 1)]\n"
             + "    _rec_op('poly', ([(cx, cy)] + pts, True) if _rec[0].fill is not None else (pts, False))\n"
             + "def _h_begin_shape(*a): _rec[0].shape = {'kind': a[0] if a else None, 'segs': []}\n"
             + "def _h_vertex(x, y, *a):\n"
             + "    sh = _rec[0].shape\n"
             + "    if sh is not None: sh['segs'].append(('v', x, y))\n"
             + "def _h_bezier_vertex(cx1, cy1, cx2, cy2, x, y):\n"
             + "    sh = _rec[0].shape\n"
             + "    if sh is not None: sh['segs'].append(('c', cx1, cy1, cx2, cy2, x, y))\n"
             + "def _h_end_shape(*a):\n"
             + "    r = _rec[0]; sh = r.shape; r.shape = None\n"
             + "    if not sh or not sh['segs']: return\n"
             + "    close = bool(a) and a[0] == globals().get('CLOSE')\n"
             + "    kind = sh['kind']; segs = sh['segs']\n"
             + "    pts = [(q[-2], q[-1]) for q in segs]\n"
             + "    if kind == globals().get('TRIANGLES'):\n"
             + "        for i in range(0, len(pts) - 2, 3): _rec_op('poly', (pts[i:i + 3], True))\n"
             + "    elif kind == globals().get('LINES'):\n"
             + "        for i in range(0, len(pts) - 1, 2): _rec_op('poly', (pts[i:i + 2], False), fill=False)\n"
             + "    elif kind == globals().get('POINTS'):\n"
             + "        for q in pts: _h_point(q[0], q[1])\n"
             + "    else:\n"
             + "        _rec_op('path', (segs, close))\n"
             + "def _h_text(c, x, y, *a): _rec_op('text', (_txt(c), float(x), float(y)), stroke=False)\n"
             + "def _h_tsize(n): _rec[0].tsize = float(n)\n"
             + "for _n, _h in (('fill', _h_fill), ('no_fill', _h_nofill), ('stroke', _h_stroke), ('no_stroke', _h_nostroke),\n"
             + "               ('stroke_weight', _h_weight), ('background', _h_background), ('translate', _h_translate),\n"
             + "               ('rotate', _h_rotate), ('scale', _h_scale), ('push_matrix', _h_pushm), ('pop_matrix', _h_pop),\n"
             + "               ('push', _h_push), ('pop', _h_pop), ('reset_matrix', _h_resetm), ('rect_mode', _h_rmode),\n"
             + "               ('ellipse_mode', _h_emode), ('rect', _h_rect), ('ellipse', _h_ellipse), ('circle', _h_circle),\n"
             + "               ('square', _h_square), ('line', _h_line), ('point', _h_point), ('triangle', _h_triangle),\n"
             + "               ('quad', _h_quad), ('arc', _h_arc), ('begin_shape', _h_begin_shape), ('vertex', _h_vertex),\n"
             + "               ('bezier_vertex', _h_bezier_vertex), ('end_shape', _h_end_shape), ('text', _h_text),\n"
             + "               ('text_size', _h_tsize)):\n"
             + "    _rec_wrap(_n, _h)\n"
             + "def _num(v): return ('%.3f' % v).rstrip('0').rstrip('.') if isinstance(v, float) else str(v)\n"
             + "def _at(k, v): return ' ' + k + '=' + _Q + str(v) + _Q\n"
             + "def _esc_xml(t): return t.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')\n"
             + "def _svg_paint(f, st, w):\n"
             + "    out = ''\n"
             + "    if f is None: out += _at('fill', 'none')\n"
             + "    else:\n"
             + "        out += _at('fill', 'rgb(%d,%d,%d)' % tuple(int(round(x * 255)) for x in f[:3]))\n"
             + "        if f[3] < 1: out += _at('fill-opacity', _num(f[3]))\n"
             + "    if st is None: out += _at('stroke', 'none')\n"
             + "    else:\n"
             + "        out += _at('stroke', 'rgb(%d,%d,%d)' % tuple(int(round(x * 255)) for x in st[:3])) + _at('stroke-width', _num(w))\n"
             + "        if st[3] < 1: out += _at('stroke-opacity', _num(st[3]))\n"
             + "    return out\n"
             + "def _path_d(segs, close):\n"
             + "    d = []\n"
             + "    for i, q in enumerate(segs):\n"
             + "        if q[0] == 'v': d.append(('M ' if i == 0 else 'L ') + _num(float(q[1])) + ' ' + _num(float(q[2])))\n"
             + "        else: d.append('C ' + ' '.join(_num(float(v)) for v in q[1:]))\n"
             + "    if close: d.append('Z')\n"
             + "    return ' '.join(d)\n"
             + "def _rec_write_svg(r):\n"
             + "    out = ['<svg xmlns=' + _Q + 'http://www.w3.org/2000/svg' + _Q + _at('width', _num(float(r.w))) + _at('height', _num(float(r.h)))\n"
             + "           + _at('viewBox', '0 0 ' + _num(float(r.w)) + ' ' + _num(float(r.h))) + '>']\n"
             + "    for kind, m, f, st, w, g, ts in r.ops:\n"
             + "        tr = _at('transform', 'matrix(' + ' '.join(_num(float(v)) for v in m) + ')')\n"
             + "        if kind == 'rect': el = '<rect' + _at('x', _num(float(g[0]))) + _at('y', _num(float(g[1]))) + _at('width', _num(float(g[2]))) + _at('height', _num(float(g[3])))\n"
             + "        elif kind == 'ellipse': el = '<ellipse' + _at('cx', _num(float(g[0]))) + _at('cy', _num(float(g[1]))) + _at('rx', _num(float(g[2]))) + _at('ry', _num(float(g[3])))\n"
             + "        elif kind == 'poly':\n"
             + "            el = '<' + ('polygon' if g[1] else 'polyline') + _at('points', ' '.join(_num(float(a)) + ',' + _num(float(b)) for a, b in g[0]))\n"
             + "        elif kind == 'path': el = '<path' + _at('d', _path_d(g[0], g[1]))\n"
             + "        elif kind == 'text':\n"
             + "            out.append('<text' + _at('x', _num(g[1])) + _at('y', _num(g[2])) + _at('font-size', _num(ts)) + _at('font-family', 'Helvetica, Arial, sans-serif')\n"
             + "                       + tr + _svg_paint(f, None, w) + '>' + _esc_xml(g[0]) + '</text>')\n"
             + "            continue\n"
             + "        elif kind == 'image':\n"
             + "            uri = _img_data_uri(g[0])\n"
             + "            if uri: out.append('<image' + _at('x', _num(g[1])) + _at('y', _num(g[2])) + _at('width', _num(g[3])) + _at('height', _num(g[4])) + _at('href', uri) + tr + '/>')\n"
             + "            continue\n"
             + "        else: continue\n"
             + "        out.append(el + tr + _svg_paint(f, st, w) + '/>')\n"
             + "    out.append('</svg>')\n"
             + "    with open(r.path, 'w', encoding='utf-8') as fh: fh.write(_NL.join(out) + _NL)\n"
             + "def _pdf_str(t): return '(' + t.replace(_BS, _BS + _BS).replace('(', _BS + '(').replace(')', _BS + ')') + ')'\n"
             + "def _rec_write_pdf(r):\n"
             + "    k = 0.5523\n"
             + "    ops = ['1 0 0 -1 0 ' + _num(float(r.h)) + ' cm']\n"
             + "    for kind, m, f, st, w, g, ts in r.ops:\n"
             + "        ops.append('q ' + ' '.join(_num(float(v)) for v in m) + ' cm')\n"
             + "        if f is not None: ops.append('%s %s %s rg' % tuple(_num(x) for x in f[:3]))\n"
             + "        if st is not None: ops.append('%s %s %s RG %s w' % (tuple(_num(x) for x in st[:3]) + (_num(float(w)),)))\n"
             + "        paint = 'B' if (f is not None and st is not None) else ('f' if f is not None else ('S' if st is not None else 'n'))\n"
             + "        if kind == 'rect': ops.append(' '.join(_num(float(v)) for v in g) + ' re ' + paint)\n"
             + "        elif kind == 'ellipse':\n"
             + "            cx, cy, rx, ry = (float(v) for v in g)\n"
             + "            ops.append(_num(cx + rx) + ' ' + _num(cy) + ' m')\n"
             + "            for (ax, ay, bx, by, ex, ey) in ((cx + rx, cy + k * ry, cx + k * rx, cy + ry, cx, cy + ry),\n"
             + "                                             (cx - k * rx, cy + ry, cx - rx, cy + k * ry, cx - rx, cy),\n"
             + "                                             (cx - rx, cy - k * ry, cx - k * rx, cy - ry, cx, cy - ry),\n"
             + "                                             (cx + k * rx, cy - ry, cx + rx, cy - k * ry, cx + rx, cy)):\n"
             + "                ops.append(' '.join(_num(v) for v in (ax, ay, bx, by, ex, ey)) + ' c')\n"
             + "            ops.append('h ' + paint)\n"
             + "        elif kind == 'poly':\n"
             + "            pts = g[0]\n"
             + "            ops.append(' '.join(_num(float(a)) + ' ' + _num(float(b)) + (' m' if i == 0 else ' l') for i, (a, b) in enumerate(pts)))\n"
             + "            ops.append(('h ' + paint) if g[1] else ('S' if st is not None else 'n'))\n"
             + "        elif kind == 'path':\n"
             + "            for i, q in enumerate(g[0]):\n"
             + "                if q[0] == 'v': ops.append(_num(float(q[1])) + ' ' + _num(float(q[2])) + (' m' if i == 0 else ' l'))\n"
             + "                else: ops.append(' '.join(_num(float(v)) for v in q[1:]) + ' c')\n"
             + "            ops.append(('h ' + paint) if g[1] else ('S' if st is not None else 'n'))\n"
             + "        elif kind == 'text' and f is not None:\n"
             + "            ops.append('BT /F1 ' + _num(float(ts)) + ' Tf 1 0 0 -1 ' + _num(g[1]) + ' ' + _num(g[2]) + ' Tm ' + _pdf_str(g[0]) + ' Tj ET')\n"
             + "        ops.append('Q')\n"
             + "    content = _NL.join(ops).encode('latin-1', 'replace')\n"
             + "    objs = ['<< /Type /Catalog /Pages 2 0 R >>',\n"
             + "            '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',\n"
             + "            '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ' + _num(float(r.w)) + ' ' + _num(float(r.h)) + '] /Contents 5 0 R /Resources << /Font << /F1 4 0 R >> >> >>',\n"
             + "            '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>']\n"
             + "    out = bytearray(b'%PDF-1.4' + _NL.encode())\n"
             + "    offs = []\n"
             + "    for i, o in enumerate(objs, 1):\n"
             + "        offs.append(len(out)); out += (str(i) + ' 0 obj' + _NL + o + _NL + 'endobj' + _NL).encode('latin-1')\n"
             + "    offs.append(len(out))\n"
             + "    out += ('5 0 obj' + _NL + '<< /Length ' + str(len(content)) + ' >>' + _NL + 'stream' + _NL).encode('latin-1') + content + (_NL + 'endstream' + _NL + 'endobj' + _NL).encode('latin-1')\n"
             + "    xref = len(out)\n"
             + "    out += ('xref' + _NL + '0 6' + _NL + '0000000000 65535 f ' + _NL).encode('latin-1')\n"
             + "    for o in offs: out += ('%010d 00000 n ' % o + _NL).encode('latin-1')\n"
             + "    out += ('trailer' + _NL + '<< /Size 6 /Root 1 0 R >>' + _NL + 'startxref' + _NL + str(xref) + _NL + '%%EOF' + _NL).encode('latin-1')\n"
             + "    with open(r.path, 'wb') as fh: fh.write(bytes(out))\n"
             + "_dxf_notice = _unsupported('DXF recording')\n"
             + "def begin_record(renderer, filename):\n"
             + "    if renderer not in (PDF, SVG):\n"
             + "        return _dxf_notice()\n"
             + "    _rec[0] = _Rec(renderer, _out_path(filename), globals().get('width', 100), globals().get('height', 100))\n"
             + "    return _rec[0]\n"
             + "def end_record(*a):\n"
             + "    r = _rec[0]; _rec[0] = None\n"
             + "    if r is None: return None\n"
             + "    if r.kind == SVG: _rec_write_svg(r)\n"
             + "    else: _rec_write_pdf(r)\n"
             + "begin_raw = begin_record; end_raw = end_record\n"
             + "def _dialog(kind, prompt):\n"
             + "    title = _to_str(prompt)\n"
             + "    if kind == 'open': cmds = [['zenity', '--file-selection', '--title=' + title], ['kdialog', '--getopenfilename', '.', '--title', title]]\n"
             + "    elif kind == 'save': cmds = [['zenity', '--file-selection', '--save', '--confirm-overwrite', '--title=' + title], ['kdialog', '--getsavefilename', '.', '--title', title]]\n"
             + "    else: cmds = [['zenity', '--file-selection', '--directory', '--title=' + title], ['kdialog', '--getexistingdirectory', '.', '--title', title]]\n"
             + "    for cmd in cmds:\n"
             + "        try: res = _sp.run(cmd, capture_output=True, text=True)\n"
             + "        except FileNotFoundError: continue\n"
             + "        out = res.stdout.strip()\n"
             + "        return out if res.returncode == 0 and out else False\n"
             + "    _sys.stdout.flush()\n"
             + "    print('file dialogs need zenity or kdialog installed', file=_sys.stderr)\n"
             + "    return False\n"
             + "def _select(kind, prompt, cb):\n"
             + "    fn = globals().get(cb.replace('-', '_')) if isinstance(cb, str) else cb\n"
             + "    def run():\n"
             + "        path = _dialog(kind, prompt)\n"
             + "        if callable(fn): fn(path)\n"
             + "    _threading.Thread(target=run, daemon=True).start()\n"
             + "def select_input(prompt, cb, *r): _select('open', prompt, cb)\n"
             + "def select_output(prompt, cb, *r): _select('save', prompt, cb)\n"
             + "def select_folder(prompt, cb, *r): _select('folder', prompt, cb)\n"
             + "class _ByteIn:\n"
             + "    __slots__ = ('fh',)\n"
             + "    def __init__(b, fh): b.fh = fh\n"
             + "    def __repr__(b): return '#<input-stream>'\n"
             + "class _ByteOut:\n"
             + "    __slots__ = ('fh',)\n"
             + "    def __init__(b, fh): b.fh = fh\n"
             + "    def __repr__(b): return '#<output-stream>'\n"
             + "def _fetch(src):\n"
             + "    t = _to_str(src)\n"
             + "    if t.startswith(('http://', 'https://')):\n"
             + "        import urllib.request as _ur\n"
             + "        return _ur.urlopen(t).read()\n"
             + "    with open(_find_data(t), 'rb') as fh: return fh.read()\n"
             + "def create_input(name):\n"
             + "    try: return _ByteIn(_io.BytesIO(_fetch(name)))\n"
             + "    except Exception: return False\n"
             + "def create_output(name): return _ByteOut(open(_out_path(name), 'wb'))\n"
             + "def read_u8(p):\n"
             + "    b = p.fh.read(1)\n"
             + "    return b[0] if b else _eof\n"
             + "def peek_u8(p):\n"
             + "    pos = p.fh.tell(); b = p.fh.read(1); p.fh.seek(pos)\n"
             + "    return b[0] if b else _eof\n"
             + "def write_u8(b, p): p.fh.write(bytes([int(b) & 255]))\n"
             + "def close_port(p):\n"
             + "    if hasattr(p, 'fh'): p.fh.close()\n"
             + "close_input_port = close_port; close_output_port = close_port\n"
             + "_close_prev = close\n"
             + "def close(x):\n"
             + "    if isinstance(x, (_ByteIn, _ByteOut)): return x.fh.close()\n"
             + "    return _close_prev(x)\n"
             + "def save_stream(target, source):\n"
             + "    try:\n"
             + "        data = _fetch(source)\n"
             + "        with open(_out_path(target), 'wb') as fh: fh.write(data)\n"
             + "        return True\n"
             + "    except Exception:\n"
             + "        return False\n"
             + "_cam_args = [None]; _proj_args = [None]\n"
             + "_camera_rec = camera\n"
             + "def camera(*a):\n"
             + "    _cam_args[0] = a if a else None\n"
             + "    return _camera_rec(*a)\n"
             + "for _pn in ('perspective', 'ortho', 'frustum'):\n"
             + "    _pb = globals().get(_pn)\n"
             + "    if _pb:\n"
             + "        def _mk(name, base):\n"
             + "            def f(*a):\n"
             + "                _proj_args[0] = (name, a)\n"
             + "                return base(*a)\n"
             + "            return f\n"
             + "        globals()[_pn] = _mk(_pn, _pb)\n"
             + "def _print_mat(rows):\n"
             + "    for row in rows: _sys.stdout.write(' '.join('%10.4f' % v for v in row) + _NL)\n"
             + "    _sys.stdout.flush()\n"
             + "def print_camera():\n"
             + "    w = float(globals().get('width', 100)); h = float(globals().get('height', 100))\n"
             + "    zc = (h / 2.0) / _math.tan(_math.pi / 6)\n"
             + "    a = _cam_args[0] or (w / 2, h / 2, zc, w / 2, h / 2, 0.0, 0.0, 1.0, 0.0)\n"
             + "    ex, ey, ez, cx, cy, cz = (float(v) for v in a[:6])\n"
             + "    ux, uy, uz = (float(v) for v in a[6:9]) if len(a) >= 9 else (0.0, 1.0, 0.0)\n"
             + "    fx, fy, fz = cx - ex, cy - ey, cz - ez; fl = _math.sqrt(fx * fx + fy * fy + fz * fz) or 1.0\n"
             + "    fx, fy, fz = fx / fl, fy / fl, fz / fl\n"
             + "    sx, sy, sz = fy * uz - fz * uy, fz * ux - fx * uz, fx * uy - fy * ux; sl = _math.sqrt(sx * sx + sy * sy + sz * sz) or 1.0\n"
             + "    sx, sy, sz = sx / sl, sy / sl, sz / sl\n"
             + "    tx, ty, tz = sy * fz - sz * fy, sz * fx - sx * fz, sx * fy - sy * fx\n"
             + "    _print_mat([[sx, sy, sz, -(sx * ex + sy * ey + sz * ez)], [tx, ty, tz, -(tx * ex + ty * ey + tz * ez)],\n"
             + "                [-fx, -fy, -fz, fx * ex + fy * ey + fz * ez], [0.0, 0.0, 0.0, 1.0]])\n"
             + "def print_projection():\n"
             + "    w = float(globals().get('width', 100)); h = float(globals().get('height', 100))\n"
             + "    zc = (h / 2.0) / _math.tan(_math.pi / 6)\n"
             + "    name, a = _proj_args[0] or ('perspective', (_math.pi / 3, w / h, zc / 10, zc * 10))\n"
             + "    a = [float(v) for v in a]\n"
             + "    if name == 'perspective':\n"
             + "        fov, asp, n, f = (a + [_math.pi / 3, w / h, zc / 10, zc * 10][len(a):])[:4]\n"
             + "        t = 1.0 / _math.tan(fov / 2)\n"
             + "        _print_mat([[t / asp, 0, 0, 0], [0, t, 0, 0], [0, 0, (f + n) / (n - f), 2 * f * n / (n - f)], [0, 0, -1, 0]])\n"
             + "    elif name == 'ortho':\n"
             + "        l, r, b, t, n, f = (a + [-w / 2, w / 2, -h / 2, h / 2, 0.0, max(w, h)][len(a):])[:6]\n"
             + "        _print_mat([[2 / (r - l), 0, 0, -(r + l) / (r - l)], [0, 2 / (t - b), 0, -(t + b) / (t - b)], [0, 0, -2 / (f - n), -(f + n) / (f - n)], [0, 0, 0, 1]])\n"
             + "    else:\n"
             + "        l, r, b, t, n, f = a[:6]\n"
             + "        _print_mat([[2 * n / (r - l), 0, (r + l) / (r - l), 0], [0, 2 * n / (t - b), (t + b) / (t - b), 0], [0, 0, (f + n) / (n - f), 2 * f * n / (n - f)], [0, 0, -1, 0]])\n"
             + "\n");
        emit("def _conv_each(fn):\n"
             + "    def f(x, *r):\n"
             + "        if isinstance(x, _SEQ) and not isinstance(x, str): return [fn(v) for v in x]\n"
             + "        return fn(x)\n"
             + "    return f\n"
             + "def _to_int1(v):\n"
             + "    if isinstance(v, bool): return 1 if v else 0\n"
             + "    if isinstance(v, _Char): return ord(v)\n"
             + "    if isinstance(v, str):\n"
             + "        try: return int(float(v.strip()))\n"
             + "        except ValueError: return 0\n"
             + "    try: return int(v)\n"
             + "    except (TypeError, ValueError): return 0\n"
             + "def _to_float1(v):\n"
             + "    if isinstance(v, bool): return 1.0 if v else 0.0\n"
             + "    if isinstance(v, _Char): return float(ord(v))\n"
             + "    try: return float(v)\n"
             + "    except (TypeError, ValueError): return float('nan')\n"
             + "def _to_bool1(v):\n"
             + "    if isinstance(v, bool): return v\n"
             + "    if isinstance(v, str): return v.strip().lower() == 'true'\n"
             + "    try: return float(v) != 0\n"
             + "    except (TypeError, ValueError): return False\n"
             + "def _to_byte1(v):\n"
             + "    b = _to_int1(v) & 255\n"
             + "    return b - 256 if b > 127 else b\n"
             + "def _to_char1(v):\n"
             + "    if isinstance(v, str): return _Char(v[0]) if v else _Char(chr(0))\n"
             + "    return _Char(chr(_to_int1(v) & 65535))\n"
             + "def _to_str1(v):\n"
             + "    if v is True: return 'true'\n"
             + "    if v is False: return 'false'\n"
             + "    if isinstance(v, str): return str.__str__(v)\n"
             + "    return _show(v)\n"
             + "_int = _conv_each(_to_int1); _float = _conv_each(_to_float1); boolean = _conv_each(_to_bool1)\n"
             + "byte = _conv_each(_to_byte1); char = _conv_each(_to_char1); _str = _conv_each(_to_str1)\n"
             + "def delay(ms): _time.sleep(max(0.0, float(ms)) / 1000.0)\n"
             + "def array_copy(src, *a):\n"
             + "    if len(a) == 1: dst = a[0]; sp = 0; dp = 0; n = len(src)\n"
             + "    elif len(a) == 2: dst, n = a; sp = 0; dp = 0\n"
             + "    else: sp, dst, dp, n = a[0], a[1], a[2], a[3]\n"
             + "    for i in range(int(n)): dst[int(dp) + i] = src[int(sp) + i]\n"
             + "def expand(lst, n=None):\n"
             + "    lst = list(lst)\n"
             + "    n = int(n) if n is not None else max(1, len(lst) * 2)\n"
             + "    if all(isinstance(v, (int, float)) and not isinstance(v, bool) for v in lst): pad = 0\n"
             + "    elif lst and all(isinstance(v, str) for v in lst): pad = ''\n"
             + "    else: pad = False\n"
             + "    return lst + [pad] * max(0, n - len(lst))\n"
             + "def shorten(lst): return list(lst)[:-1]\n"
             + "def splice(lst, value, index):\n"
             + "    l = list(lst); i = int(index)\n"
             + "    vals = list(value) if isinstance(value, _SEQ) and not isinstance(value, str) else [value]\n"
             + "    return l[:i] + vals + l[i:]\n"
             + "_lp_base = globals().get('load_pixels'); _up_base = globals().get('update_pixels')\n"
             + "if _lp_base:\n"
             + "    def _load_pixels_g(*a, **k):\n"
             + "        r = _lp_base(*a, **k)\n"
             + "        if not a and isinstance(r, list): globals()['pixels'] = r\n"
             + "        return r\n"
             + "    load_pixels = _rewrap('load_pixels', _load_pixels_g)\n"
             + "if _up_base:\n"
             + "    def _update_pixels_g(*a, **k):\n"
             + "        if not a and isinstance(globals().get('pixels'), list): return _up_base(globals()['pixels'])\n"
             + "        return _up_base(*a, **k)\n"
             + "    update_pixels = _rewrap('update_pixels', _update_pixels_g)\n"
             + "_wratio = [None]\n"
             + "def window_ratio(w, h): _wratio[0] = (float(w), float(h))\n"
             + "def no_lights():\n"
             + "    _lit_frame[0] = False\n"
             + "    if _mw_unlit: _mw_unlit()\n"
             + "_cam_m = [None]\n"
             + "def _m4_mul(a, b): return [[sum(a[i][k] * b[k][j] for k in range(4)) for j in range(4)] for i in range(4)]\n"
             + "def _m4_t(x, y, z): return [[1.0, 0.0, 0.0, x], [0.0, 1.0, 0.0, y], [0.0, 0.0, 1.0, z], [0.0, 0.0, 0.0, 1.0]]\n"
             + "def _m4_rot(axis, t):\n"
             + "    c = _math.cos(t); s = _math.sin(t)\n"
             + "    if axis == 'x': return [[1.0, 0.0, 0.0, 0.0], [0.0, c, -s, 0.0], [0.0, s, c, 0.0], [0.0, 0.0, 0.0, 1.0]]\n"
             + "    if axis == 'y': return [[c, 0.0, s, 0.0], [0.0, 1.0, 0.0, 0.0], [-s, 0.0, c, 0.0], [0.0, 0.0, 0.0, 1.0]]\n"
             + "    return [[c, -s, 0.0, 0.0], [s, c, 0.0, 0.0], [0.0, 0.0, 1.0, 0.0], [0.0, 0.0, 0.0, 1.0]]\n"
             + "def _m4_ap(m, p, w=1.0): return [m[i][0] * p[0] + m[i][1] * p[1] + m[i][2] * p[2] + m[i][3] * w for i in range(3)]\n"
             + "def _cam_from(a):\n"
             + "    W = float(globals().get('width', 100)); H = float(globals().get('height', 100))\n"
             + "    zc = (H / 2.0) / _math.tan(_math.pi / 6)\n"
             + "    if not a or len(a) < 6: return _m4_t(W / 2.0, H / 2.0, zc)\n"
             + "    ex, ey, ez, cx, cy, cz = (float(v) for v in a[:6])\n"
             + "    ux, uy, uz = (float(v) for v in a[6:9]) if len(a) >= 9 else (0.0, 1.0, 0.0)\n"
             + "    fx, fy, fz = cx - ex, cy - ey, cz - ez; fl = _math.sqrt(fx * fx + fy * fy + fz * fz) or 1.0\n"
             + "    fx, fy, fz = fx / fl, fy / fl, fz / fl\n"
             + "    rx, ry, rz = fy * uz - fz * uy, fz * ux - fx * uz, fx * uy - fy * ux; rl = _math.sqrt(rx * rx + ry * ry + rz * rz) or 1.0\n"
             + "    rx, ry, rz = rx / rl, ry / rl, rz / rl\n"
             + "    tx, ty, tz = ry * fz - rz * fy, rz * fx - rx * fz, rx * fy - ry * fx\n"
             + "    return [[rx, tx, -fx, ex], [ry, ty, -fy, ey], [rz, tz, -fz, ez], [0.0, 0.0, 0.0, 1.0]]\n"
             + "def begin_camera(): _cam_m[0] = _cam_from(_cam_args[0])\n"
             + "def end_camera():\n"
             + "    m = _cam_m[0]; _cam_m[0] = None\n"
             + "    if m is None: return None\n"
             + "    e = _m4_ap(m, (0.0, 0.0, 0.0)); c = _m4_ap(m, (0.0, 0.0, -1000.0)); u = _m4_ap(m, (0.0, 1.0, 0.0), 0.0)\n"
             + "    return camera(e[0], e[1], e[2], c[0], c[1], c[2], u[0], u[1], u[2])\n"
             + "# like Processing, these move the world in front of the camera: the camera itself goes the other way\n"
             + "def _cm_translate(x, y, z=0): _cam_m[0] = _m4_mul(_m4_t(-float(x), -float(y), -float(z)), _cam_m[0])\n"
             + "def _cm_rx(t): _cam_m[0] = _m4_mul(_m4_rot('x', -t), _cam_m[0])\n"
             + "def _cm_ry(t): _cam_m[0] = _m4_mul(_m4_rot('y', -t), _cam_m[0])\n"
             + "def _cm_rz(t): _cam_m[0] = _m4_mul(_m4_rot('z', -t), _cam_m[0])\n"
             + "def _cm_reset(*a): _cam_m[0] = _m4_t(0.0, 0.0, 0.0)\n"
             + "def _cm_camera(*a): _cam_m[0] = _cam_from(a)\n"
             + "def _cam_wrap(name, fn):\n"
             + "    base = globals().get(name)\n"
             + "    if base is None: return\n"
             + "    def f(*a, **k):\n"
             + "        if _cam_m[0] is not None and not (a and isinstance(a[0], _OBJ_TYPES + (_PShape,))):\n"
             + "            fn(*a); return None\n"
             + "        return base(*a, **k)\n"
             + "    globals()[name] = f\n"
             + "for _n, _fn in (('translate', _cm_translate), ('rotate', _cm_rz), ('rotate_x', _cm_rx), ('rotate_y', _cm_ry),\n"
             + "                ('rotate_z', _cm_rz), ('reset_matrix', _cm_reset), ('camera', _cm_camera)):\n"
             + "    _cam_wrap(_n, _fn)\n"
             + "_scm_wrap_base11 = _scm_wrap\n"
             + "def _scm_wrap(g):\n"
             + "    _scm_wrap_base11(g)\n"
             + "    d = g.get('draw')\n"
             + "    if d:\n"
             + "        def dw():\n"
             + "            W = float(g.get('width', 1)); H = float(g.get('height', 1))\n"
             + "            if _wratio[0]:\n"
             + "                rw, rh = _wratio[0]\n"
             + "                sc = min(W / rw, H / rh); ox = (W - rw * sc) / 2.0; oy = (H - rh * sc) / 2.0\n"
             + "                _XF['translate'](ox, oy); _XF['scale'](sc, sc)\n"
             + "                g['rwidth'] = rw; g['rheight'] = rh\n"
             + "                g['rmouse_x'] = (float(g.get('mouse_x', 0) or 0) - ox) / sc\n"
             + "                g['rmouse_y'] = (float(g.get('mouse_y', 0) or 0) - oy) / sc\n"
             + "            else:\n"
             + "                g['rwidth'] = W; g['rheight'] = H\n"
             + "                g['rmouse_x'] = g.get('mouse_x', 0); g['rmouse_y'] = g.get('mouse_y', 0)\n"
             + "            return d()\n"
             + "        g['draw'] = dw\n"
             + "\n");
        emit("class _PixelArray:\n"
             + "    __slots__ = ('data',)\n"
             + "    def __init__(pa, data): pa.data = data\n"
             + "    def __len__(pa): return len(pa.data) // 4\n"
             + "    def _idx(pa, i):\n"
             + "        n = len(pa.data) // 4\n"
             + "        i = int(i)\n"
             + "        if i < 0: i += n\n"
             + "        if not 0 <= i < n: raise IndexError('pixel index out of range')\n"
             + "        return i * 4\n"
             + "    def __getitem__(pa, i):\n"
             + "        k = pa._idx(i); d = pa.data\n"
             + "        return _mw_color(d[k] / 255.0, d[k + 1] / 255.0, d[k + 2] / 255.0, d[k + 3] / 255.0)\n"
             + "    def __setitem__(pa, i, c):\n"
             + "        k = pa._idx(i)\n"
             + "        if isinstance(c, int) and not isinstance(c, bool):\n"
             + "            pa.data[k:k + 4] = bytes(((c >> 16) & 255, (c >> 8) & 255, c & 255, (c >> 24) & 255))\n"
             + "        else:\n"
             + "            r, g, b, a = _rgba(c)\n"
             + "            pa.data[k:k + 4] = bytes((int(round(r * 255)), int(round(g * 255)), int(round(b * 255)), int(round(a * 255))))\n"
             + "    def __iter__(pa):\n"
             + "        for i in range(len(pa)): yield pa[i]\n"
             + "    def __repr__(pa): return '#<pixels ' + str(len(pa)) + '>'\n"
             + "_SEQ = _SEQ + (_PixelArray,)\n"
             + "_load_pixels_prev = load_pixels; _update_pixels_prev = update_pixels\n"
             + "def _load_pixels_raw(*a, **k):\n"
             + "    if not a:\n"
             + "        g = _gfx()\n"
             + "        if hasattr(g, 'load_pixels_raw'):\n"
             + "            pa = _PixelArray(bytearray(g.load_pixels_raw()))\n"
             + "            globals()['pixels'] = pa\n"
             + "            return pa\n"
             + "    return _load_pixels_prev(*a, **k)\n"
             + "def _update_pixels_raw(*a, **k):\n"
             + "    pa = globals().get('pixels')\n"
             + "    if not a and isinstance(pa, _PixelArray):\n"
             + "        g = _gfx()\n"
             + "        if hasattr(g, 'update_pixels_raw'): return g.update_pixels_raw(bytes(pa.data))\n"
             + "    return _update_pixels_prev(*a, **k)\n"
             + "load_pixels = _rewrap('load_pixels', _load_pixels_raw)\n"
             + "update_pixels = _rewrap('update_pixels', _update_pixels_raw)\n"
             + "\n");
        emit("def _rgba8(c):\n"
             + "    if isinstance(c, int) and not isinstance(c, bool):\n"
             + "        return ((c >> 16) & 255, (c >> 8) & 255, c & 255, (c >> 24) & 255)\n"
             + "    r, g, b, a = _rgba(c)\n"
             + "    return (int(round(r * 255)), int(round(g * 255)), int(round(b * 255)), int(round(a * 255)))\n"
             + "class _LazyPixels:\n"
             + "    __slots__ = ('g', 'w', 'n', 'data', 'writes')\n"
             + "    def __init__(lp, g, w, h):\n"
             + "        lp.g = g; lp.w = w; lp.n = w * h; lp.data = None; lp.writes = {}\n"
             + "    def _load(lp):\n"
             + "        if lp.data is None:\n"
             + "            lp.data = bytearray(lp.g.load_pixels_raw())\n"
             + "            for i, q in lp.writes.items():\n"
             + "                lp.data[i * 4:i * 4 + 4] = bytes(q)\n"
             + "            lp.writes = None\n"
             + "    def _idx(lp, i):\n"
             + "        i = int(i)\n"
             + "        if i < 0: i += lp.n\n"
             + "        if not 0 <= i < lp.n: raise IndexError('pixel index out of range')\n"
             + "        return i\n"
             + "    def __len__(lp): return lp.n\n"
             + "    def __getitem__(lp, i):\n"
             + "        i = lp._idx(i); lp._load(); d = lp.data; k = i * 4\n"
             + "        return _mw_color(d[k] / 255.0, d[k + 1] / 255.0, d[k + 2] / 255.0, d[k + 3] / 255.0)\n"
             + "    def __setitem__(lp, i, c):\n"
             + "        i = lp._idx(i); q = _rgba8(c)\n"
             + "        if lp.data is None: lp.writes[i] = q\n"
             + "        else: lp.data[i * 4:i * 4 + 4] = bytes(q)\n"
             + "    def __iter__(lp):\n"
             + "        lp._load()\n"
             + "        for i in range(lp.n): yield lp[i]\n"
             + "    def __repr__(lp): return '#<pixels ' + str(lp.n) + '>'\n"
             + "_SEQ = _SEQ + (_LazyPixels,)\n"
             + "_mw_rect_raw = getattr(_mewnala, 'rect', None)\n"
             + "_load_pixels_prev2 = load_pixels; _update_pixels_prev2 = update_pixels\n"
             + "def _load_pixels_lazy(*a, **k):\n"
             + "    if not a:\n"
             + "        g = _gfx()\n"
             + "        if hasattr(g, 'load_pixels_raw'):\n"
             + "            w = _dim(g, 'pixel_width', 'width'); h = _dim(g, 'pixel_height', 'height')\n"
             + "            if w and h:\n"
             + "                lp = _LazyPixels(g, w, h)\n"
             + "                globals()['pixels'] = lp\n"
             + "                return lp\n"
             + "    return _load_pixels_prev2(*a, **k)\n"
             + "def _update_pixels_lazy(*a, **k):\n"
             + "    lp = globals().get('pixels')\n"
             + "    if a or not isinstance(lp, _LazyPixels):\n"
             + "        return _update_pixels_prev2(*a, **k)\n"
             + "    if lp.data is None and lp.writes is not None and len(lp.writes) <= 20000 and not _mode3d[0] and _mw_rect_raw:\n"
             + "        if not lp.writes: return None\n"
             + "        dens = lp.w / float(globals().get('width', lp.w) or lp.w)\n"
             + "        groups = {}\n"
             + "        for i, q in lp.writes.items(): groups.setdefault(q, []).append(i)\n"
             + "        push_matrix(); _mw_reset_matrix()\n"
             + "        has_style = callable(globals().get('push_style'))\n"
             + "        if has_style: push_style()\n"
             + "        _nostroke0()\n"
             + "        for q, idxs in groups.items():\n"
             + "            _fill0(*q)\n"
             + "            idxs.sort()\n"
             + "            start = prev = idxs[0]\n"
             + "            for i in idxs[1:] + [-2]:\n"
             + "                if i == prev + 1 and i // lp.w == start // lp.w:\n"
             + "                    prev = i; continue\n"
             + "                _mw_rect_raw((start % lp.w) / dens, (start // lp.w) / dens, (prev - start + 1) / dens, 1.0 / dens)\n"
             + "                start = prev = i\n"
             + "        if has_style: pop_style()\n"
             + "        pop_matrix()\n"
             + "        return None\n"
             + "    lp._load()\n"
             + "    return lp.g.update_pixels_raw(bytes(lp.data))\n"
             + "load_pixels = _rewrap('load_pixels', _load_pixels_lazy)\n"
             + "update_pixels = _rewrap('update_pixels', _update_pixels_lazy)\n"
             + "\n");
        emit("_pf_base = getattr(_mewnala, 'filter', None)\n"
             + "def _pfilter(*a):\n"
             + "    if a and isinstance(a[0], _OBJ_TYPES) and hasattr(a[0], 'filter'):\n"
             + "        return a[0].filter(*a[1:])\n"
             + "    if _pf_base is None:\n"
             + "        return _unsupported('filter')()\n"
             + "    return _pf_base(*a)\n"
             + "\n");
        emit("_color_cache = {}\n"
             + "_color_uncached = color\n"
             + "def _color_fast(*a):\n"
             + "    if 0 < len(a) <= 4:\n"
             + "        for v in a:\n"
             + "            if type(v) is not int and type(v) is not float: return _color_uncached(*a)\n"
             + "        c = _color_cache.get(a)\n"
             + "        if c is None:\n"
             + "            if len(_color_cache) >= 4096: _color_cache.clear()\n"
             + "            c = _color_cache[a] = _color_uncached(*a)\n"
             + "        return c\n"
             + "    return _color_uncached(*a)\n"
             + "color = _color_fast\n"
             + "_color_mode_uncached = globals().get('color_mode')\n"
             + "if _color_mode_uncached:\n"
             + "    def _color_mode_clearing(*a, **k):\n"
             + "        _color_cache.clear()\n"
             + "        return _color_mode_uncached(*a, **k)\n"
             + "    color_mode = _rewrap('color_mode', _color_mode_clearing)\n"
             + "\n");
        emit("_hsb_alias = True\n"
             + "if globals().get('RGB') is None: RGB = globals().get('SRGB', 'srgb')\n"
             + "if globals().get('HSB') is None: HSB = globals().get('HSV', 'hsv')\n"
             + "\n");
        emit("_rgba8_memo = {}\n"
             + "def _rgba8(c):\n"
             + "    if isinstance(c, int) and not isinstance(c, bool):\n"
             + "        return ((c >> 16) & 255, (c >> 8) & 255, c & 255, (c >> 24) & 255)\n"
             + "    hit = _rgba8_memo.get(id(c))\n"
             + "    if hit is not None and hit[0] is c: return hit[1]\n"
             + "    r, g, b, a = _rgba(c)\n"
             + "    q = (int(r * 255 + 0.5), int(g * 255 + 0.5), int(b * 255 + 0.5), int(a * 255 + 0.5))\n"
             + "    if len(_rgba8_memo) >= 4096: _rgba8_memo.clear()\n"
             + "    _rgba8_memo[id(c)] = (c, q)\n"
             + "    return q\n"
             + "\n");
        emit("PI = _math.pi; HALF_PI = _math.pi / 2; QUARTER_PI = _math.pi / 4; TWO_PI = _math.pi * 2; TAU = _math.pi * 2\n"
             + "_clip_screen = globals().get('clip')\n"
             + "def clip(x, y, w, h):\n"
             + "    sx = globals().get('screen_x'); sy = globals().get('screen_y')\n"
             + "    if callable(sx) and callable(sy) and not _mode3d[0]:\n"
             + "        pts = [(sx(a, b), sy(a, b)) for a, b in ((x, y), (x + w, y), (x, y + h), (x + w, y + h))]\n"
             + "        xs = [q[0] for q in pts]; ys = [q[1] for q in pts]\n"
             + "        return _clip_screen(min(xs), min(ys), max(xs) - min(xs), max(ys) - min(ys))\n"
             + "    return _clip_screen(x, y, w, h)\n"
             + "\n");
        emit("_out_path_bundled = _out_path\n"
             + "def _out_path(name):\n"
             + "    d = _os.environ.get('SCHEME_OUTPUT_DIR')\n"
             + "    if d and not _os.path.isabs(str(name)): return _os.path.join(d, str(name))\n"
             + "    return _out_path_bundled(name)\n"
             + "\n");
        emit("def _out_abs(name):\n"
             + "    d = _os.environ.get('SCHEME_OUTPUT_DIR')\n"
             + "    name = str(name)\n"
             + "    return name if (not d or _os.path.isabs(name)) else _os.path.join(d, name)\n"
             + "_save_frame_native = save_frame\n"
             + "def save_frame(*a):\n"
             + "    if not _os.environ.get('SCHEME_OUTPUT_DIR'): return _save_frame_native(*a)\n"
             + "    name = str(a[0]) if a else 'screen-####.png'\n"
             + "    name = __import__('re').sub('#+', lambda m: str(int(globals().get('frame_count', 0) or 0)).zfill(len(m.group(0))), name)\n"
             + "    return _save_frame_native(_out_abs(name), *a[1:])\n"
             + "_save_native = save\n"
             + "def save(*a):\n"
             + "    if _os.environ.get('SCHEME_OUTPUT_DIR') and a:\n"
             + "        if isinstance(a[0], str): a = (_out_abs(a[0]),) + a[1:]\n"
             + "        elif len(a) > 1 and isinstance(a[1], str): a = (a[0], _out_abs(a[1])) + a[2:]\n"
             + "    return _save_native(*a)\n"
             + "\n");
        emit("def _img_data_uri(img):\n"
             + "    import tempfile, base64\n"
             + "    fd, tmp = tempfile.mkstemp(suffix='.png'); _os.close(fd)\n"
             + "    try:\n"
             + "        save(img, tmp)\n"
             + "        with open(tmp, 'rb') as fh: return 'data:image/png;base64,' + base64.b64encode(fh.read()).decode('ascii')\n"
             + "    except Exception:\n"
             + "        return None\n"
             + "    finally:\n"
             + "        try: _os.remove(tmp)\n"
             + "        except OSError: pass\n"
             + "_image_unrecorded = image\n"
             + "_pdf_image_warned = [False]\n"
             + "def image(*a, **k):\n"
             + "    res = _image_unrecorded(*a, **k)\n"
             + "    r = _rec[0]\n"
             + "    if r is not None and a and not isinstance(a[0], (int, float)) and len(a) >= 3:\n"
             + "        try:\n"
             + "            img = a[0]\n"
             + "            w = float(a[3]) if len(a) > 3 else float(_dim(img, 'width', 'pixel_width'))\n"
             + "            h = float(a[4]) if len(a) > 4 else float(_dim(img, 'height', 'pixel_height'))\n"
             + "            if r.kind == PDF:\n"
             + "                if not _pdf_image_warned[0]:\n"
             + "                    _pdf_image_warned[0] = True\n"
             + "                    print('images are not included in PDF recordings yet; use SVG to keep them', file=_sys.stderr)\n"
             + "            else:\n"
             + "                r.ops.append(('image', list(r.m), None, None, 0.0, (img, float(a[1]), float(a[2]), w, h), r.tsize))\n"
             + "        except Exception:\n"
             + "            pass\n"
             + "    return res\n"
             + "def _flat_points(kind, g):\n"
             + "    if kind == 'rect':\n"
             + "        x, y, w, h = (float(v) for v in g)\n"
             + "        return [(x, y), (x + w, y), (x + w, y + h), (x, y + h)], True\n"
             + "    if kind == 'ellipse':\n"
             + "        cx, cy, rx, ry = (float(v) for v in g)\n"
             + "        return [(cx + rx * _math.cos(2 * _math.pi * i / 32), cy + ry * _math.sin(2 * _math.pi * i / 32)) for i in range(32)], True\n"
             + "    if kind == 'poly':\n"
             + "        return [(float(a), float(b)) for a, b in g[0]], bool(g[1])\n"
             + "    if kind == 'path':\n"
             + "        pts = []\n"
             + "        for q in g[0]:\n"
             + "            if q[0] == 'v' or not pts:\n"
             + "                pts.append((float(q[-2]), float(q[-1])))\n"
             + "            else:\n"
             + "                x0, y0 = pts[-1]\n"
             + "                c1x, c1y, c2x, c2y, x3, y3 = (float(v) for v in q[1:])\n"
             + "                for i in range(1, 13):\n"
             + "                    t = i / 12.0; u = 1 - t\n"
             + "                    pts.append((u * u * u * x0 + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * x3,\n"
             + "                                u * u * u * y0 + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * y3))\n"
             + "        return pts, bool(g[1])\n"
             + "    return [], False\n"
             + "def _rec_write_dxf(r):\n"
             + "    out = ['0', 'SECTION', '2', 'ENTITIES']\n"
             + "    num = lambda v: '%.4f' % v\n"
             + "    for kind, m, f, st, w, g, ts in r.ops:\n"
             + "        pts, closed = _flat_points(kind, g)\n"
             + "        if not pts: continue\n"
             + "        a, b, c, d, e, ff = m\n"
             + "        P = [(a * x + c * y + e, b * x + d * y + ff) for x, y in pts]\n"
             + "        if f is not None and closed and len(P) >= 3:\n"
             + "            for i in range(1, len(P) - 1):\n"
             + "                out += ['0', '3DFACE', '8', '0']\n"
             + "                for k, (x, y) in enumerate((P[0], P[i], P[i + 1], P[i + 1])):\n"
             + "                    out += [str(10 + k), num(x), str(20 + k), num(y), str(30 + k), '0.0']\n"
             + "        if st is not None and len(P) >= 2:\n"
             + "            seq = P + ([P[0]] if closed else [])\n"
             + "            for (x1, y1), (x2, y2) in zip(seq, seq[1:]):\n"
             + "                out += ['0', 'LINE', '8', '0', '10', num(x1), '20', num(y1), '30', '0.0', '11', num(x2), '21', num(y2), '31', '0.0']\n"
             + "    out += ['0', 'ENDSEC', '0', 'EOF']\n"
             + "    with open(r.path, 'w') as fh: fh.write(_NL.join(out) + _NL)\n"
             + "_begin_record_nodxf = begin_record\n"
             + "def begin_record(renderer, filename):\n"
             + "    if renderer == DXF:\n"
             + "        _rec[0] = _Rec(DXF, _out_path(filename), globals().get('width', 100), globals().get('height', 100))\n"
             + "        return _rec[0]\n"
             + "    _pdf_image_warned[0] = False\n"
             + "    return _begin_record_nodxf(renderer, filename)\n"
             + "_end_record_nodxf = end_record\n"
             + "def end_record(*a):\n"
             + "    r = _rec[0]\n"
             + "    if r is not None and r.kind == DXF:\n"
             + "        _rec[0] = None\n"
             + "        return _rec_write_dxf(r)\n"
             + "    return _end_record_nodxf(*a)\n"
             + "begin_raw = begin_record; end_raw = end_record\n"
             + "\n");
        emit("def _img_rgba_bytes(img):\n"
             + "    w = int(_dim(img, 'pixel_width', 'width')); h = int(_dim(img, 'pixel_height', 'height'))\n"
             + "    if hasattr(img, 'load_pixels_raw'):\n"
             + "        raw = bytes(img.load_pixels_raw())\n"
             + "    else:\n"
             + "        raw = b''.join(bytes(_rgba8(c)) for c in img.load_pixels())\n"
             + "    if w > 0 and len(raw) != w * h * 4: h = len(raw) // (4 * w)\n"
             + "    return w, h, raw\n"
             + "def image(*a, **k):\n"
             + "    res = _image_unrecorded(*a, **k)\n"
             + "    r = _rec[0]\n"
             + "    if r is not None and a and not isinstance(a[0], (int, float)) and len(a) >= 3:\n"
             + "        try:\n"
             + "            img = a[0]\n"
             + "            w = float(a[3]) if len(a) > 3 else float(_dim(img, 'width', 'pixel_width'))\n"
             + "            h = float(a[4]) if len(a) > 4 else float(_dim(img, 'height', 'pixel_height'))\n"
             + "            r.ops.append(('image', list(r.m), None, None, 0.0, (img, float(a[1]), float(a[2]), w, h), r.tsize))\n"
             + "        except Exception:\n"
             + "            pass\n"
             + "    return res\n"
             + "def _rec_write_pdf(r):\n"
             + "    zl = __import__('zlib')\n"
             + "    k = 0.5523\n"
             + "    images = []\n"
             + "    ops = ['1 0 0 -1 0 ' + _num(float(r.h)) + ' cm']\n"
             + "    for kind, m, f, st, w, g, ts in r.ops:\n"
             + "        if kind == 'image':\n"
             + "            try: iw, ih, raw = _img_rgba_bytes(g[0])\n"
             + "            except Exception: continue\n"
             + "            if iw <= 0 or ih <= 0: continue\n"
             + "            images.append((iw, ih, raw))\n"
             + "            ops.append('q ' + ' '.join(_num(float(v)) for v in m) + ' cm')\n"
             + "            ops.append(' '.join(_num(float(v)) for v in (g[3], 0.0, 0.0, -g[4], g[1], g[2] + g[4])) + ' cm /Im' + str(len(images)) + ' Do Q')\n"
             + "            continue\n"
             + "        ops.append('q ' + ' '.join(_num(float(v)) for v in m) + ' cm')\n"
             + "        if f is not None: ops.append('%s %s %s rg' % tuple(_num(x) for x in f[:3]))\n"
             + "        if st is not None: ops.append('%s %s %s RG %s w' % (tuple(_num(x) for x in st[:3]) + (_num(float(w)),)))\n"
             + "        paint = 'B' if (f is not None and st is not None) else ('f' if f is not None else ('S' if st is not None else 'n'))\n"
             + "        if kind == 'rect': ops.append(' '.join(_num(float(v)) for v in g) + ' re ' + paint)\n"
             + "        elif kind == 'ellipse':\n"
             + "            cx, cy, rx, ry = (float(v) for v in g)\n"
             + "            ops.append(_num(cx + rx) + ' ' + _num(cy) + ' m')\n"
             + "            for (ax, ay, bx, by, ex, ey) in ((cx + rx, cy + k * ry, cx + k * rx, cy + ry, cx, cy + ry),\n"
             + "                                             (cx - k * rx, cy + ry, cx - rx, cy + k * ry, cx - rx, cy),\n"
             + "                                             (cx - rx, cy - k * ry, cx - k * rx, cy - ry, cx, cy - ry),\n"
             + "                                             (cx + k * rx, cy - ry, cx + rx, cy - k * ry, cx + rx, cy)):\n"
             + "                ops.append(' '.join(_num(v) for v in (ax, ay, bx, by, ex, ey)) + ' c')\n"
             + "            ops.append('h ' + paint)\n"
             + "        elif kind == 'poly':\n"
             + "            ops.append(' '.join(_num(float(a)) + ' ' + _num(float(b)) + (' m' if i == 0 else ' l') for i, (a, b) in enumerate(g[0])))\n"
             + "            ops.append(('h ' + paint) if g[1] else ('S' if st is not None else 'n'))\n"
             + "        elif kind == 'path':\n"
             + "            for i, q in enumerate(g[0]):\n"
             + "                if q[0] == 'v': ops.append(_num(float(q[1])) + ' ' + _num(float(q[2])) + (' m' if i == 0 else ' l'))\n"
             + "                else: ops.append(' '.join(_num(float(v)) for v in q[1:]) + ' c')\n"
             + "            ops.append(('h ' + paint) if g[1] else ('S' if st is not None else 'n'))\n"
             + "        elif kind == 'text' and f is not None:\n"
             + "            ops.append('BT /F1 ' + _num(float(ts)) + ' Tf 1 0 0 -1 ' + _num(g[1]) + ' ' + _num(g[2]) + ' Tm ' + _pdf_str(g[0]) + ' Tj ET')\n"
             + "        ops.append('Q')\n"
             + "    content = _NL.join(ops).encode('latin-1', 'replace')\n"
             + "    n = len(images)\n"
             + "    content_id = 5 + 2 * n\n"
             + "    xobj = ' '.join('/Im%d %d 0 R' % (i + 1, 5 + 2 * i) for i in range(n))\n"
             + "    res = '<< /Font << /F1 4 0 R >>' + ((' /XObject << ' + xobj + ' >>') if n else '') + ' >>'\n"
             + "    objs = [('<< /Type /Catalog /Pages 2 0 R >>', None),\n"
             + "            ('<< /Type /Pages /Kids [3 0 R] /Count 1 >>', None),\n"
             + "            ('<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ' + _num(float(r.w)) + ' ' + _num(float(r.h)) + '] /Contents %d 0 R /Resources %s >>' % (content_id, res), None),\n"
             + "            ('<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>', None)]\n"
             + "    for i, (iw, ih, raw) in enumerate(images):\n"
             + "        rgb = bytes(b for t in zip(raw[0::4], raw[1::4], raw[2::4]) for b in t)\n"
             + "        alpha = bytes(raw[3::4])\n"
             + "        objs.append(('<< /Type /XObject /Subtype /Image /Width %d /Height %d /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode /SMask %d 0 R' % (iw, ih, 6 + 2 * i), zl.compress(rgb)))\n"
             + "        objs.append(('<< /Type /XObject /Subtype /Image /Width %d /Height %d /ColorSpace /DeviceGray /BitsPerComponent 8 /Filter /FlateDecode' % (iw, ih), zl.compress(alpha)))\n"
             + "    objs.append(('<<', content))\n"
             + "    out = bytearray(b'%PDF-1.4' + _NL.encode())\n"
             + "    offs = []\n"
             + "    for i, (d, data) in enumerate(objs, 1):\n"
             + "        offs.append(len(out))\n"
             + "        if data is None:\n"
             + "            out += (str(i) + ' 0 obj' + _NL + d + _NL + 'endobj' + _NL).encode('latin-1')\n"
             + "        else:\n"
             + "            head = d + ' /Length ' + str(len(data)) + ' >>'\n"
             + "            out += (str(i) + ' 0 obj' + _NL + head + _NL + 'stream' + _NL).encode('latin-1') + data + (_NL + 'endstream' + _NL + 'endobj' + _NL).encode('latin-1')\n"
             + "    xref = len(out)\n"
             + "    out += ('xref' + _NL + '0 ' + str(len(objs) + 1) + _NL + '0000000000 65535 f ' + _NL).encode('latin-1')\n"
             + "    for o in offs: out += ('%010d 00000 n ' % o + _NL).encode('latin-1')\n"
             + "    out += ('trailer' + _NL + '<< /Size ' + str(len(objs) + 1) + ' /Root 1 0 R >>' + _NL + 'startxref' + _NL + str(xref) + _NL + '%%EOF' + _NL).encode('latin-1')\n"
             + "    with open(r.path, 'wb') as fh: fh.write(bytes(out))\n"
             + "\n");
        emit("_spec = {'mat': 0.0, 'light': 0.0, 'shin': 1.0}\n"
             + "_LIGHT_RANGE_DEFAULT = globals().get('_LIGHT_RANGE')\n"
             + "def _spec_level(*a):\n"
             + "    c = a[0] if (len(a) == 1 and not isinstance(a[0], (int, float))) else color(*a)\n"
             + "    r, g, b = _rgba(c)[:3]\n"
             + "    return max(0.0, min(1.0, max(r, g, b)))\n"
             + "def _lit_roughness():\n"
             + "    h = _spec['mat'] * _spec['light']\n"
             + "    if h <= 0: return 0.9\n"
             + "    sharp = min(max(_spec['shin'], 1.0), 128.0) / 128.0\n"
             + "    return max(0.05, min(0.9, 0.9 - h * (0.45 + 0.4 * sharp)))\n"
             + "def _apply_rough():\n"
             + "    if _lit_frame[0] and _mw_roughness: _mw_roughness(_lit_roughness())\n"
             + "def specular(*a):\n"
             + "    _spec['mat'] = _spec_level(*a); _apply_rough()\n"
             + "def light_specular(*a):\n"
             + "    _spec['light'] = _spec_level(*a); _apply_rough()\n"
             + "def shininess(s):\n"
             + "    _spec['shin'] = float(s); _apply_rough()\n"
             + "def ambient(*a): return None\n"
             + "_enable_lit_plain = _enable_lit\n"
             + "def _enable_lit():\n"
             + "    was = _lit_frame[0]\n"
             + "    _enable_lit_plain()\n"
             + "    if not was: _apply_rough()\n"
             + "def light_falloff(c, l=0.0, q=0.0):\n"
             + "    c, l, q = float(c), float(l), float(q)\n"
             + "    if _LIGHT_RANGE_DEFAULT is None: return None\n"
             + "    if l <= 0 and q <= 0:\n"
             + "        globals()['_LIGHT_RANGE'] = _LIGHT_RANGE_DEFAULT; return None\n"
             + "    target = 256.0 - c\n"
             + "    if target <= 0:\n"
             + "        d = 1.0\n"
             + "    elif q > 0:\n"
             + "        d = (-l + _math.sqrt(l * l + 4 * q * target)) / (2 * q)\n"
             + "    else:\n"
             + "        d = target / l\n"
             + "    globals()['_LIGHT_RANGE'] = max(1.0, d)\n"
             + "\n");
        emit("_falloff = [1.0, 0.0, 0.0]\n"
             + "_light_falloff_range = light_falloff\n"
             + "def light_falloff(c, l=0.0, q=0.0):\n"
             + "    _falloff[0], _falloff[1], _falloff[2] = float(c), float(l), float(q)\n"
             + "    return _light_falloff_range(c, l, q)\n"
             + "_light_intensity = {}\n"
             + "def _pl_intensity(x, y, z):\n"
             + "    W = float(globals().get('width', 100)); H = float(globals().get('height', 100))\n"
             + "    d = max(1.0, _math.sqrt((x - W / 2.0) ** 2 + (y - H / 2.0) ** 2 + z * z))\n"
             + "    c, l, q = _falloff\n"
             + "    att = 1.0 / max(1e-6, c + l * d + q * d * d)\n"
             + "    return 4.0 * _math.pi * d * d * float(_LIGHT_DIR_ILLUMINANCE) * att, d\n"
             + "def _fresh_light(kind, inten):\n"
             + "    i = _light_slot.get(kind, 0)\n"
             + "    lst = _lights.get(kind, [])\n"
             + "    old = _light_intensity.get((kind, i))\n"
             + "    if i < len(lst) and old is not None and abs(inten - old) > 0.2 * max(old, 1e-9):\n"
             + "        try: lst[i].destroy()\n"
             + "        except Exception: pass\n"
             + "        del lst[i:]\n"
             + "    _light_intensity[(kind, i)] = inten\n"
             + "def point_light(*a, **k):\n"
             + "    if _native(a) or k: return _mw_point_light(*a, **k)\n"
             + "    r, g, b, x, y, z = a\n"
             + "    inten, d = _pl_intensity(float(x), float(y), float(z))\n"
             + "    rng = max(float(_LIGHT_RANGE), 3.0 * d) if _falloff[1] <= 0 and _falloff[2] <= 0 else float(_LIGHT_RANGE)\n"
             + "    _fresh_light('point', inten)\n"
             + "    return _light('point', lambda: _mw_point_light(_rgb01(r, g, b), inten, rng, _LIGHT_RADIUS), (x, y, z), None)\n"
             + "def spot_light(*a, **k):\n"
             + "    if _native(a) or k: return _mw_spot_light(*a, **k)\n"
             + "    r, g, b, x, y, z, nx, ny, nz = a[:9]\n"
             + "    # at PI/2 mewnala's cone gives no light. The concentration narrows it to where Processing's falls to 2%\n"
             + "    angle = min(a[9] if len(a) > 9 else _math.pi / 3, 1.55)\n"
             + "    if len(a) > 10 and a[10] > 0: angle = min(angle, _math.acos(0.02 ** (1.0 / a[10])))\n"
             + "    inten, d = _pl_intensity(float(x), float(y), float(z))\n"
             + "    rng = max(float(_LIGHT_RANGE), 3.0 * d) if _falloff[1] <= 0 and _falloff[2] <= 0 else float(_LIGHT_RANGE)\n"
             + "    _fresh_light('spot', inten)\n"
             + "    return _light('spot', lambda: _mw_spot_light(_rgb01(r, g, b), inten, rng, _LIGHT_RADIUS, 0.0, angle),\n"
             + "                  (x, y, z), (x + nx, y + ny, z + nz))\n"
             + "\n");
        // vectors: like PVector, always three numbers, and add, sub, mult and the other methods
        // that change one also return it. mewnala's own Vec2 and Vec3 don't mix and return None.
        emit("def _vec3(a, name):\n"
             + "    if len(a) == 1 and isinstance(a[0], _VEC_T): v = a[0]; return _V3(v.x, v.y, getattr(v, 'z', 0.0))\n"
             + "    if len(a) in (2, 3) and all(isinstance(x, (int, float)) for x in a): return _V3(*([float(x) for x in a] + [0.0])[:3])\n"
             + "    raise _SchemeError(name.replace('_', '-') + ': expected a vector or its numbers, got ' + ' '.join(_show(x, True) for x in a))\n"
             + "def _vec_like(v, a, name):\n"
             + "    if len(a) == 1 and type(a[0]) is type(v): return a[0]\n"
             + "    w = _vec3(a, name)\n"
             + "    return w if isinstance(v, _V3) else _V2(w.x, w.y)\n"
             + "def _vec_set(v, w):\n"
             + "    v.x = w.x; v.y = w.y\n"
             + "    if isinstance(v, _V3): v.z = w.z\n"
             + "    return v\n"
             + "def _vm_change(name):\n"
             + "    def f(v, *a): getattr(v, name)(_vec_like(v, a, name)); return v\n"
             + "    return f\n"
             + "def _vm_scale(name):\n"
             + "    def f(v, n): getattr(v, name)(float(n)); return v\n"
             + "    return f\n"
             + "def _vm_ask(name):\n"
             + "    def f(v, *a): return getattr(v, name)(_vec_like(v, a, name))\n"
             + "    return f\n"
             + "def _vm_normalize(v):\n"
             + "    m = v.mag()\n"
             + "    if m > 0: v.div(m)\n"
             + "    return v\n"
             + "def _vm_lerp(v, *a): return _vec_set(v, v.lerp(_vec_like(v, a[:-1], 'lerp'), float(a[-1])))\n"
             + "def _vm_rotate(v, t):\n"
             + "    c = _math.cos(t); s = _math.sin(t); x = v.x; y = v.y\n"
             + "    v.x = x * c - y * s; v.y = x * s + y * c\n"
             + "    return v\n"
             + "def _vm_set_heading(v, t):\n"
             + "    m = _math.hypot(v.x, v.y); v.x = m * _math.cos(t); v.y = m * _math.sin(t)\n"
             + "    return v\n"
             + "def _vm_angle(v, w):\n"
             + "    w = _vec_like(v, (w,), 'angle-between'); m = v.mag() * w.mag()\n"
             + "    return _math.acos(max(-1.0, min(1.0, v.dot(w) / m))) if m > 0 else 0.0\n"
             + "def _vec_fn(name, vf, base):\n"
             + "    def f(*a, **k):\n"
             + "        if a and isinstance(a[0], _VEC_T): return vf(*a, **k)\n"
             + "        if base is None: raise _SchemeError(name.replace('_', '-') + ': needs a vector as its first argument, got ' + (_show(a[0], True) if a else 'nothing'))\n"
             + "        return base(*a, **k)\n"
             + "    return f\n"
             + "if _V2 and _V3:\n"
             + "    _vec_methods = {'normalize': _vm_normalize, 'lerp': _vm_lerp, 'rotate': _vm_rotate, 'set_heading': _vm_set_heading,\n"
             + "                    'angle_between': _vm_angle, 'heading': lambda v: _math.atan2(v.y, v.x),\n"
             + "                    'cross': lambda v, *a: _vec3((v,), 'cross').cross(_vec3(a, 'cross'))}\n"
             + "    for _n in ('add', 'sub', 'set'): _vec_methods[_n] = _vm_change(_n)\n"
             + "    for _n in ('mult', 'div', 'limit', 'set_mag'): _vec_methods[_n] = _vm_scale(_n)\n"
             + "    for _n in ('dot', 'dist', 'equals'): _vec_methods[_n] = _vm_ask(_n)\n"
             + "    for _n, _f in _vec_methods.items():\n"
             + "        _cur = globals().get(_n)\n"
             + "        if _n not in ('set', 'dist', 'lerp', 'rotate') and not any(hasattr(t, _n) for t in _OBJ_TYPES if t not in _VEC_T): _cur = None\n"
             + "        globals()[_n] = _vec_fn(_n, _f, _cur)\n"
             + "    def PVector(*a): return _vec3(a or (0, 0), 'PVector')\n"
             + "    P_vector = PVector\n"
             + "    def from_angle(a, *r): return _V3(_math.cos(a), _math.sin(a), 0.0)\n"
             + "    def random2_d(*a): return from_angle(_random.uniform(0, 2 * _math.pi))\n"
             + "    def random3_d(*a):\n"
             + "        z = _random.uniform(-1, 1); t = _random.uniform(0, 2 * _math.pi); r = _math.sqrt(1 - z * z)\n"
             + "        return _V3(r * _math.cos(t), r * _math.sin(t), z)\n"
             + "\n");
        // images mewnala can't read have a PNG copy next to them (SchemeAssets)
        emit("_load_image_png = load_image\n"
             + "def load_image(name, *a):\n"
             + "    n = str(name)\n"
             + "    if n.lower().endswith(('.jpg', '.jpeg', '.gif', '.bmp')) and _os.path.exists(_os.path.join('assets', n + '.png')): n += '.png'\n"
             + "    if n.startswith(('http://', 'https://')):\n"
             + "        import urllib.request, hashlib\n"
             + "        try:\n"
             + "            with urllib.request.urlopen(n, timeout=20) as r: data = r.read()\n"
             + "        except Exception as e:\n"
             + "            print('load-image: could not download ' + n + ': ' + str(e), file=_sys.stderr); return False\n"
             + "        if not data.startswith(b'\\x89PNG'):\n"
             + "            print('load-image: only PNG images can be loaded from the web: ' + n, file=_sys.stderr); return False\n"
             + "        n = 'web-' + hashlib.sha1(n.encode()).hexdigest()[:12] + '.png'\n"
             + "        _os.makedirs('assets', exist_ok=True)\n"
             + "        with open(_os.path.join('assets', n), 'wb') as fh: fh.write(data)\n"
             + "    return _load_image_png(n)\n"
             + "globals().setdefault('ARGB', 'argb'); globals().setdefault('ALPHA', 'alpha')\n"
             + "_mw_create_image = create_image\n"
             + "def create_image(w, h, kind='argb', *a):\n"
             + "    img = _mw_create_image(int(w), int(h))\n"
             + "    if kind == RGB: _img_write(img, bytearray(b'\\0\\0\\0\\xff') * (int(w) * int(h)))\n"
             + "    return img\n"
             + "_img_lut = []\n"
             + "def _img_bytes(img):\n"
             + "    # the image's own RGBA bytes. load_pixels reads them as if they were linear, so its colors come out\n"
             + "    # lighter; a pixel of known color tells whether this mewnala does that, and the table undoes it\n"
             + "    if not _img_lut:\n"
             + "        t = _mw_create_image(1, 1); t.update_raw(bytearray(b'\\x80\\x80\\x80\\xff'))\n"
             + "        light = _on_gpu(t.load_pixels)[0].r > 0.6\n"
             + "        lin = lambda v: v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4\n"
             + "        _img_lut.extend([light, lin])\n"
             + "    light, lin = _img_lut; seen = {}; out = bytearray()\n"
             + "    def byte(v):\n"
             + "        b = seen.get(v)\n"
             + "        if b is None: b = seen[v] = max(0, min(255, int((lin(v) if light else v) * 255 + 0.5)))\n"
             + "        return b\n"
             + "    _img_access('load_pixels')\n"
             + "    for c in _on_gpu(img.load_pixels):\n"
             + "        out += bytes((byte(c.r), byte(c.g), byte(c.b), int(c.a * 255 + 0.5)))\n"
             + "    if img.width % 64: _img_write(img, out)  # that upload garbles other widths: put the pixels back\n"
             + "    return out\n"
             + "def _img_write(img, data): _img_access('update_raw'); img.update_raw(data)\n"
             + "def _image_copy(img):\n"
             + "    c = _mw_create_image(img.width, img.height)\n"
             + "    _img_write(c, _img_bytes(img))\n"
             + "    return c\n"
             + "_copy_plain = copy; _get_plain = get; _update_pixels_plain = update_pixels\n"
             + "def copy(*a): return _image_copy(a[0]) if len(a) == 1 and isinstance(a[0], _IMG_T) else _copy_plain(*a)\n"
             + "def get(*a): return _image_copy(a[0]) if len(a) == 1 and isinstance(a[0], _IMG_T) else _get_plain(*a)\n"
             + "def update_pixels(*a):\n"
             + "    try: return _update_pixels_plain(*a)\n"
             + "    except RuntimeError as e:\n"
             + "        # set writes right away, so there's nothing left to do\n"
             + "        if not a or 'before load_pixels' not in str(e): raise\n"
             + "_pfilter_canvas = _pfilter\n"
             + "def _pfilter(*a):\n"
             + "    if len(a) < 2 or not isinstance(a[0], _IMG_T): return _pfilter_canvas(*a)\n"
             + "    img, mode = a[:2]; level = a[2] if len(a) > 2 else None\n"
             + "    if mode == INVERT: f = lambda r, g, b, a: (255 - r, 255 - g, 255 - b, a)\n"
             + "    elif mode == GRAY:\n"
             + "        def f(r, g, b, a): v = (77 * r + 151 * g + 28 * b) >> 8; return (v, v, v, a)\n"
             + "    elif mode == THRESHOLD:\n"
             + "        cut = int((0.5 if level is None else level) * 255)\n"
             + "        def f(r, g, b, a): v = 255 if max(r, g, b) >= cut else 0; return (v, v, v, a)\n"
             + "    elif mode == POSTERIZE:\n"
             + "        n = int(level)\n"
             + "        def p(v): return ((v * n) >> 8) * 255 // (n - 1)\n"
             + "        def f(r, g, b, a): return (p(r), p(g), p(b), a)\n"
             + "    elif mode == OPAQUE: f = lambda r, g, b, a: (r, g, b, 255)\n"
             + "    else: raise _SchemeError('filter: on an image only GRAY, INVERT, THRESHOLD, POSTERIZE and OPAQUE work so far')\n"
             + "    px = _img_bytes(img)\n"
             + "    for i in range(0, len(px), 4): px[i:i + 4] = bytes(f(*px[i:i + 4]))\n"
             + "    _img_write(img, px)\n"
             + "_mask_plain = mask\n"
             + "def mask(*a):\n"
             + "    if len(a) != 2 or not all(isinstance(x, _IMG_T) for x in a): return _mask_plain(*a)\n"
             + "    img, m = a\n"
             + "    if (img.width, img.height) != (m.width, m.height): raise _SchemeError('mask: the mask must be the same size as the image')\n"
             + "    px = _img_bytes(img)\n"
             + "    px[3::4] = _img_bytes(m)[2::4]\n"
             + "    _img_write(img, px)\n"
             + "\n");
        // an image made and drawn inside draw is only a local variable: keep it until its frame is on screen
        emit("_drawn = [[], []]\n"
             + "_image_plain = image\n"
             + "def image(*a): _drawn[-1].append(a); return _image_plain(*a)\n"
             + "_scm_wrap_drawn = _scm_wrap\n"
             + "def _scm_wrap(g):\n"
             + "    _scm_wrap_drawn(g)\n"
             + "    d = g.get('draw')\n"
             + "    if d:\n"
             + "        def dw(): _drawn.pop(0); _drawn.append([]); return d()\n"
             + "        g['draw'] = dw\n"
             + "\n");
        // fonts: a file from the data folder or an installed font, and create-font's size
        emit("_mw_create_font = create_font; _mw_load_font = load_font; _text_font_plain = text_font\n"
             + "_font_sizes = {}\n"
             + "def load_font(name):\n"
             + "    if str(name).lower().endswith('.vlw'):\n"
             + "        print('load-font: .vlw fonts are not supported, using the default font for ' + str(name) + ' (create-font reads .ttf and .otf)', file=_sys.stderr)\n"
             + "        return None\n"
             + "    return _mw_load_font(_os.path.abspath(_find_data(str(name))))\n"
             + "def create_font(name, size=None, *a):\n"
             + "    n = str(name)\n"
             + "    f = load_font(n) if n.lower().endswith(('.ttf', '.otf')) else _mw_create_font(n)\n"
             + "    if size is not None: _font_sizes[id(f)] = (f, size)\n"
             + "    return f\n"
             + "def text_font(*a):\n"
             + "    pg = a[:1] if a and _GFX_T is not None and isinstance(a[0], _GFX_T) else ()\n"
             + "    f, size = (a[len(pg):] + (None, None))[:2]\n"
             + "    if size is None and id(f) in _font_sizes: size = _font_sizes[id(f)][1]\n"
             + "    if pg: pg[0].text_font(f)\n"
             + "    else: _text_font_plain(f)\n"
             + "    if size is not None: text_size(*pg, size)\n"
             + "\n");
        // (line x1 y1 z1 x2 y2 z2)
        emit("_line_2d = line\n"
             + "def line(*a):\n"
             + "    if len(a) != 6: return _line_2d(*a)\n"
             + "    begin_shape(LINES); vertex(*a[:3]); vertex(*a[3:]); end_shape()\n"
             + "\n");
        emit("# text has no outline, whatever the stroke is\n"
             + "_text_stroked = text\n"
             + "def text(*a):\n"
             + "    g = a[0] if a and _GFX_T is not None and isinstance(a[0], _GFX_T) else _mewnala\n"
             + "    g.push_style(); g.no_stroke()\n"
             + "    try: return _text_stroked(*a)\n"
             + "    finally: g.pop_style()\n"
             + "# (create-graphics w h P3D) has its own camera, set with (camera pg ...), (perspective pg ...) and (ortho pg ...)\n"
             + "_pg_cams = {}\n"
             + "def _pg_cam(pg, fn, *a):\n"
             + "    global _mw_cam_pos, _mw_cam_look, _mw_mode_3d, _mw_perspective, _mw_ortho\n"
             + "    st = (_cam3, _cam_corner, _cam_size, _mode3d)\n"
             + "    mw = (_mw_cam_pos, _mw_cam_look, _mw_mode_3d, _mw_perspective, _mw_ortho); win = [c[0] for c in st]\n"
             + "    for c, v in zip(st, _pg_cams.get(id(pg)) or [None, None, (pg.width, pg.height), True]): c[0] = v\n"
             + "    _mw_cam_pos = pg.camera_position; _mw_cam_look = pg.camera_look_at; _mw_mode_3d = pg.mode_3d\n"
             + "    _mw_perspective = pg.perspective; _mw_ortho = pg.ortho\n"
             + "    try: fn(*a); _pg_cams[id(pg)] = [c[0] for c in st]\n"
             + "    finally:\n"
             + "        for c, v in zip(st, win): c[0] = v\n"
             + "        _mw_cam_pos, _mw_cam_look, _mw_mode_3d, _mw_perspective, _mw_ortho = mw\n"
             + "def _pg_first(own, win):\n"
             + "    def f(*a):\n"
             + "        if a and _GFX_T is not None and isinstance(a[0], _GFX_T): return _pg_cam(a[0], own, *a[1:])\n"
             + "        return win(*a)\n"
             + "    return f\n"
             + "camera = _pg_first(_cam_set, camera)\n"
             + "perspective = _pg_first(_persp_set, perspective); ortho = _pg_first(_ortho_set, ortho)\n"
             + "_box_win = box; _sphere_win = sphere\n"
             + "def box(*a):\n"
             + "    if a and _GFX_T is not None and isinstance(a[0], _GFX_T): return a[0].draw_box(*(a[1:] * 3 if len(a) == 2 else a[1:]))\n"
             + "    return _box_win(*a)\n"
             + "def sphere(*a):\n"
             + "    if a and _GFX_T is not None and isinstance(a[0], _GFX_T): return a[0].draw_sphere(a[1], *(_sdetail[0] or (32, 18)))\n"
             + "    return _sphere_win(*a)\n"
             + "_mw_create_graphics = create_graphics\n"
             + "def create_graphics(w, h, *r):\n"
             + "    pg = _mw_create_graphics(int(w), int(h)); _pg_images.pop(id(pg), None); _pg_cams.pop(id(pg), None)\n"
             + "    pg.clear()  # see-through until something is drawn, like Processing's\n"
             + "    if r and r[0] == 'P3D': _pg_cam(pg, _cam_default, int(w), int(h))\n"
             + "    return pg\n"
             + "\n");
        emit("# mewnala calls key_pressed, mouse_pressed and the others before it updates key, mouse_button and mouse_x, so they\n"
             + "# would see the event before. Give them this one, and put the old values back: mewnala stops updating changed ones\n"
             + "class _ArrowCode(int):  # (eqv? key-code LEFT), though LEFT is also the mouse button\n"
             + "    __hash__ = int.__hash__\n"
             + "    def __eq__(self, o): return int(self) == o or {262: RIGHT, 263: LEFT}[int(self)] == o\n"
             + "    def __ne__(self, o): return not self == o\n"
             + "CODED = 65535\n"
             + "def _key_now(k, code):\n"
             + "    if k is not None: return _Char(k)\n"
             + "    if code == 256: return _Char(chr(27))\n"
             + "    return code if code in (257, 258, 259, 261) else CODED if code is not None else None\n"
             + "class _WheelEvent:\n"
             + "    def __init__(self, n): self.n = n\n"
             + "    def get_count(self): return int(self.n) if self.n == int(self.n) else self.n\n"
             + "if 'get_count' not in globals():\n"
             + "    def get_count(e): return e.get_count()\n"
             + "def _with_values(g, new, f, a=()):\n"
             + "    old = {n: g.get(n) for n in new}\n"
             + "    g.update(new)\n"
             + "    try: return f(*a)\n"
             + "    finally:\n"
             + "        for n, v in new.items():\n"
             + "            if type(g.get(n)) is type(v) and g.get(n) == v: g[n] = old[n]\n"
             + "_scm_wrap_base_ev = _scm_wrap\n"
             + "def _scm_wrap(g):\n"
             + "    wheel = g.get('mouse_wheel')\n"
             + "    wheel = g.pop('mouse_wheel') if callable(wheel) and not isinstance(wheel, type) else None\n"
             + "    _scm_wrap_base_ev(g)\n"
             + "    def keys(m):\n"
             + "        code = m.key_code\n"
             + "        return {'key': _key_now(m.key, code), 'key_code': _ArrowCode(code) if code in (262, 263) else code}\n"
             + "    for name in ('mouse_pressed', 'mouse_released', 'mouse_moved', 'mouse_dragged', 'key_pressed', 'key_released'):\n"
             + "        def make(f, name):\n"
             + "            def w():\n"
             + "                m = _gfx(); new = keys(m)\n"
             + "                for n in ('mouse_x', 'mouse_y', 'pmouse_x', 'pmouse_y', 'mouse_is_pressed', 'mouse_button'):\n"
             + "                    if not callable(g.get(n)): new[n] = getattr(m, n)\n"
             + "                def run_it():\n"
             + "                    r = f() if f else None\n"
             + "                    if name == 'key_pressed' and m.key_code == 256 and g.get('key') == new['key']: g['exit']()\n"
             + "                    return r\n"
             + "                return _with_values(g, new, run_it)\n"
             + "            return w\n"
             + "        f = g.get(name)\n"
             + "        if name == 'key_pressed' or callable(f): g[name] = make(f if callable(f) else None, name)\n"
             + "    d = g.get('draw')\n"
             + "    if d:\n"
             + "        def dw():\n"
             + "            m = _gfx()\n"
             + "            if wheel and m.mouse_wheel: _scm_guard(wheel)(*[_WheelEvent(-m.mouse_wheel)][:wheel.__code__.co_argcount])\n"
             + "            return _with_values(g, keys(m), d) if not callable(g.get('key')) else d()\n"
             + "        g['draw'] = dw\n"
             + "\n");
        emit("# -- sketch --\n");
        for (SExpr f : forms) {
            if (f.isForm("import")) continue;
            emitTopLevel(f);
            emit("\n");
        }

        if (!out.toString().contains("\nrun()")) emit("\n_scm_wrap(globals())\nrun()\n");
        return out.toString();
    }

    // ── Top-level ─────────────────────────────────────────────────────────────

    private void emitTopLevel(SExpr f) throws SchemeException {
        if (f.isForm("define")) { hoistLambdas(f, 0); emitDefine(f, 0); return; }
        if (f.isForm("define-record-type")) { emitRecordType(f); return; }
        if (f.isForm("define-syntax") || f.isForm("let-syntax")) {
            marker(f.line(), 0); emit("# define-syntax (skipped)\n"); return;
        }
        marker(f.line(), 0);
        emitStmt(f, 0);
    }

    // ── define ────────────────────────────────────────────────────────────────

    private void emitDefine0(SExpr f, int ind) throws SchemeException {
        List<SExpr> parts = list(f).subList(1, list(f).size());
        if (parts.isEmpty()) throw new SchemeException("empty define", f.line());
        SExpr head = parts.get(0);
        if (head instanceof SExpr.Pair hdr) {
            emitProcDef(hdr, parts.subList(1, parts.size()), ind, f.line());
        } else if (head instanceof SExpr.Sym s) {
            String py = snake(s.name());
            if (ind == 0) globalVars.add(py);
            marker(f.line(), ind); indent(ind);
            emit(py + " = ");
            if (parts.size() > 1) emitExpr(parts.get(1), ind); else emit("None");
            emit("\n");
        }
    }

    private static final java.util.Set<String> LIFECYCLE_FNS = java.util.Set.of(
        "setup", "draw", "mouse_pressed", "mouse_released",
        "mouse_moved", "mouse_dragged", "mouse_wheel_event",
        "key_pressed", "key_released"
    );

    

    private void emitProcDef(SExpr.Pair hdr, List<SExpr> body, int ind, int srcLine)
            throws SchemeException {
        List<SExpr> hl = hdr.toList();
        String name = snake(((SExpr.Sym) hl.get(0)).name());
        marker(srcLine, ind); indent(ind);
        emit("def " + name + "(");

        List<String> params = new ArrayList<>();
        boolean rest = false; String restParam = null;
        SExpr cur = hdr.cdr();
        while (cur instanceof SExpr.Pair p) {
            if (p.car() instanceof SExpr.Sym s) params.add(snake(s.name()));
            cur = p.cdr();
        }
        if (cur instanceof SExpr.Sym s) { rest = true; restParam = snake(s.name()); }

        emit(String.join(", ", params));
        if (rest) { if (!params.isEmpty()) emit(", "); emit("*" + restParam); }
        emit("):\n");

        boolean wasIn = inFunction;
        Set<String> wasLocal = new LinkedHashSet<>(localVars);
        inFunction = true; localVars.clear(); localVars.addAll(params);
        if (rest) localVars.add(restParam);

        // Hoist global declarations to top of function
        Set<String> setTargets = findSetTargets(body);
        for (String g : setTargets) {
            if (globalVars.contains(g) && !localVars.contains(g)) {
                indent(ind + 1); emit("global " + g + "\n");
                localVars.add(g);
            }
        }

        // A function calling itself in tail position loops instead of recursing.
        String selfName = ((SExpr.Sym) hl.get(0)).name();
        if (!rest && !LIFECYCLE_FNS.contains(name) && !params.contains(name))
            emitLoopBody(body, selfName, params, ind + 1);
        else
            emitBody(body, ind + 1, LIFECYCLE_FNS.contains(name));

        inFunction = wasIn; localVars.clear(); localVars.addAll(wasLocal);
    }

    private void emitBody(List<SExpr> body, int ind) throws SchemeException {
        emitBody(body, ind, false);
    }

    private void emitBody(List<SExpr> body, int ind, boolean noReturn) throws SchemeException {
        if (body.isEmpty()) { indent(ind); emit("pass\n"); return; }
        for (int i = 0; i < body.size() - 1; i++) {
            marker(body.get(i).line(), ind);
            emitStmt(body.get(i), ind);
        }
        SExpr last = body.get(body.size() - 1);
        marker(last.line(), ind);
        if (tcoName != null && !noReturn && emitTailLoop(last, ind, noReturn)) return;
        boolean isNamedLet = last.isForm("let") && last instanceof SExpr.Pair lp && lp.toList().size() > 1 && lp.toList().get(1) instanceof SExpr.Sym;
        if (isNamedLet && !noReturn) tailLets.add(last);
        boolean isPlainLet = !isNamedLet && (last.isForm("let") || last.isForm("let*") || last.isForm("letrec") || last.isForm("letrec*"));
        if (isPlainLet && !noReturn) { tailLets.add(last); emitStmt(last, ind); return; }
        if ((last.isForm("when") || last.isForm("unless")) && !noReturn) {
            List<SExpr> wf = list(last);
            hoistLambdas(wf.get(1), ind);
            indent(ind); emit(last.isForm("unless") ? "if not " : "if "); emitTest(wf.get(1), ind); emit(":\n");
            emitBody(wf.subList(2, wf.size()), ind+1, false);
            return;
        }
        // a cond or if whose branches hold loops or defines: statements, each branch returning
        if (!noReturn && (last.isForm("cond") || last.isForm("if")) && hasStmtForm(last) && !hasArrowClause(last)) {
            List<SExpr> f = list(last);
            if (last.isForm("if")) {
                hoistLambdas(f.get(1), ind);
                indent(ind); emit("if "); emitTest(f.get(1), ind); emit(":\n");
                emitBody(List.of(f.get(2)), ind+1, false);
                if (f.size() > 3) { indent(ind); emit("else:\n"); emitBody(List.of(f.get(3)), ind+1, false); }
                return;
            }
            boolean first = true;
            for (SExpr cl : f.subList(1, f.size())) {
                List<SExpr> c = list(cl);
                if (c.get(0).isSym("else")) { indent(ind); emit(first ? "if True:\n" : "else:\n"); }
                else {
                    hoistLambdas(c.get(0), ind);
                    indent(ind); emit(first ? "if " : "elif "); emitTest(c.get(0), ind); emit(":\n");
                }
                if (c.size() == 1) { indent(ind+1); emit("return "); emitExpr(c.get(0), ind+1); emit("\n"); }
                else emitBody(c.subList(1, c.size()), ind+1, false);
                first = false;
            }
            return;
        }
        boolean hasNamedLetBranch = last.isForm("if") && containsNamedLet(last);
        if (hasNamedLetBranch && !noReturn) {
            List<SExpr> f = ((SExpr.Pair) last).toList();
            indent(ind); emit("if "); emitTest(f.get(1), ind); emit(":\n");
            emitBody(List.of(f.get(2)), ind+1, false);
            if (f.size() > 3) { indent(ind); emit("else:\n"); emitBody(List.of(f.get(3)), ind+1, false); }
            return;
        }
        if (!noReturn && !last.isForm("guard") && !hasNamedLetBranch && !isNamedLet && (isSimple(last) || last.isForm("if") || last.isForm("cond") ||
            last.isForm("let") || last.isForm("let*") || last.isForm("letrec") ||
            last.isForm("and") || last.isForm("or") || last.isForm("begin"))) {
            hoistLambdas(last, ind);
            indent(ind); emit("return "); emitExpr(last, ind); emit("\n");
        } else {
            emitStmt(last, ind);
        }
    }

    

    // ── define-record-type ────────────────────────────────────────────────────

    private void emitRecordType(SExpr f) throws SchemeException {
        List<SExpr> p = list(f);
        String cls = pascal(sym(p.get(1)));
        List<SExpr> ctor = list(p.get(2));
        String ctorName = snake(sym(ctor.get(0)));
        List<String> fields = new ArrayList<>();
        for (int i = 1; i < ctor.size(); i++) fields.add(snake(sym(ctor.get(i))));
        String pred = snake(sym(p.get(3)));

        marker(f.line(), 0);
        emit("class " + cls + ":\n");
        emit("    __slots__ = " + pyStrList(fields) + "\n");
        emit("    def __init__(self, " + String.join(", ", fields) + "):\n");
        for (String fld : fields) emit("        self." + fld + " = " + fld + "\n");
        emit(ctorName + " = " + cls + "\n");
        emit(pred + " = lambda x: isinstance(x, " + cls + ")\n");

        for (int i = 4; i < p.size(); i++) {
            List<SExpr> fd = list(p.get(i));
            String fld = snake(sym(fd.get(0)));
            String acc = snake(sym(fd.get(1)));
            emit(acc + " = lambda r: r." + fld + "\n");
            if (fd.size() > 2) {
                String mod = snake(sym(fd.get(2)));
                emit(mod + " = lambda r, v: setattr(r, '" + fld + "', v)\n");
            }
        }
        emit("\n");
    }

    // ── Statements ────────────────────────────────────────────────────────────

    private void emitStmt(SExpr e, int ind) throws SchemeException {
        hoistLambdas(e, ind);
        if (e.isForm("define-values")) {
            List<SExpr> dv = list(e);
            List<String> names = new ArrayList<>();
            for (SExpr v : list(dv.get(1))) names.add(snakeBind(sym(v)));
            for (String nm : names) { if (inFunction) localVars.add(nm); else globalVars.add(nm); }
            indent(ind); emit(String.join(", ", names) + (names.size() == 1 ? "," : "") + " = _vals(");
            emitExpr(dv.get(2), ind); emit(")\n");
            return;
        }
        if (e instanceof SExpr.Nil) { indent(ind); emit("pass\n"); return; }
        if (e.isForm("define"))           { emitDefine(e, ind); return; }
        if (e.isForm("define-record-type")){ emitRecordType(e); return; }
        if (e.isForm("set!"))             { emitSet(e, ind); return; }
        if (e.isForm("begin"))            { emitBegin(e, ind); return; }
        if (e.isForm("if"))               { emitIf(e, ind, true); return; }
        if (e.isForm("cond"))             { emitCond(e, ind); return; }
        if (e.isForm("case"))             { emitCase(e, ind); return; }
        if (e.isForm("guard"))            { emitGuard(e, ind); return; }
        if (e.isForm("when"))             { emitWhen(e, ind, false); return; }
        if (e.isForm("unless"))           { emitWhen(e, ind, true); return; }
        if (e.isForm("let") || e.isForm("let*") || e.isForm("letrec") || e.isForm("letrec*"))
                                          { emitLet(e, ind); return; }
        if (e.isForm("do"))               { emitDo(e, ind); return; }
        if (e.isForm("for-each"))         { emitForEach(e, ind); return; }
        if (e.isForm("with-matrix"))      { emitWithMatrix(e, ind); return; }
        if (e.isForm("display"))          { indent(ind); emit("_display("); emitArgs(list(e).subList(1, list(e).size()), ind); emit(")\n"); return; }
        if (e.isForm("newline"))          { indent(ind); if (list(e).size() > 1) { emit("_newline("); emitExpr(nth(e,1), ind); emit(")\n"); } else emit("print()\n"); return; }
        if (e.isForm("write"))            { indent(ind); emit("write("); emitArgs(list(e).subList(1, list(e).size()), ind); emit(")\n"); return; }
        if (e.isForm("define-syntax") || e.isForm("let-syntax")) { indent(ind); emit("pass  # syntax\n"); return; }
        indent(ind); emitExpr(e, ind); emit("\n");
    }

    private void emitSet(SExpr e, int ind) throws SchemeException {
        String name = snake(sym(nth(e,1)));
        indent(ind);

        emit(name + " = "); emitExpr(nth(e,2), ind); emit("\n");
    }

    private void emitBegin(SExpr e, int ind) throws SchemeException {
        List<SExpr> stmts = list(e).subList(1, list(e).size());
        for (SExpr s : stmts) { marker(s.line(), ind); emitStmt(s, ind); }
    }

    private void emitIf(SExpr e, int ind, boolean asStmt) throws SchemeException {
        SExpr test = nth(e,1), then = nth(e,2);
        SExpr els = list(e).size() > 3 ? nth(e,3) : null;
        if (asStmt) {
            indent(ind); emit("if "); emitTest(test, ind); emit(":\n");
            marker(then.line(), ind+1); emitStmt(then, ind+1);
            if (els != null) { indent(ind); emit("else:\n"); marker(els.line(), ind+1); emitStmt(els, ind+1); }
        } else {
            emit("("); emitExpr(then, ind); emit(" if "); emitTest(test, ind); emit(" else ");
            if (els != null) emitExpr(els, ind); else emit("None");
            emit(")");
        }
    }

    private void emitCondExpr(SExpr.Pair form, int ind) throws SchemeException {
        // cond in expression position -> nested ternary: (v if test else ...)
        List<SExpr> clauses = list(form).subList(1, list(form).size());
        emitCondClauses(clauses, 0, ind);
    }

    private void emitCondClauses(List<SExpr> clauses, int i, int ind) throws SchemeException {
        if (i >= clauses.size()) { emit("None"); return; }
        List<SExpr> clause = list(clauses.get(i));
        SExpr test = clause.get(0);
        if (test.isSym("else")) {
            if (clause.size() > 1) emitSeqExpr(clause.subList(1, clause.size()), ind); else emit("None");
            return;
        }
        boolean arrow = clause.size() == 3 && clause.get(1).isSym("=>");
        emit("(");
        if (arrow || clause.size() == 1) {
            // Capture the test once: (f(_c) if (_c := test) else ...) / (_c if (_c := test) else ...)
            String t = "_c" + (++condN);
            if (arrow) { emitExpr(clause.get(2), ind); emit("(" + t + ")"); } else emit(t);
            emit(" if (" + t + " := "); emitExpr(test, ind); emit(")"); if (!isBoolExpr(test)) emit(" is not False");
        } else {
            emitSeqExpr(clause.subList(1, clause.size()), ind);
            emit(" if "); emitTest(test, ind);
        }
        emit(" else ");
        emitCondClauses(clauses, i + 1, ind);
        emit(")");
    }

    // Several forms in expression position: evaluate all in order, value of the last.
    private void emitSeqExpr(List<SExpr> forms, int ind) throws SchemeException {
        if (forms.size() == 1) { emitExpr(forms.get(0), ind); return; }
        emit("(");
        for (int k = 0; k < forms.size(); k++) { if (k > 0) emit(", "); emitExpr(forms.get(k), ind); }
        emit(")[-1]");
    }

    private void emitCond(SExpr e, int ind) throws SchemeException {
        List<SExpr> clauses = list(e).subList(1, list(e).size());
        boolean first = true;
        for (SExpr clause : clauses) {
            List<SExpr> c = list(clause);
            boolean isElse = c.get(0).isSym("else");
            boolean arrow = !isElse && c.size() == 3 && c.get(1).isSym("=>");
            indent(ind);
            if (isElse) emit("else:\n");
            else if (arrow) {
                String t = "_c" + (++condN);
                emit((first ? "if (" : "elif (") + t + " := "); emitExpr(c.get(0), ind); emit(")"); if (!isBoolExpr(c.get(0))) emit(" is not False"); emit(":\n");
                indent(ind+1); emitExpr(c.get(2), ind+1); emit("(" + t + ")\n");
                first = false;
                continue;
            }
            else { emit(first ? "if " : "elif "); emitTest(c.get(0), ind); emit(":\n"); }
            List<SExpr> body = c.subList(1, c.size());
            if (body.isEmpty()) { indent(ind+1); emit("pass\n"); }
            else for (SExpr b : body) emitStmt(b, ind+1);
            first = false;
        }
    }

    private void emitCaseExpr(SExpr.Pair form, int ind) throws SchemeException {
        List<SExpr> parts = list(form);
        SExpr key = parts.get(1);
        List<SExpr> clauses = parts.subList(2, parts.size());
        boolean hasElse = clauses.stream().anyMatch(c -> list(c).get(0).isSym("else"));
        String caseKey = "_c" + (++condN);
        emit("(");
        boolean first2 = true;
        for (int i = 0; i < clauses.size(); i++) {
            List<SExpr> clause = list(clauses.get(i));
            SExpr datums = clause.get(0);
            SExpr val = clause.get(clause.size()-1);
            List<SExpr> vals = clause.subList(1, clause.size());
            if (datums.isSym("else")) {
                if (!first2) emit(" else ");
                emitSeqExpr(vals, ind);
            } else {
                if (!first2) emit(" else ");
                emitSeqExpr(vals, ind);
                emit(" if ");
                // Evaluate the key once: the first test captures it, later tests reuse it.
                if (first2) { emit("(" + caseKey + " := "); emitExpr(key, ind); emit(")"); }
                else emit(caseKey);
                emit(" in ");
                List<SExpr> ds = list(datums);
                emit("(");
                for (int j = 0; j < ds.size(); j++) {
                    if (j > 0) emit(", ");
                    emitQuote(ds.get(j));
                }
                emit(",)");
                first2 = false;
            }
        }
        if (!hasElse) emit(" else None");
        emit(")");
    }

    private void emitGuard(SExpr e, int ind) throws SchemeException {
        // (guard (var clause...) body...)
        List<SExpr> parts = list(e);
        String var = snake(sym(list(parts.get(1)).get(0)));
        List<SExpr> clauses = list(parts.get(1)).subList(1, list(parts.get(1)).size());
        List<SExpr> body = parts.subList(2, parts.size());
        indent(ind); emit("try:\n");
        // emit body - last expression should be returned
        for (int i = 0; i < body.size() - 1; i++) emitStmt(body.get(i), ind+1);
        indent(ind+1); emit("return "); emitExpr(body.get(body.size()-1), ind+1); emit("\n");
        indent(ind); emit("except Exception as " + var + ":\n");
        indent(ind+1); emit(var + " = _unwrap(" + var + ")\n");
        boolean handled = false;
        for (SExpr clause : clauses) {
            List<SExpr> c = list(clause);
            SExpr test = c.get(0);
            if (test.isSym("else") || (test instanceof SExpr.Bool b && b.value())) {
                indent(ind+1);
                if (c.size() > 1) { emit("return "); emitExpr(c.get(c.size()-1), ind+1); emit("\n"); }
                else emit("pass\n");
                handled = true;
            } else {
                indent(ind+1); emit("if "); emitTest(test, ind+1); emit(":\n");
                indent(ind+2);
                if (c.size() > 1) { emit("return "); emitExpr(c.get(c.size()-1), ind+2); emit("\n"); }
                else emit("pass\n");
            }
        }
        if (!handled) { indent(ind+1); emit("raise\n"); }
    }

    private int guardCount = 0;

    private void emitGuardExpr(SExpr.Pair form, int ind) throws SchemeException {
        // guard in expression pos: emit a local def and call it
        List<SExpr> parts = list(form);
        String var = snake(sym(list(parts.get(1)).get(0)));
        List<SExpr> clauses = list(parts.get(1)).subList(1, list(parts.get(1)).size());
        List<SExpr> body = parts.subList(2, parts.size());
        String fn = "_guard_" + (guardCount++);
        // We can't emit a def inside an expression, so we put it before
        // by using the outer emitter's position — emit as call to inline lambda
        // Workaround: use exec-style helper via (lambda: ...) ()
        emit("(lambda: ");
        // try block inline not possible in Python — use nested function trick
        // emit: next(iter([body_result]), handler_result) won't work either
        // Best approach: just emit try/except as statement before, store in temp var
        // For now emit None and rely on statement form
        emit("None)()");
    }

    private void emitCase(SExpr e, int ind) throws SchemeException {
        indent(ind); emit("_cv = "); emitExpr(nth(e,1), ind); emit("\n");
        List<SExpr> clauses = list(e).subList(2, list(e).size());
        boolean first = true;
        for (SExpr clause : clauses) {
            List<SExpr> c = list(clause);
            boolean isElse = c.get(0).isSym("else");
            indent(ind);
            if (isElse) emit("else:\n");
            else { emit(first ? "if " : "elif "); emit("_cv in "); emitQuote(c.get(0)); emit(":\n"); }
            for (int i = 1; i < c.size(); i++) emitStmt(c.get(i), ind+1);
            first = false;
        }
    }

    private void emitWhen(SExpr e, int ind, boolean negate) throws SchemeException {
        indent(ind); emit(negate ? "if not " : "if "); emitTest(nth(e,1), ind); emit(":\n");
        List<SExpr> body = list(e).subList(2, list(e).size());
        if (body.isEmpty()) { indent(ind+1); emit("pass\n"); }
        else for (SExpr b : body) emitStmt(b, ind+1);
    }

    private void emitLet(SExpr e, int ind) throws SchemeException {
        boolean tailPos = tailLets.remove(e);
        String hlet = hoistedLets.get(e);
        if (hlet != null) { indent(ind); if (tailPos) emit("return "); emitHoistedLetCall(e, hlet, ind); emit("\n"); return; }
        List<SExpr> parts = list(e);
        SExpr second = parts.get(1);
        // Named let
        if (second instanceof SExpr.Sym loopSym) {
            String loopName = snake(loopSym.name());
            List<SExpr> bindings = list(parts.get(2));
            List<SExpr> body = parts.subList(3, parts.size());
            List<String> params = new ArrayList<>();
            List<SExpr> inits  = new ArrayList<>();
            for (SExpr b : bindings) {
                List<SExpr> bl = list(b);
                params.add(snakeBind(sym(bl.get(0))));
                inits.add(bl.size() > 1 ? bl.get(1) : new SExpr.Nil(b.line()));
            }
            marker(e.line(), ind); indent(ind);
            emit("def " + loopName + "(" + String.join(", ", params) + "):\n");
            boolean wi = inFunction; Set<String> wl = new LinkedHashSet<>(localVars);
            inFunction = true; localVars.clear(); localVars.addAll(params);
            // Hoist globals used in named let body
            Set<String> loopGlobals = findSetTargets(body);
            for (String g : loopGlobals) {
                if (globalVars.contains(g) && !params.contains(g)) {
                    indent(ind+1); emit("global " + g + "\n");
                    localVars.add(g);
                }
            }
            emitLoopBody(body, loopSym.name(), params, ind+1);
            inFunction = wi; localVars.clear(); localVars.addAll(wl);
            indent(ind); emit((tailPos ? "return " : "") + loopName + "("); emitArgs(inits, ind); emit(")\n");
            return;
        }
        // Regular let as statements. Statement lets share the function's Python scope, so each
        // binding gets a fresh name; otherwise it would clobber (or make local) an outer variable.
        List<SExpr> bindings = list(second);
        List<SExpr> body = new ArrayList<>(parts.subList(2, parts.size()));
        boolean star = e.isForm("let*"), rec = e.isForm("letrec") || e.isForm("letrec*");
        List<String> olds = new ArrayList<>(), news = new ArrayList<>();
        for (SExpr b : bindings) { String n = sym(list(b).get(0)); olds.add(n); news.add(freshName(n, "__l" + (++letN))); }
        java.util.Map<String, String> full = new java.util.HashMap<>();
        for (int k = 0; k < olds.size(); k++) full.put(olds.get(k), news.get(k));
        for (int i = 0; i < bindings.size(); i++) {
            List<SExpr> bl = list(bindings.get(i));
            SExpr init = bl.size() > 1 ? bl.get(1) : null;
            if (init != null && (star || rec)) {
                java.util.Map<String, String> seen = new java.util.HashMap<>();
                int upto = rec ? bindings.size() : i;
                for (int k = 0; k < upto; k++) seen.put(olds.get(k), news.get(k));
                init = subst(init, seen);
            }
            String varName = snakeBind(news.get(i));
            localVars.add(varName);
            marker(bindings.get(i).line(), ind); indent(ind);
            emit(varName + " = ");
            if (init != null) emitExpr(init, ind); else emit("None");
            emit("\n");
        }
        for (int j = 0; j < body.size(); j++) body.set(j, subst(body.get(j), full));
        emitBody(body, ind, !tailPos);
    }

    private void emitDo(SExpr e, int ind) throws SchemeException {
        List<SExpr> parts = list(e);
        List<SExpr> varSpecs = list(parts.get(1));
        List<SExpr> term = list(parts.get(2));
        List<SExpr> body = parts.subList(3, parts.size());
        for (SExpr vs : varSpecs) {
            List<SExpr> v = list(vs);
            indent(ind); emit(snake(sym(v.get(0))) + " = "); emitExpr(v.get(1), ind); emit("\n");
        }
        indent(ind); emit("while True:\n");
        indent(ind+1); emit("if "); emitTest(term.get(0), ind+1); emit(":\n");
        if (term.size() > 1) {
            SExpr lastTerm = term.get(term.size()-1);
            for (int i = 1; i < term.size() - 1; i++) emitStmt(term.get(i), ind+2);
            // Only return if last term produces a value (not a mutation)
            boolean isMutation = lastTerm.isForm("set!") || lastTerm.isForm("vector-set!") ||
                lastTerm.isForm("set-car!") || lastTerm.isForm("set-cdr!") ||
                lastTerm.isForm("define") || lastTerm.isForm("for-each") ||
                lastTerm.isForm("display") || lastTerm.isForm("newline");
            if (!isMutation && (isSimple(lastTerm) || lastTerm.isForm("if") || lastTerm.isForm("cond") || lastTerm.isForm("let") || lastTerm.isForm("let*"))) {
                indent(ind+2); emit("return "); emitExpr(lastTerm, ind+2); emit("\n");
            } else {
                emitStmt(lastTerm, ind+2);
                indent(ind+2); emit("break\n");
            }
        } else { indent(ind+2); emit("break\n"); }
        for (SExpr b : body) emitStmt(b, ind+1);
        // steps
        List<String> stepVars = new ArrayList<>();
        List<SExpr> stepExprs = new ArrayList<>();
        for (SExpr vs : varSpecs) {
            List<SExpr> v = list(vs);
            if (v.size() > 2) { stepVars.add(snake(sym(v.get(0)))); stepExprs.add(v.get(2)); }
        }
        if (!stepVars.isEmpty()) {
            if (stepVars.size() == 1) {
                // Single step — assign directly
                indent(ind+1); emit(stepVars.get(0) + " = "); emitExpr(stepExprs.get(0), ind+1); emit("\n");
            } else {
                indent(ind+1); emit("_ds = ("); emitArgs(stepExprs, ind+1); emit(",)\n");
                for (int i = 0; i < stepVars.size(); i++) {
                    indent(ind+1); emit(stepVars.get(i) + " = _ds[" + i + "]\n");
                }
            }
        }
    }

    /** The loop variables when a for-each can be a plain Python loop, else null. */
    private List<String> forEachLoopNames(SExpr e) {
        if (!inFunction || !e.isForm("for-each")) return null;
        List<SExpr> args = list(e).subList(1, list(e).size());
        if (args.size() < 2 || !args.get(0).isForm("lambda") || list(args.get(0)).size() <= 2
                || !(list(args.get(0)).get(1) instanceof SExpr.Pair pl)) return null;
        List<SExpr> ps = list(pl);
        if (ps.size() != args.size() - 1 || pl.toList().size() != ps.size()) return null;
        List<String> names = new ArrayList<>();
        for (SExpr p : ps) {
            if (!(p instanceof SExpr.Sym ps0)) return null;
            String nm = snakeBind(ps0.name());
            if (localVars.contains(nm) || globalVars.contains(nm)) return null;
            names.add(nm);
        }
        return names;
    }

    private void emitForEach(SExpr e, int ind) throws SchemeException {
        List<SExpr> args = list(e).subList(1, list(e).size());
        // (for-each (lambda (x) body...) xs): a plain Python loop, so the body
        // can hold defines, loops and set! of the function's own variables
        List<String> names = forEachLoopNames(e);
        if (names != null) {
            {
                for (SExpr a : args.subList(1, args.size())) hoistLambdas(a, ind);
                indent(ind);
                emit("for " + String.join(", ", names) + " in ");
                if (args.size() == 2) emitExpr(args.get(1), ind);
                else { emit("zip("); emitArgs(args.subList(1, args.size()), ind); emit(")"); }
                emit(":\n");
                localVars.addAll(names);
                List<SExpr> body = list(args.get(0)).subList(2, list(args.get(0)).size());
                for (SExpr b : body) { marker(b.line(), ind+1); emitStmt(b, ind+1); }
                return;
            }
        }
        indent(ind);
        if (args.size() == 2) {
            emit("for _fi in "); emitExpr(args.get(1), ind); emit(":\n");
            indent(ind+1); emitExpr(args.get(0), ind+1); emit("(_fi)\n");
        } else {
            emit("for _fi in zip("); emitArgs(args.subList(1, args.size()), ind); emit("):\n");
            indent(ind+1); emitExpr(args.get(0), ind+1); emit("(*_fi)\n");
        }
    }

    private void emitWithMatrix(SExpr e, int ind) throws SchemeException {
        indent(ind); emit("push_matrix()\n");
        for (SExpr b : list(e).subList(1, list(e).size())) emitStmt(b, ind);
        indent(ind); emit("pop_matrix()\n");
    }

    // ── Expressions ───────────────────────────────────────────────────────────

    private void emitExpr(SExpr e, int ind) throws SchemeException {
        if (e instanceof SExpr.Bool b)   { emit(b.value() ? "True" : "False"); }
        else if (e instanceof SExpr.Num n)    { emit(n.raw()); }
        else if (e instanceof SExpr.Str s)    { emitStr(s.value()); }
        else if (e instanceof SExpr.Char ch)  { emit("_Char('" + esc(ch.toJavaChar()) + "')"); }
        else if (e instanceof SExpr.Nil)      { emit("[]"); }
        else if (e instanceof SExpr.Vec v)    {
            emit("["); for (int i = 0; i < v.elements().size(); i++) { if (i>0) emit(", "); emitExpr(v.elements().get(i), ind); } emit("]");
        }
        else if (e instanceof SExpr.ByteVec bv) {
            emit("bytearray(["); for (int i = 0; i < bv.bytes().size(); i++) { if (i>0) emit(", "); emit(String.valueOf(bv.bytes().get(i))); } emit("])");
        }
        else if (e instanceof SExpr.Sym sym)  {
            // mouse positions are whole numbers in Processing (they can index a vector); mewnala has floats
            boolean mouse = sym.name().matches("p?mouse-[xy]") && !localVars.contains(snake(sym.name()));
            if (mouse) emit("_whole(");
            emitSym(sym);
            if (mouse) emit(")");
        }
        else if (e instanceof SExpr.Pair pair){ emitApp(pair, ind); }
    }

    private void emitSym(SExpr.Sym sym) {
        String n = sym.name();
        // Only use CONST for uppercase identifiers (Processing constants)
        if (n.equals(n.toUpperCase()) && CONST.containsKey(n)) { emit(CONST.get(n)); return; }
        if (DYNATTR.containsKey(n)) { emit(DYNATTR.get(n)); return; }
        emit(snake(n));
    }

    private void emitApp(SExpr.Pair pair, int ind) throws SchemeException {
        SExpr head = pair.car();
        List<SExpr> args = pair.cdr() instanceof SExpr.Nil ? List.of() : list(pair).subList(1, list(pair).size());

        if (!(head instanceof SExpr.Sym sym)) {
            emit("("); emitExpr(head, ind); emit(")("); emitArgs(args, ind); emit(")"); return;
        }

        String name = sym.name();
        // (width img), (height pg), (pixels img): the size or pixels of an
        // image or graphics, like img.width in Processing
        if (args.size() == 1 && !localVars.contains(snake(name))
                && (name.equals("width") || name.equals("height") || name.equals("pixels")
                    || name.equals("pixel-width") || name.equals("pixel-height"))) {
            emit("_obj_attr('" + DYNATTR.getOrDefault(name, "pixels") + "', "); emitExpr(args.get(0), ind); emit(")"); return;
        }
        switch (name) {
            case "quote"      -> { emitQuote(args.isEmpty() ? new SExpr.Nil(pair.line()) : args.get(0)); return; }
            case "quasiquote" -> { emitQQ(args.get(0), ind); return; }
            case "lambda"     -> { emitLambda(pair, ind); return; }
            case "if"         -> { emitIf(pair, ind, false); return; }
            case "cond"       -> { emitCondExpr(pair, ind); return; }
            case "case"       -> { emitCaseExpr(pair, ind); return; }
            case "guard"      -> { emitGuardExpr(pair, ind); return; }
            case "and"        -> { emitAndOr(args, ind, "and", "True"); return; }
            case "or"         -> { emitAndOr(args, ind, "or",  "False"); return; }
            case "not"        -> { if (isBoolExpr(args.get(0))) { emit("(not "); emitExpr(args.get(0), ind); emit(")"); } else { emit("(("); emitExpr(args.get(0), ind); emit(") is False)"); } return; }
            case "begin"      -> { emitBeginExpr(pair, ind); return; }
            case "let","let*","letrec","letrec*" -> { emitLetExpr(pair, ind); return; }
            case "values"     -> { if (args.size()==1) emitExpr(args.get(0),ind); else { emit("("); emitArgs(args,ind); emit(")"); } return; }
            case "set!"       -> { emitSetExpr(pair, ind); return; }
            case "when","unless" -> { emit("None"); return; }
            case "vector"     -> { emit("["); emitArgs(args, ind); emit("]"); return; }
            case "vector-ref" -> { emit("vector_ref("); emitExpr(args.get(0),ind); emit(", "); emitExpr(args.get(1),ind); emit(")"); return; }
            case "vector-set!" -> { emitExpr(args.get(0),ind); emit(".__setitem__("); emitExpr(args.get(1),ind); emit(", "); emitExpr(args.get(2),ind); emit(")"); return; }
            case "vector-length","string-length","length" -> { emit("len("); emitExpr(args.get(0),ind); emit(")"); return; }
            case "apply"      -> { emitApply(args, ind); return; }
            case "map"        -> { emit("_map("); emitArgs(args,ind); emit(")"); return; }
            case "filter"     -> {
                boolean processing = args.size() != 2 || isFilterMode(args.get(0)) || isFilterMode(args.get(1));
                if (processing) { emit("_pfilter("); emitArgs(args, ind); emit(")"); return; }
                emit("list(filter("); emitExpr(args.get(0),ind); emit(", "); emitExpr(args.get(1),ind); emit("))"); return; }
            case "for-each"   -> { emit("_for_each("); for (int k = 0; k < args.size(); k++) { if (k > 0) emit(", "); emitExpr(args.get(k),ind); } emit(")"); return; }
            case "fold-left","foldl" -> { emit("__import__('functools').reduce("); emitExpr(args.get(0),ind); emit(", "); emitExpr(args.get(2),ind); emit(", "); emitExpr(args.get(1),ind); emit(")"); return; }
            case "error"      -> { emit("_err("); emitArgs(args,ind); emit(")"); return; }
            case "void"       -> { emit("None"); return; }
            case "display"    -> { emit("_display("); emitArgs(args,ind); emit(")"); return; }
            case "newline"    -> { if (!args.isEmpty()) { emit("_newline("); emitExpr(args.get(0),ind); emit(")"); } else emit("print()"); return; }
            case "symbol->string" -> { emit("str("); emitExpr(args.get(0),ind); emit(")"); return; }
            case "exact->inexact","inexact" -> { emit("float("); emitExpr(args.get(0),ind); emit(")"); return; }
            case "inexact->exact","exact","floor->exact","truncate->exact" -> { emit("int("); emitExpr(args.get(0),ind); emit(")"); return; }
            case "char->integer" -> { emit("ord("); emitExpr(args.get(0),ind); emit(")"); return; }
            case "integer->char" -> { emit("chr("); emitExpr(args.get(0),ind); emit(")"); return; }
            case "string->list"  -> { emit("list("); emitExpr(args.get(0),ind); emit(")"); return; }
            case "list->string"  -> { emit("''.join("); emitExpr(args.get(0),ind); emit(")"); return; }
            case "string-append" -> { if (args.isEmpty()) emit("\"\""); else emitBinOp(args, " + ", ind); return; }
            case "substring"  -> { emitExpr(args.get(0),ind); emit("["); emitExpr(args.get(1),ind); emit(":"); if(args.size()>2) emitExpr(args.get(2),ind); emit("]"); return; }
            case "string-ref" -> { emit("string_ref("); emitExpr(args.get(0),ind); emit(", "); emitExpr(args.get(1),ind); emit(")"); return; }
            case "string-upcase"  -> { emitExpr(args.get(0),ind); emit(".upper()"); return; }
            case "string-downcase" -> { emitExpr(args.get(0),ind); emit(".lower()"); return; }
            case "string=?"  -> { emitExpr(args.get(0),ind); emit(" == "); emitExpr(args.get(1),ind); return; }
            case "string<?"  -> { emitExpr(args.get(0),ind); emit(" < ");  emitExpr(args.get(1),ind); return; }
            case "string>?"  -> { emitExpr(args.get(0),ind); emit(" > ");  emitExpr(args.get(1),ind); return; }
            case "iota"       -> {
                if (args.size()==1) { emit("list(range("); emitExpr(args.get(0),ind); emit("))"); }
                else { emit("list(range("); emitExpr(args.get(1),ind); emit(", "); emitExpr(args.get(1),ind); emit(" + "); emitExpr(args.get(0),ind); emit("))"); }
                return;
            }
        }

        // arithmetic
        String arith = arithOp(name, args, ind);
        if (arith != null) { emit(arith); return; }

        // comparison / predicate
        String cmp = cmpOp(name, args, ind);
        if (cmp != null) { emit(cmp); return; }

        // list ops
        String lop = listOp(name, args, ind);
        if (lop != null) { emit(lop); return; }

        // mewnala functions
        if (MEWNALA_FNS.contains(name)) {
            emit(snake(name) + "("); emitArgs(args, ind); emit(")"); return;
        }

        // general call
        emit(snake(name) + "("); emitArgs(args, ind); emit(")");
    }

    private void emitLambda(SExpr.Pair form, int ind) throws SchemeException {
        String hz = hoisted.get(form);
        if (hz != null) { emit(hz); return; }
        List<SExpr> parts = list(form);
        SExpr paramForm = parts.get(1);
        List<SExpr> body = parts.subList(2, parts.size());
        List<String> params = new ArrayList<>();
        boolean rest = false; String restP = null;
        if (paramForm instanceof SExpr.Pair pp) {
            SExpr cur = pp;
            while (cur instanceof SExpr.Pair p) { if (p.car() instanceof SExpr.Sym s) params.add(snake(s.name())); cur = p.cdr(); }
            if (cur instanceof SExpr.Sym s) { rest = true; restP = snake(s.name()); }
        } else if (paramForm instanceof SExpr.Sym s) { rest = true; restP = snake(s.name()); }
        String ps = String.join(", ", params) + (rest ? (params.isEmpty()?"":", ") + "*" + restP : "");
        if (body.size() == 1 && isSimple(body.get(0))) {
            emit("(lambda " + ps + ": "); emitExpr(body.get(0), ind); emit(")");
        } else {
            // Every body form runs in order; the lambda returns the last one's value.
            emit("(lambda " + ps + ": ");
            if (body.size() == 1) emitExpr(body.get(0), ind);
            else {
                emit("(");
                for (int i = 0; i < body.size(); i++) { if (i > 0) emit(", "); emitExpr(body.get(i), ind); }
                emit(")[-1]");
            }
            emit(")");
        }
    }


    // Lambdas that set! an outer variable can't be Python lambdas: a walrus would bind a
    // lambda-local. Emit each as a def (with nonlocal/global) just above the statement using it.
    private boolean isNamedLetForm(SExpr e) {
        return e.isForm("let") && list(e).size() > 2 && list(e).get(1) instanceof SExpr.Sym;
    }

    // Before a statement: hoist lambdas that set! outer variables, and named lets used as
    // values, into defs above it. A named let that IS the statement is emitted by emitLet.
    private void hoistLambdas(SExpr e, int ind) throws SchemeException {
        if (isNamedLetForm(e)) return;
        if (forEachLoopNames(e) != null) return;  // emitForEach hoists what its lists need
        if (e.isForm("define") && list(e).size() > 2 && list(e).get(1) instanceof SExpr.Sym) {
            for (SExpr v : list(e).subList(2, list(e).size())) hoistInner(v, ind);
            return;
        }
        hoistInner(e, ind);
    }

    private void hoistInner(SExpr e, int ind) throws SchemeException {
        if (!(e instanceof SExpr.Pair)) return;
        if (e.isForm("quote") || e.isForm("quasiquote") || e.isForm("define")) return;
        if (isNamedLetForm(e)) { hoistNamedLet(e, ind); return; }
        if (e.isForm("lambda")) { hoistLambda((SExpr.Pair) e, ind); return; }
        SExpr cur = e;
        while (cur instanceof SExpr.Pair c) { hoistInner(c.car(), ind); cur = c.cdr(); }
    }


    /** A do loop or a define somewhere in e (not inside a lambda): needs Python statements. */
    private boolean hasStmtForm(SExpr e) {
        if (!(e instanceof SExpr.Pair)) return false;
        if (e.isForm("quote") || e.isForm("quasiquote") || e.isForm("lambda")) return false;
        if (e.isForm("do") || e.isForm("define")) return true;
        SExpr cur = e;
        while (cur instanceof SExpr.Pair c) { if (hasStmtForm(c.car())) return true; cur = c.cdr(); }
        return false;
    }

    private boolean hasArrowClause(SExpr e) {
        if (!e.isForm("cond")) return false;
        for (SExpr cl : list(e).subList(1, list(e).size()))
            if (cl instanceof SExpr.Pair && list(cl).size() > 1 && list(cl).get(1).isSym("=>")) return true;
        return false;
    }

    private boolean hasNamedLet(SExpr e) {
        if (!(e instanceof SExpr.Pair)) return false;
        if (e.isForm("quote") || e.isForm("quasiquote")) return false;
        if (isNamedLetForm(e)) return true;
        SExpr cur = e;
        while (cur instanceof SExpr.Pair c) { if (hasNamedLet(c.car())) return true; cur = c.cdr(); }
        return false;
    }

    private void hoistNamedLet(SExpr form, int ind) throws SchemeException {
        if (hoistedLets.containsKey(form)) return;
        List<SExpr> ps = list(form);
        String orig = sym(ps.get(1));
        String fresh = freshName(orig, "__n" + (++letN));
        List<SExpr> bindings = list(ps.get(2));
        List<String> pnames = new ArrayList<>();
        java.util.Set<String> praw = new java.util.HashSet<>();
        for (SExpr b : bindings) { String n = sym(list(b).get(0)); praw.add(n); pnames.add(snakeBind(n)); }
        java.util.Map<String, String> m = new java.util.HashMap<>();
        if (!praw.contains(orig)) m.put(orig, fresh);
        List<SExpr> body = new ArrayList<>(ps.subList(3, ps.size()));
        for (int j = 0; j < body.size(); j++) body.set(j, subst(body.get(j), m));
        String pyName = snakeBind(fresh);
        hoistedLets.put(form, pyName);
        marker(form.line(), ind); indent(ind);
        emit("def " + pyName + "(" + String.join(", ", pnames) + "):\n");
        boolean wi = inFunction;
        Set<String> wl = new LinkedHashSet<>(localVars);
        List<String> outerLocal = new ArrayList<>(), outerGlobal = new ArrayList<>();
        for (String t : findSetTargets(body)) {
            if (pnames.contains(t)) continue;
            if (globalVars.contains(t)) outerGlobal.add(t);
            else if (wi && wl.contains(t)) outerLocal.add(t);
        }
        if (!outerLocal.isEmpty())  { indent(ind+1); emit("nonlocal " + String.join(", ", outerLocal) + "\n"); }
        if (!outerGlobal.isEmpty()) { indent(ind+1); emit("global " + String.join(", ", outerGlobal) + "\n"); }
        inFunction = true;
        localVars.clear(); localVars.addAll(pnames); localVars.addAll(outerLocal); localVars.addAll(outerGlobal);
        emitLoopBody(body, fresh, pnames, ind+1);
        inFunction = wi;
        localVars.clear(); localVars.addAll(wl);
    }

    private void emitHoistedLetCall(SExpr form, String name, int ind) throws SchemeException {
        List<SExpr> inits = new ArrayList<>();
        for (SExpr b : list(list(form).get(2))) { List<SExpr> bl = list(b); inits.add(bl.size() > 1 ? bl.get(1) : new SExpr.Nil(b.line())); }
        emit(name + "("); emitArgs(inits, ind); emit(")");
    }

    private void hoistLambda(SExpr.Pair form, int ind) throws SchemeException {
        if (hoisted.containsKey(form)) return;
        List<SExpr> parts = list(form);
        if (parts.size() < 3) return;
        List<SExpr> body = parts.subList(2, parts.size());
        List<String> params = new ArrayList<>();
        String restP = null;
        SExpr pf = parts.get(1);
        while (pf instanceof SExpr.Pair pp) { if (pp.car() instanceof SExpr.Sym ps) params.add(snake(ps.name())); pf = pp.cdr(); }
        if (pf instanceof SExpr.Sym rs) restP = snake(rs.name());
        List<String> own = new ArrayList<>(params);
        if (restP != null) own.add(restP);
        List<String> outerLocal = new ArrayList<>(), outerGlobal = new ArrayList<>();
        for (String t : findSetTargets(body)) {
            if (own.contains(t)) continue;
            if (globalVars.contains(t)) outerGlobal.add(t);
            else if (inFunction && localVars.contains(t)) outerLocal.add(t);
            else return; // not reachable from a def here; leave the lambda as it is
        }
        boolean loopInside = false;
        for (SExpr b : body) if (hasNamedLet(b) || hasStmtForm(b)) loopInside = true;
        // A named let needs statement context, so a lambda containing one becomes a def too.
        if (outerLocal.isEmpty() && outerGlobal.isEmpty() && !loopInside) return;
        String name = "_lam" + (++lamN);
        hoisted.put(form, name);
        indent(ind);
        emit("def " + name + "(" + String.join(", ", params)
             + (restP != null ? (params.isEmpty() ? "" : ", ") + "*" + restP : "") + "):\n");
        if (!outerLocal.isEmpty())  { indent(ind+1); emit("nonlocal " + String.join(", ", outerLocal) + "\n"); }
        if (!outerGlobal.isEmpty()) { indent(ind+1); emit("global " + String.join(", ", outerGlobal) + "\n"); }
        boolean wi = inFunction;
        Set<String> wl = new LinkedHashSet<>(localVars);
        inFunction = true;
        localVars.clear(); localVars.addAll(own); localVars.addAll(outerLocal); localVars.addAll(outerGlobal);
        emitLoopBody(body, null, own, ind+1);
        inFunction = wi;
        localVars.clear(); localVars.addAll(wl);
    }


    // Scheme: only #f is false. Python: 0, [], "" and None are false too.
    // Tests that already yield a bool stay as they are; anything else is compared against False.
    private boolean isBoolExpr(SExpr e) {
        if (!(e instanceof SExpr.Pair p) || !(p.car() instanceof SExpr.Sym h)) return false;
        String n = h.name();
        if (n.equals("and") || n.equals("or")) {
            for (SExpr a : list(e).subList(1, list(e).size())) if (!isBoolExpr(a)) return false;
            return true;
        }
        return n.endsWith("?") || n.equals("<") || n.equals(">") || n.equals("=")
            || n.equals("<=") || n.equals(">=") || n.equals("not");
    }

    private void emitTest(SExpr t, int ind) throws SchemeException {
        if (isBoolExpr(t)) { emitExpr(t, ind); return; }
        emit("(("); emitExpr(t, ind); emit(") is not False)");
    }


    // A fresh variant of a Scheme name: the tag goes before trailing punctuation, so names
    // like ev? or set-x! still map to valid Python after snake-casing (ev__l3? -> ev_l3_p).
    static String freshName(String n, String tag) {
        int e = n.length();
        while (e > 0 && !Character.isLetterOrDigit(n.charAt(e - 1))) e--;
        if (e == 0) return n + tag;
        return n.substring(0, e) + tag + n.substring(e);
    }

    private static SExpr chainOf(List<SExpr> xs, SExpr tail, int line) {
        SExpr r = tail;
        for (int i = xs.size() - 1; i >= 0; i--) r = new SExpr.Pair(xs.get(i), r, line);
        return r;
    }

    private static java.util.Map<String, String> without(java.util.Map<String, String> m, java.util.Collection<String> names) {
        boolean hit = false;
        for (String n : names) if (m.containsKey(n)) { hit = true; break; }
        if (!hit) return m;
        java.util.Map<String, String> r = new java.util.HashMap<>(m);
        r.keySet().removeAll(names);
        return r;
    }

    private static java.util.Set<String> binderNames(SExpr params) {
        java.util.Set<String> out = new java.util.HashSet<>();
        while (params instanceof SExpr.Pair pp) { if (pp.car() instanceof SExpr.Sym s) out.add(s.name()); params = pp.cdr(); }
        if (params instanceof SExpr.Sym s) out.add(s.name());
        return out;
    }

    // Rename free occurrences of variables (all at once), leaving quoted data alone and
    // stopping where an inner lambda/let/do rebinds the same name.
    private SExpr subst(SExpr e, java.util.Map<String, String> m) {
        if (m.isEmpty()) return e;
        if (e instanceof SExpr.Sym s) { String t = m.get(s.name()); return t == null ? e : new SExpr.Sym(t, s.line()); }
        if (!(e instanceof SExpr.Pair p)) return e;
        if (e.isForm("quote")) return e;
        if (e.isForm("quasiquote")) return substQQ(e, m);
        if (e.isForm("lambda")) {
            List<SExpr> ps = list(e);
            if (ps.size() > 2) {
                java.util.Map<String, String> in = without(m, binderNames(ps.get(1)));
                List<SExpr> out = new ArrayList<>(ps.subList(0, 2));
                for (SExpr b : ps.subList(2, ps.size())) out.add(subst(b, in));
                return chainOf(out, new SExpr.Nil(p.line()), p.line());
            }
        }
        if (e.isForm("let") || e.isForm("let*") || e.isForm("letrec") || e.isForm("letrec*") || e.isForm("do")) {
            List<SExpr> ps = list(e);
            boolean named = e.isForm("let") && ps.size() > 1 && ps.get(1) instanceof SExpr.Sym;
            int bi = named ? 2 : 1;
            if (ps.size() > bi && (ps.get(bi) instanceof SExpr.Pair || ps.get(bi) instanceof SExpr.Nil)) {
                java.util.Set<String> bound = new java.util.HashSet<>();
                if (named) bound.add(((SExpr.Sym) ps.get(1)).name());
                for (SExpr b : list(ps.get(bi))) if (b instanceof SExpr.Pair bp && bp.car() instanceof SExpr.Sym bs) bound.add(bs.name());
                java.util.Map<String, String> in = without(m, bound);
                boolean recInits = e.isForm("letrec") || e.isForm("letrec*");
                List<SExpr> nb = new ArrayList<>();
                for (SExpr b : list(ps.get(bi))) {
                    if (!(b instanceof SExpr.Pair)) { nb.add(b); continue; }
                    List<SExpr> bl = list(b);
                    List<SExpr> r = new ArrayList<>();
                    r.add(bl.get(0));
                    if (bl.size() > 1) r.add(subst(bl.get(1), recInits ? in : m));
                    for (int k = 2; k < bl.size(); k++) r.add(subst(bl.get(k), in)); // do steps
                    nb.add(chainOf(r, new SExpr.Nil(b.line()), b.line()));
                }
                List<SExpr> out = new ArrayList<>(ps.subList(0, bi));
                out.add(chainOf(nb, new SExpr.Nil(p.line()), p.line()));
                for (SExpr x : ps.subList(bi + 1, ps.size())) out.add(subst(x, in));
                return chainOf(out, new SExpr.Nil(p.line()), p.line());
            }
        }
        return new SExpr.Pair(subst(p.car(), m), subst(p.cdr(), m), p.line());
    }

    private SExpr substQQ(SExpr e, java.util.Map<String, String> m) {
        if (e.isForm("unquote") || e.isForm("unquote-splicing")) {
            SExpr.Pair p = (SExpr.Pair) e;
            return new SExpr.Pair(p.car(), subst(p.cdr(), m), p.line());
        }
        if (e instanceof SExpr.Pair p) return new SExpr.Pair(substQQ(p.car(), m), substQQ(p.cdr(), m), p.line());
        return e;
    }

    // A define'd function starts a new Python function: no enclosing loop's tail calls apply.
    private void emitDefine(SExpr f, int ind) throws SchemeException {
        String tn = tcoName; List<String> tp = tcoParams;
        tcoName = null; tcoParams = null;
        try { emitDefine0(f, ind); } finally { tcoName = tn; tcoParams = tp; }
    }

    // Named-let body. If its last form calls the loop in tail position, the body becomes
    // while True: ... and those calls become reassignment + continue (no Python recursion).
    private void emitLoopBody(List<SExpr> body, String name, List<String> params, int ind) throws SchemeException {
        String tn = tcoName; List<String> tp = tcoParams;
        boolean loop = name != null && !body.isEmpty() && tailCalls(body.get(body.size() - 1), name);
        tcoName = loop ? name : null; tcoParams = loop ? params : null;
        try {
            if (loop) {
                indent(ind); emit("while True:\n");
                emitBody(body, ind + 1);
                indent(ind + 1); emit("return None\n");
            } else emitBody(body, ind);
        } finally { tcoName = tn; tcoParams = tp; }
    }

    private boolean tailCalls(SExpr e, String name) {
        if (!(e instanceof SExpr.Pair p)) return false;
        if (p.car() instanceof SExpr.Sym h && h.name().equals(name)) return true;
        if (e.isForm("quote") || e.isForm("quasiquote")) return false;
        List<SExpr> f = list(e);
        if (e.isForm("if"))
            return (f.size() > 2 && tailCalls(f.get(2), name)) || (f.size() > 3 && tailCalls(f.get(3), name));
        if (e.isForm("cond")) {
            for (SExpr c : f.subList(1, f.size())) {
                List<SExpr> cc = list(c);
                if (cc.size() >= 2 && !(cc.size() == 3 && cc.get(1).isSym("=>")) && tailCalls(cc.get(cc.size() - 1), name)) return true;
            }
            return false;
        }
        if (e.isForm("when") || e.isForm("unless") || e.isForm("begin"))
            return f.size() > 1 && tailCalls(f.get(f.size() - 1), name);
        if ((e.isForm("let") || e.isForm("let*") || e.isForm("letrec") || e.isForm("letrec*")) && !isNamedLetForm(e) && f.size() > 2) {
            for (SExpr b : list(f.get(1))) if (b instanceof SExpr.Pair bp && bp.car().isSym(name)) return false;
            return tailCalls(f.get(f.size() - 1), name);
        }
        return false;
    }

    // In a loop compiled to while True. Returns false to let emitBody's own tail paths
    // (when/unless/let) handle the form; they recurse into emitBody and reach this again.
    private boolean emitTailLoop(SExpr last, int ind, boolean noReturn) throws SchemeException {
        if (last instanceof SExpr.Pair p && p.car() instanceof SExpr.Sym h && h.name().equals(tcoName)) {
            List<SExpr> args = list(last).subList(1, list(last).size());
            if (args.size() != tcoParams.size()) return false;
            hoistLambdas(last, ind);
            if (!args.isEmpty()) {
                indent(ind); emit(String.join(", ", tcoParams) + " = ");
                for (int k = 0; k < args.size(); k++) { if (k > 0) emit(", "); emitExpr(args.get(k), ind); }
                emit("\n");
            }
            indent(ind); emit("continue\n");
            return true;
        }
        if (!tailCalls(last, tcoName)) return false;
        if (last.isForm("if")) {
            List<SExpr> f = list(last);
            hoistLambdas(f.get(1), ind);
            indent(ind); emit("if "); emitTest(f.get(1), ind); emit(":\n");
            emitBody(List.of(f.get(2)), ind + 1, noReturn);
            if (f.size() > 3) { indent(ind); emit("else:\n"); emitBody(List.of(f.get(3)), ind + 1, noReturn); }
            return true;
        }
        if (last.isForm("begin")) {
            List<SExpr> f = list(last);
            emitBody(f.subList(1, f.size()), ind, noReturn);
            return true;
        }
        if (last.isForm("cond")) {
            List<SExpr> cl = list(last).subList(1, list(last).size());
            for (SExpr c : cl) { List<SExpr> cc = list(c); if (cc.size() < 2 || (cc.size() == 3 && cc.get(1).isSym("=>"))) return false; }
            for (SExpr c : cl) { SExpr t = list(c).get(0); if (!t.isSym("else")) hoistLambdas(t, ind); }
            boolean first = true;
            for (SExpr c : cl) {
                List<SExpr> cc = list(c);
                indent(ind);
                if (cc.get(0).isSym("else")) emit("else:\n");
                else { emit(first ? "if " : "elif "); emitTest(cc.get(0), ind); emit(":\n"); }
                emitBody(cc.subList(1, cc.size()), ind + 1, noReturn);
                first = false;
            }
            return true;
        }
        return false;
    }

    private void emitBeginExpr(SExpr.Pair form, int ind) throws SchemeException {
        List<SExpr> items = list(form).subList(1, list(form).size());
        if (items.isEmpty()) { emit("None"); return; }
        if (items.size() == 1) { emitExpr(items.get(0), ind); return; }
        emit("(");
        for (int i = 0; i < items.size(); i++) { if (i>0) emit(", "); emitExpr(items.get(i), ind); }
        emit(")[-1]");
    }

    private void emitLetExpr(SExpr.Pair form, int ind) throws SchemeException {
        String hl = hoistedLets.get(form);
        if (hl != null) { emitHoistedLetCall(form, hl, ind); return; }
        List<SExpr> parts = list(form);
        String head = sym(parts.get(0));
        if (parts.get(1) instanceof SExpr.Sym loopSym2) {
            // named let in expression position — not easily expressible inline
            // emit None as placeholder (named let in expr pos should be hoisted to stmt)
            emit("None"); return;
        }
        List<SExpr> bindings = list(parts.get(1));
        List<SExpr> body = parts.subList(2, parts.size());

        boolean isStar = head.equals("let*") || head.equals("letrec*");

        if (isStar && bindings.size() > 1) {
            // let* in expr pos: chain lambdas so each binding sees previous
            emitLetStarExpr(bindings, body, 0, ind);
            return;
        }

        List<String> ps = new ArrayList<>();
        List<String> is = new ArrayList<>();
        for (SExpr b : bindings) {
            List<SExpr> bl = list(b);
            ps.add(snakeBind(sym(bl.get(0))));
            Transpiler sub = subTx(); sub.emitExpr(bl.size()>1 ? bl.get(1) : new SExpr.Nil(0), ind);
            is.add(sub.out.toString());
        }
        if (body.size() == 1) {
            emit("(lambda " + String.join(", ", ps) + ": ");
            emitExpr(body.get(0), ind);
            emit(")(" + String.join(", ", is) + ")");
        } else {
            emit("(lambda " + String.join(", ", ps) + ": [");
            for (int bi = 0; bi < body.size() - 1; bi++) {
                emitExpr(body.get(bi), ind); emit(", ");
            }
            emitExpr(body.get(body.size()-1), ind);
            emit("][-1])(" + String.join(", ", is) + ")");
        }
    }

    private void emitLetStarExpr(List<SExpr> bindings, List<SExpr> body, int i, int ind) throws SchemeException {
        if (i >= bindings.size()) {
            // emit body
            if (body.size() == 1) { emitExpr(body.get(0), ind); }
            else {
                emit("[");
                for (int bi = 0; bi < body.size() - 1; bi++) { emitExpr(body.get(bi), ind); emit(", "); }
                emitExpr(body.get(body.size()-1), ind);
                emit("][-1]");
            }
            return;
        }
        List<SExpr> bl = list(bindings.get(i));
        String param = snakeBind(sym(bl.get(0)));
        Transpiler sub = subTx(); sub.emitExpr(bl.size()>1 ? bl.get(1) : new SExpr.Nil(0), ind);
        emit("(lambda " + param + ": ");
        emitLetStarExpr(bindings, body, i + 1, ind);
        emit(")(" + sub.out.toString() + ")");
    }

    private void emitSetExpr(SExpr.Pair form, int ind) throws SchemeException {
        List<SExpr> p = list(form);
        emit("("); emitExpr(p.get(1), ind); emit(" := "); emitExpr(p.get(2), ind); emit(")");
    }

    private void emitApply(List<SExpr> args, int ind) throws SchemeException {
        emitExpr(args.get(0), ind); emit("(*(");
        if (args.size() == 2) emitExpr(args.get(1), ind);
        else { emit("["); emitArgs(args.subList(1, args.size()-1), ind); emit("] + list("); emitExpr(args.get(args.size()-1), ind); emit(")"); }
        emit("))");
    }

    private void emitAndOr(List<SExpr> args, int ind, String op, String empty) throws SchemeException {
        if (args.isEmpty()) { emit(empty); return; }
        if (args.size() == 1) { emitExpr(args.get(0), ind); return; }
        if (args.stream().allMatch(this::isBoolExpr)) {
            emit("(");
            for (int i = 0; i < args.size(); i++) { if (i > 0) emit(" " + op + " "); emitExpr(args.get(i), ind); }
            emit(")");
            return;
        }
        emitAndOrChain(args, 0, ind, op);
    }

    // Scheme and/or: only #f is false, and the result is an operand's value, not a bool.
    private void emitAndOrChain(List<SExpr> args, int i, int ind, String op) throws SchemeException {
        if (i == args.size() - 1) { emitExpr(args.get(i), ind); return; }
        emit("(");
        if (op.equals("and")) {
            emit("False if ("); emitExpr(args.get(i), ind); emit(") is False else ");
        } else {
            String t = "_c" + (++condN);
            emit(t + " if (" + t + " := "); emitExpr(args.get(i), ind); emit(") is not False else ");
        }
        emitAndOrChain(args, i + 1, ind, op);
        emit(")");
    }

    private void emitBinOp(List<SExpr> args, String op, int ind) throws SchemeException {
        emit("("); for (int i=0;i<args.size();i++){if(i>0)emit(op);emitExpr(args.get(i),ind);} emit(")");
    }

    // ── Arithmetic ────────────────────────────────────────────────────────────

    private String arithOp(String n, List<SExpr> args, int ind) throws SchemeException {
        if (args.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        switch (n) {
            case "+" -> { if(args.size()==1){sb.append("(+");apE(sb,args.get(0),ind);sb.append(")");} else { sb.append("("); apE(sb,args.get(0),ind); for(int i=1;i<args.size();i++){sb.append(" + ");apE(sb,args.get(i),ind);} sb.append(")"); } return sb.toString(); }
            case "-" -> { if(args.size()==1){sb.append("(-");apE(sb,args.get(0),ind);sb.append(")");} else {sb.append("(");apE(sb,args.get(0),ind);for(int i=1;i<args.size();i++){sb.append(" - ");apE(sb,args.get(i),ind);}sb.append(")");} return sb.toString(); }
            case "*" -> { sb.append("("); apE(sb,args.get(0),ind); for(int i=1;i<args.size();i++){sb.append(" * ");apE(sb,args.get(i),ind);} sb.append(")"); return sb.toString(); }
            case "/" -> { sb.append("_div("); apAll(sb, args, ind); sb.append(")"); return sb.toString(); }
            case "quotient","truncate-quotient" -> { sb.append("_quot("); apE(sb,args.get(0),ind); sb.append(", "); apE(sb,args.get(1),ind); sb.append(")"); return sb.toString(); }
            case "floor-quotient" -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" // "); apE(sb,args.get(1),ind); sb.append(")"); return sb.toString(); }
            case "remainder","truncate-remainder" -> { sb.append("_rem("); apE(sb,args.get(0),ind); sb.append(", "); apE(sb,args.get(1),ind); sb.append(")"); return sb.toString(); }
            case "modulo","floor-remainder" -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" % "); apE(sb,args.get(1),ind); sb.append(")"); return sb.toString(); }
            case "expt"   -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" ** "); apE(sb,args.get(1),ind); sb.append(")"); return sb.toString(); }
            case "abs"    -> { sb.append("abs("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "max"    -> { sb.append("max("); apAll(sb,args,ind); sb.append(")"); return sb.toString(); }
            case "min"    -> { sb.append("min("); apAll(sb,args,ind); sb.append(")"); return sb.toString(); }
            case "floor"  -> { sb.append("_math.floor("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "ceiling" -> { sb.append("_math.ceil("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "truncate" -> { sb.append("int("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "round"  -> { sb.append("round("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "sqrt"   -> { sb.append("_math.sqrt("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "sin"    -> { sb.append("_math.sin("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "cos"    -> { sb.append("_math.cos("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "tan"    -> { sb.append("_math.tan("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "asin"   -> { sb.append("_math.asin("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "acos"   -> { sb.append("_math.acos("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "atan"   -> { if(args.size()==1){sb.append("_math.atan(");apE(sb,args.get(0),ind);}else{sb.append("_math.atan2(");apE(sb,args.get(0),ind);sb.append(", ");apE(sb,args.get(1),ind);} sb.append(")"); return sb.toString(); }
            case "log"    -> { sb.append("_math.log("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "exp"    -> { sb.append("_math.exp("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "gcd"    -> { sb.append("_math.gcd("); apAll(sb,args,ind); sb.append(")"); return sb.toString(); }
            case "bitwise-and","logand","bit-and" -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" & "); apE(sb,args.get(1),ind); sb.append(")"); return sb.toString(); }
            case "bitwise-or","logior","bit-or"   -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" | "); apE(sb,args.get(1),ind); sb.append(")"); return sb.toString(); }
            case "bitwise-xor","logxor","bit-xor" -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" ^ "); apE(sb,args.get(1),ind); sb.append(")"); return sb.toString(); }
            case "bitwise-not","lognot","bit-not" -> { sb.append("(~"); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "arithmetic-shift","ash" -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" << "); apE(sb,args.get(1),ind); sb.append(" if ("); apE(sb,args.get(1),ind); sb.append(") >= 0 else "); apE(sb,args.get(0),ind); sb.append(" >> -("); apE(sb,args.get(1),ind); sb.append("))"); return sb.toString(); }
        }
        return null;
    }

    // ── Comparison / predicates ───────────────────────────────────────────────

    private String cmpOp(String n, List<SExpr> args, int ind) throws SchemeException {
        StringBuilder sb = new StringBuilder();
        switch (n) {
            case "=","equal-number?" -> { sb.append("("); for (int k = 0; k < args.size(); k++) { if (k > 0) sb.append(" == "); apE(sb,args.get(k),ind); } sb.append(")"); return sb.toString(); }
            case "<"  -> { return chain(args, " < ",  ind); }
            case ">"  -> { return chain(args, " > ",  ind); }
            case "<=" -> { return chain(args, " <= ", ind); }
            case ">=" -> { return chain(args, " >= ", ind); }
            case "equal?" -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" == "); apE(sb,args.get(1),ind); sb.append(")"); return sb.toString(); }
            case "eqv?" -> { sb.append("_eqv("); apE(sb,args.get(0),ind); sb.append(", "); apE(sb,args.get(1),ind); sb.append(")"); return sb.toString(); }
            case "eq?" -> { sb.append("_eqv("); apE(sb,args.get(0),ind); sb.append(", "); apE(sb,args.get(1),ind); sb.append(")"); return sb.toString(); }
            case "zero?"    -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" == 0)"); return sb.toString(); }
            case "positive?"-> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" > 0)"); return sb.toString(); }
            case "negative?"-> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" < 0)"); return sb.toString(); }
            case "even?"    -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" % 2 == 0)"); return sb.toString(); }
            case "odd?"     -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(" % 2 != 0)"); return sb.toString(); }
            case "null?","nil?" -> { sb.append("is_null("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "pair?"    -> { sb.append("is_pair("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "list?"    -> { sb.append("is_list("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "number?"  -> { sb.append("isinstance("); apE(sb,args.get(0),ind); sb.append(", (int, float))"); return sb.toString(); }
            case "string?"  -> { sb.append("string_p("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "boolean?" -> { sb.append("isinstance("); apE(sb,args.get(0),ind); sb.append(", bool)"); return sb.toString(); }
            case "procedure?","callable?" -> { sb.append("callable("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "integer?" -> { sb.append("isinstance("); apE(sb,args.get(0),ind); sb.append(", int)"); return sb.toString(); }
            case "char?"    -> { sb.append("char_p("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "vector?"  -> { sb.append("isinstance("); apE(sb,args.get(0),ind); sb.append(", list)"); return sb.toString(); }
        }
        return null;
    }

    private String chain(List<SExpr> args, String op, int ind) throws SchemeException {
        StringBuilder sb = new StringBuilder("("); apE(sb,args.get(0),ind);
        for (int i=1;i<args.size();i++){sb.append(op);apE(sb,args.get(i),ind);}
        sb.append(")"); return sb.toString();
    }

    // ── List ops ──────────────────────────────────────────────────────────────

    private String listOp(String n, List<SExpr> args, int ind) throws SchemeException {
        StringBuilder sb = new StringBuilder();
        switch (n) {
            case "car","first"   -> { sb.append("car("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "cdr","rest"    -> { sb.append("cdr("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "cadr","second" -> {
                // (second) with nothing is Processing's clock, (second xs) the list item
                if (args.isEmpty()) return "second()";
                sb.append("cadr("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "caddr","third" -> { sb.append("caddr("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "cadddr","fourth" -> { sb.append("cadddr("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "cddr"   -> { sb.append("cddr("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "list"   -> { sb.append("["); apAll(sb,args,ind); sb.append("]"); return sb.toString(); }
            case "list-ref" -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(")["); apE(sb,args.get(1),ind); sb.append("]"); return sb.toString(); }
            case "list-tail" -> { sb.append("("); apE(sb,args.get(0),ind); sb.append(")["); apE(sb,args.get(1),ind); sb.append(":]"); return sb.toString(); }
            case "length" -> { sb.append("len("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "append" -> {
                if (args.isEmpty()) return "[]";
                sb.append("("); apE(sb,args.get(0),ind);
                for (int i=1;i<args.size();i++){sb.append(" + ");apE(sb,args.get(i),ind);}
                sb.append(")"); return sb.toString();
            }
            case "reverse" -> { sb.append("list(reversed("); apE(sb,args.get(0),ind); sb.append("))"); return sb.toString(); }
            case "list-copy" -> { sb.append("list("); apE(sb,args.get(0),ind); sb.append(")"); return sb.toString(); }
            case "assoc","assq","assv" -> { sb.append("next((_p for _p in "); apE(sb,args.get(1),ind); sb.append(" if _p[0] == "); apE(sb,args.get(0),ind); sb.append("), False)"); return sb.toString(); }
            case "member" -> { sb.append("_member("); apE(sb,args.get(0),ind); sb.append(", "); apE(sb,args.get(1),ind); if (args.size() > 2) { sb.append(", "); apE(sb,args.get(2),ind); } sb.append(")"); return sb.toString(); }
            case "memq","memv" -> { sb.append("_member("); apE(sb,args.get(0),ind); sb.append(", "); apE(sb,args.get(1),ind); sb.append(", _eqv)"); return sb.toString(); }
            case "sort","list-sort" -> { sb.append("list_sort("); apAll(sb, args, ind); sb.append(")"); return sb.toString(); }
        }
        return null;
    }

    // ── Quote / quasiquote ────────────────────────────────────────────────────

        private static boolean isImproper(SExpr e) {
        while (e instanceof SExpr.Pair p) e = p.cdr();
        return !(e instanceof SExpr.Nil);
    }

    /** (a b . c) becomes ("a", ("b", "c")), the same shape cons builds at runtime. */
    private void emitQuotedImproper(SExpr.Pair p) throws SchemeException {
        emit("_Pair(");
        emitQuote(p.car());
        emit(", ");
        if (p.cdr() instanceof SExpr.Pair next) emitQuotedImproper(next);
        else emitQuote(p.cdr());
        emit(")");
    }

    private void emitQuote(SExpr d) throws SchemeException {
        if (d instanceof SExpr.Pair && isImproper(d)) { emitQuotedImproper((SExpr.Pair) d); return; }
        if (d instanceof SExpr.Nil)     emit("[]");
        else if (d instanceof SExpr.Bool b)  emit(b.value() ? "True" : "False");
        else if (d instanceof SExpr.Num n)   emit(n.raw());
        else if (d instanceof SExpr.Str s)   emitStr(s.value());
        else if (d instanceof SExpr.Sym s)   { emit("_Sym("); emitStr(s.name()); emit(")"); }
        else if (d instanceof SExpr.Char c)  emit("_Char('" + esc(c.toJavaChar()) + "')");
        else if (d instanceof SExpr.Vec v)   { emit("["); for(int i=0;i<v.elements().size();i++){if(i>0)emit(", ");emitQuote(v.elements().get(i));}emit("]"); }
        else if (d instanceof SExpr.Pair p)  { emit("["); List<SExpr> items=p.toList(); for(int i=0;i<items.size();i++){if(i>0)emit(", ");emitQuote(items.get(i));}emit("]"); }
    }

    private void emitQQ(SExpr d, int ind) throws SchemeException {
        if (d.isForm("unquote")) { emitExpr(nth(d,1), ind); return; }
        if (d instanceof SExpr.Pair p) {
            List<SExpr> items = p.toList();
            boolean hasSplice = items.stream().anyMatch(e -> e.isForm("unquote-splicing"));
            if (hasSplice) {
                emit("(");
                for (SExpr item : items) {
                    if (item.isForm("unquote-splicing")) { emit("list("); emitExpr(nth(item,1), ind); emit(") + "); }
                    else { emit("["); emitQQ(item, ind); emit("] + "); }
                }
                emit("[])");
            } else {
                emit("["); for(int i=0;i<items.size();i++){if(i>0)emit(", ");emitQQ(items.get(i),ind);} emit("]");
            }
            return;
        }
        emitQuote(d);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private void emitArgs(List<SExpr> args, int ind) throws SchemeException {
        for (int i=0;i<args.size();i++){if(i>0)emit(", ");emitExpr(args.get(i),ind);}
    }

    private void emitStr(String s) {
        emit("\"");
        for (char c : s.toCharArray()) {
            if (c=='"') emit("\\\""); else if (c=='\\') emit("\\\\");
            else if (c=='\n') emit("\\n"); else if (c=='\t') emit("\\t");
            else emit(String.valueOf(c));
        }
        emit("\"");
    }

    private String esc(char c) {
        return switch (c) {
            case '\'' -> "\\'"; case '\\' -> "\\\\";
            case '\n' -> "\\n"; case '\t' -> "\\t"; default -> String.valueOf(c);
        };
    }

    private void emit(String s)    { out.append(s); }
    private void indent(int n)     { out.append("    ".repeat(n)); }

    private void marker(int scmLine, int ind) {
        if (scmLine > 0 && scmLine != lastScmLine) {
            out.append("    ".repeat(ind)).append("# scm:").append(scmLine).append("\n");
            lastScmLine = scmLine;
        }
    }

    private Transpiler subTx() {
        Transpiler t = new Transpiler();
        t.inFunction = this.inFunction;
        t.globalVars.addAll(this.globalVars);
        t.localVars.addAll(this.localVars);
        return t;
    }

    private void apE(StringBuilder sb, SExpr e, int ind) throws SchemeException {
        Transpiler sub = subTx();
        // The sub-transpiler shares hoisting state and name counters with this one.
        sub.hoisted = hoisted; sub.hoistedLets = hoistedLets; sub.tailLets = tailLets;
        sub.lamN = lamN; sub.condN = condN; sub.letN = letN;
        sub.emitExpr(e, ind);
        lamN = sub.lamN; condN = sub.condN; letN = sub.letN;
        sb.append(sub.out);
    }

    private void apAll(StringBuilder sb, List<SExpr> args, int ind) throws SchemeException {
        for (int i=0;i<args.size();i++){if(i>0)sb.append(", ");apE(sb,args.get(i),ind);}
    }

    private boolean containsNamedLet(SExpr e) {
        if (e.isForm("let") && e instanceof SExpr.Pair p) {
            List<SExpr> parts = p.toList();
            return parts.size() > 1 && parts.get(1) instanceof SExpr.Sym;
        }
        if (e instanceof SExpr.Pair p) {
            for (SExpr child : p.toList()) if (containsNamedLet(child)) return true;
        }
        return false;
    }

    

    private boolean isSimple(SExpr e) {
        if (!(e instanceof SExpr.Pair)) return true;
        String h = ((SExpr.Pair)e).headSym();
        return h == null || !Set.of("define","set!","begin","if","cond","when","unless","let","let*","letrec","do","for-each","with-matrix").contains(h);
    }

    /** Collect all set! target names in a list of forms (recursive). */
    private Set<String> findSetTargets(List<SExpr> forms) {
        Set<String> targets = new LinkedHashSet<>();
        for (SExpr f : forms) collectSetTargets(f, targets);
        return targets;
    }

    private void collectSetTargets(SExpr expr, Set<String> targets) {
        if (!(expr instanceof SExpr.Pair p)) return;
        if (p.car().isSym("set!")) {
            List<SExpr> l = p.toList();
            if (l.size() >= 2 && l.get(1) instanceof SExpr.Sym s) targets.add(snake(s.name()));
        }
        // Recurse into all children
        SExpr cur = p;
        while (cur instanceof SExpr.Pair pp) { collectSetTargets(pp.car(), targets); cur = pp.cdr(); }
    }

    /** Convert camelCase to kebab-case: mouseX -> mouse-x, noFill -> no-fill */
    static String camelToKebab(String name) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isUpperCase(c) && i > 0) {
                sb.append('-');
                sb.append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static final java.util.Set<String> PY_RESERVED = java.util.Set.of(
        "False","None","True","and","as","assert","async","await",
        "break","class","continue","def","del","elif","else","except",
        "finally","for","from","global","if","import","in","is",
        "lambda","nonlocal","not","or","pass","raise","return",
        "try","while","with","yield"
    );

    static String snake(String name) {
        if (name.matches("[A-Z][A-Z0-9_]*")) return name; // all-caps constant like P3D or KEY_A: keep as written
        if (name == null) return "_";
        // Normalize camelCase to kebab-case first (mouseX -> mouse-x)
        // Only if the name contains uppercase letters (is camelCase)
        if (name.chars().anyMatch(Character::isUpperCase)) {
            name = camelToKebab(name);
        }
        return switch (name) {
            case "display" -> "_display"; case "length" -> "len";
            case "+" -> "_add"; case "-" -> "_sub"; case "*" -> "_mul";
            case "/" -> "_div"; case "%" -> "_mod";
            case "<" -> "_lt"; case ">" -> "_gt"; case "<=" -> "_le"; case ">=" -> "_ge";
            case "=" -> "_eq"; case "!=" -> "_ne";
            default -> {
                String s = name.replace("->", "_to_").replace('-', '_');
                s = s.replace("<", "_lt_").replace(">", "_gt_").replace("=", "_eq_");
                s = s.replace("!", "").replace("*", "_s_").replace("+", "_plus_");
                // Clean up multiple/trailing underscores
                while (s.contains("__")) s = s.replace("__", "_");
                if (s.endsWith("_")) s = s.substring(0, s.length()-1);
                if (s.startsWith("_") && s.length() > 1) s = s.substring(1);
                if (s.endsWith("?")) s = s.substring(0, s.length()-1) + "_p";
                if (s.startsWith("#")) s = s.substring(1);
                // Mangle Python builtins and reserved words
                switch (s) {
                    case "False","None","True","and","as","assert","async","await",
                         "break","class","continue","def","del","elif","else","except",
                         "finally","for","from","global","if","import","in","is",
                         "lambda","nonlocal","not","or","pass","raise","return",
                         "try","while","with","yield" -> s = "_" + s;
                    // never add more here - builtin mangling is in the yield block below
                    default -> {}
                }
                if (PY_BUILTINS.contains(s)) s = "_" + s;
                yield s;
            }
        };
    }

    private static final java.util.Set<String> PY_BUILTINS = java.util.Set.of(
        "abs","all","any","ascii","bin","bool","breakpoint","bytearray","bytes",
        "callable","chr","classmethod","compile","complex","copyright","credits",
        "delattr","dict","dir","divmod","enumerate","eval","exec","exit","filter",
        "float","format","frozenset","getattr","globals","hasattr","hash","help",
        "hex","id","input","int","isinstance","issubclass","iter","len","license",
        "list","locals","map","max","memoryview","min","next","object","oct","open",
        "ord","pow","print","property","quit","range","repr","reversed","round",
        "set","setattr","slice","sorted","staticmethod","str","sum","super","tuple",
        "type","vars","zip"
    );

    static final java.util.Set<String> FILTER_MODES = java.util.Set.of(
        "THRESHOLD", "GRAY", "OPAQUE", "INVERT", "POSTERIZE", "BLUR", "ERODE", "DILATE");

    /** True when a filter argument is one of Processing's filter modes (so the call is Processing's filter). */
    static boolean isFilterMode(Object o) {
        if (o == null) return false;
        if (FILTER_MODES.contains(String.valueOf(o).trim())) return true;
        for (String n : new String[] {"name", "getName", "text", "value"}) {
            try {
                Object v = o.getClass().getMethod(n).invoke(o);
                if (v != null && FILTER_MODES.contains(v.toString().trim())) return true;
            } catch (Exception ignored) {}
        }
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (f.getType() != String.class) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    if (v != null && FILTER_MODES.contains(v.toString().trim())) return true;
                } catch (Exception ignored) {}
            }
        }
        return false;
    }

    /** snake() for binding positions — also mangles Python builtins */
    static String snakeBind(String name) {
        String s = snake(name);
        if (PY_BUILTINS.contains(s)) s = "_" + s;
        return s;
    }

    static String pascal(String name) {
        name = name.replace("<","").replace(">","");
        StringBuilder sb = new StringBuilder();
        for (String p : name.split("[-_]")) if (!p.isEmpty()) sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        return sb.toString();
    }

    private List<SExpr> list(SExpr e) {
        if (e instanceof SExpr.Pair p) return p.toList();
        if (e instanceof SExpr.Nil) return List.of();
        return List.of(e);
    }

    private SExpr nth(SExpr e, int n) throws SchemeException {
        List<SExpr> l = list(e);
        if (n >= l.size()) throw new SchemeException("expected element " + n, e.line());
        return l.get(n);
    }

    private String sym(SExpr e) throws SchemeException {
        if (e instanceof SExpr.Sym s) return s.name();
        throw new SchemeException("expected symbol", e.line());
    }

    private String pyStrList(List<String> items) {
        return "['" + String.join("', '", items) + "']";
    }
}

