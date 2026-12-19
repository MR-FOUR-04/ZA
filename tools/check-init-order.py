#!/usr/bin/env python3
"""CI gate: Kotlin initialization-order race detector (Verse defect class 1).

DETECTION RULE: For every class/object body in a .kt file (nested classes
and companion objects included):
  1. Collect depth-1 properties that have initializers (or lateinit), in
     textual order, and depth-1 init blocks. Each property's FULL
     initializer span is used: from its declaration line until the next
     depth-1 member declaration, never ending before parentheses, brackets
     and braces balance and chain/operator continuations run out.
  2. Compute the set of lines REACHABLE during construction: init-block
     bodies, closed transitively over class functions called from reachable
     code and over custom getter bodies of properties read by reachable
     code (a bare, this., this?. or this@Label. read invokes the getter, so
     the getter's own reads — including reads of further getters and
     functions — count transitively), plus eager-flow property initializers
     (collect/collectLatest/onEach/launch/launchIO/launchUI/launchIn/
     async/produce anywhere in the span, or stateIn/shareIn whose own
     arguments carry SharingStarted.Eagerly) whose lambdas can run during
     construction.
  3. FLAG a property P if P is declared AFTER the first init block and P's
     name is referenced in reachable code. FLAG a property P declared at
     or after an eager initializer whose transitive closure references P
     (covers eager races in classes with no init block). FLAG a property
     initializer whose span references a property declared later in the
     same class, directly or through a custom getter the span invokes —
     including the reader itself when the invoked getter reads it back
     before its initializer has finished (self-cycle).
A flag means: construction-launched code can read P before its initializer
runs (null for reference types, zero/false for primitives, NPE or
UninitializedPropertyAccessException at runtime depending on device thread
timing) — the v1142 first-launch crash class.

All structural analysis runs on a sanitized copy of the source produced by
a mini-lexer: string/char/raw-string literals and line/block comments are
blanked out (newlines preserved, so line numbers stay exact) before any
brace/paren counting or name matching. A "{" inside a string or comment
therefore cannot corrupt depth tracking, and a property name appearing as
plain string text does not count as a reference. String-template code is
preserved: "${laterProp}" and "$laterProp" still count as references.

Usage:
  python3 tools/check-init-order.py [SOURCE_DIR ...] [--allowlist FILE]

SOURCE_DIR defaults to app/src/main/java. Each argument may be a directory
(scanned recursively for *.kt), a glob pattern, or a single .kt file.

Allowlist (default: tools/init-order-allowlist.txt next to this script):
one critic-cleared site per line:

  relative/path/File.kt:422 propertyName  # one-line justification

Matching is by path suffix + property name (the line number is recorded for
reviewers and reported when it drifts). Suppressed flags are printed, never
hidden. Exit 1 if any non-allowlisted flag remains, 0 otherwise.

Known limits: name-based reachability (no type resolution); references are
matched as bare names, this.name, this?.name or this@Label.name, so
other.name member accesses, named arguments and declaration positions do
not count as reads. this@Label labels are not resolved against enclosing
classes, so an inner class reading an outer class's property via
this@Outer.name may false-flag against a same-named inner property.
In initializer spans, reads inside nested function bodies (callbacks,
overrides, and local functions defined and called within the span
itself) and inside stored lambdas are treated as deferred; reads in
immediately executing blocks count — eager flows, scope functions, control
blocks, object creation, and lambdas passed to the stdlib's inline
collection operations (map, filter, flatMap, fold, reduce, any, all,
count, forEach, groupBy, sumOf, minBy/maxBy and kin), which run during
the call. Matching is receiver-blind: the same operation names on lazy
Sequence/Flow receivers (sequenceOf(1).map{...}, flowOf(1).filter{...},
chunked/zip/sortedBy/takeWhile/distinctBy/windowed on a Sequence, a
stored onEach) are treated as executing during the call even though they
run only when the sequence/flow is collected later — a stored Sequence
collected in init after the victim property has initialized still flags.
Restructure (collect after the victim is initialized, or move the victim
above the reader) or allowlist the site with critic clearance. The same
receiver-blind conservatism covers the immediately executing helpers
runBlocking, runCatching, synchronized, getOrPut, ifEmpty, ifBlank,
onSuccess, onFailure, recover, groupingBy, produce, async and use: a
Sequence.ifEmpty (lazy) and a stored Grouping from groupingBy with no
terminal operation may false-flag, as may a same-named deferred API on
another receiver. stateIn/shareIn count as eager roots only when their
own arguments carry SharingStarted.Eagerly; Lazily/WhileSubscribed forms
are not eager roots (their upstream transforms may still flag under the
receiver-blind rule above). Eager-keyword detection is span-wide: a
collect/launch (or kin) keyword inside a stored lambda or a
nested/local function body still makes the whole span an eager root,
even though reads inside that lambda/body are otherwise treated as
deferred — so such a span may false-flag. A plain (non-eager)
initializer that calls a function reading a later property is caught
only when the reference is
direct in the span — except a fun-mediated self-cycle, where the called
class function's transitive closure reads the reader itself before its
initializer has finished, which is flagged (a local function defined
and called within the span is not followed here; its reads are treated
as deferred as above); reflection/delegate edge cases are out of scope. Custom getter bodies are closure targets on read
(expression and block bodies, on the property line — including same-line
initializer-plus-getter forms whose initializer is a string/char literal,
ends in !!, or spans continuation lines with the accessor on a
continuation line — or following it); a same-line getter's body is not
itself an initializer read and counts only when the property is read
during construction. Custom setter bodies are not closure targets (a
write counts as a read of the written property itself only), and getter
bodies are included wholesale like function bodies, so a read inside a
lambda a getter merely returns still counts. A `by lazy` delegate forced
during construction (the lazy property read from init/eager code) is not
followed — its block is treated as deferred. Property declarations whose
annotations nest parentheses two or more levels deep (e.g.
@Foo(Bar(Baz(1)))) are not recognized.
"""
import glob
import os
import re
import sys

ANNOT = r'@[\w:.]+(?:\s*\((?:[^()]|\([^()]*\))*\))?'
PROP = re.compile(
    r'^\s*(?:(?:' + ANNOT + r'|private|internal|protected|public|lateinit|final|open|abstract|override)\s+)*'
    r'(?:val|var)\s+(?:`([^`]+)`|(\w+))'
)
INIT = re.compile(r'^\s*init\s*\{')
FUN = re.compile(
    r'^\s*(?:(?:' + ANNOT + r'|private|internal|protected|public|override|suspend|inline|operator|infix'
    r'|tailrec|abstract|open|final|external|actual|expect)\s+)*fun\s+(?:<[^>]+>\s*)?(?:[\w.]+\.)?'
    r'(?:`([^`]+)`|(\w+))\s*\('
)
CLASS = re.compile(
    r'^\s*(?:' + ANNOT + r'\s*)*'
    r'(?:private |internal |protected |public |abstract |open |sealed |data |value |inner |enum |annotation |expect |actual )*'
    r'(?:class|object)\s+(?:\w+|`[^`]+`)'
)
COMPANION = re.compile(r'^\s*(?:private |internal |protected |public )?companion\s+object\b')
MEMBER_EXTRA = re.compile(r'^\s*(?:companion\s+object\b|constructor\s*\(|typealias\b|get\s*\(|set\s*\()')
GETTER_BODY = re.compile(
    r'^\s*(?:(?:' + ANNOT + r'|private|internal|protected|public|override|abstract|open|final)\s+)*'
    r'get\s*\(\s*\)\s*(?::[^{=]+)?\s*(?:=|\{)'
)
ACCESSOR_LINE = re.compile(
    r'^\s*(?:(?:' + ANNOT + r'|private|internal|protected|public|override|abstract|open|final)\s+)*'
    r'(?:get|set)\s*\('
)
SAME_LINE_GETTER = re.compile(r'(?<![\w.])get\s*\(\s*\)\s*(?::[^{=]+)?\s*(?:=|\{)')
EAGER = re.compile(r'\b(collect|collectLatest|onEach|launch|launchIO|launchUI|launchIn|async|produce)\b')
SHARE_IN = re.compile(r'\bshareIn\b')
STATE_IN = re.compile(r'\bstateIn\b')
EAGERLY = re.compile(r'\bEagerly\b')
CONT_END = re.compile(
    r'(?:=|\.|\?\.|\?:|\+|-|\*|/|%|&&|\|\||==|!=|<=|>=|<|>|,|\(|\[|->|\belse|\bby|\bas|\bis|\bin)$'
)
CONT_NEXT = re.compile(r'^\s*(?:\.|\?\.|\?:|=|else\b|catch\b|finally\b)')
TEMPLATE_NAME = re.compile(r'\$([A-Za-z_]\w*)')
FUN_DECL_IN_SPAN = re.compile(r'\bfun\s*(?:<[^>]+>\s*)?(?:[\w.]+\.)?(?:\w+\s*)?\(')
# Brace blocks whose lambdas execute while the enclosing initializer
# evaluates: eager flows, scope functions, control blocks, object creation,
# and the Kotlin stdlib's inline collection operations (Iterable/Collection/
# Array/Map extensions whose lambda arguments run during the call, unlike
# stored lambdas). Matching is receiver-blind: the same names on lazy
# Sequence/Flow receivers (map/filter/chunked/zip/sortedBy/takeWhile/
# distinctBy/windowed, a stored onEach, Sequence.ifEmpty, a stored
# Grouping from groupingBy) also match and may false-flag — see the
# docstring's known limits.
IMMEDIATE_KW = re.compile(
    r'\b(stateIn|collect|collectLatest|onEach|onEachIndexed|launch|launchIO|launchUI|launchIn|async|produce|run|let|apply|also|with'
    r'|runBlocking|runCatching|synchronized|getOrPut|ifEmpty|ifBlank|onSuccess|onFailure|recover|groupingBy|use'
    r'|buildList|buildString|buildMap|buildSet|repeat|when|if|else|try|catch|finally|while|for'
    r'|do|object|class|init'
    r'|map|mapIndexed|mapNotNull|mapTo|mapIndexedTo|mapNotNullTo|mapKeys|mapValues|mapKeysTo|mapValuesTo'
    r'|filter|filterNot|filterNotNull|filterIsInstance|filterIndexed|filterTo|filterNotTo|filterNotNullTo'
    r'|filterIsInstanceTo|filterIndexedTo|filterKeys|filterValues'
    r'|flatMap|flatMapIndexed|flatMapTo|flatMapIndexedTo'
    r'|fold|foldIndexed|foldRight|foldRightIndexed|reduce|reduceIndexed|reduceRight|reduceRightIndexed'
    r'|reduceOrNull|reduceIndexedOrNull|reduceRightOrNull|reduceRightIndexedOrNull'
    r'|any|all|none|count|forEach|forEachIndexed|groupBy|groupByTo'
    r'|sumOf|sumBy|sumByDouble|minBy|maxBy|minByOrNull|maxByOrNull|minWith|maxWith|minWithOrNull|maxWithOrNull'
    r'|minOf|maxOf|minOfOrNull|maxOfOrNull|minOfWith|maxOfWith'
    r'|first|firstOrNull|last|lastOrNull|single|singleOrNull|find|findLast|indexOfFirst|indexOfLast'
    r'|partition|associate|associateBy|associateWith|associateTo|associateByTo|associateWithTo'
    r'|zip|zipWithNext|takeWhile|dropWhile|takeIf|takeUnless|chunked|windowed'
    r'|sortedBy|sortedByDescending|sortedWith|distinctBy|joinToString|joinTo'
    r'|elementAtOrElse|getOrElse)\b'
)


def sanitize(text):
    """Blank literals/comments, preserve template code and every newline.

    Returns (text, literal_spans): text with the same number of lines as
    the input, so 1-based line numbers computed on the result match the
    original file, plus the (start, end) output-coordinate spans of the
    string/char/raw-string literals that were blanked (so a sanitized-blank
    initializer can still be recognized as a literal expression).
    """
    out = []
    out_len = 0
    literal_spans = []

    def emit(s):
        nonlocal out_len
        out.append(s)
        out_len += len(s)

    i = 0
    n = len(text)
    # Stack frames: ('code',) ('blockcomment', depth)
    # ('string', literal_start) ('rawstring', literal_start)
    # ('char', literal_start) ('template', brace_depth)
    stack = [('code',)]
    while i < n:
        frame = stack[-1]
        kind = frame[0]
        c = text[i]
        if kind in ('code', 'template'):
            if c == '/' and i + 1 < n and text[i + 1] == '/':
                while i < n and text[i] != '\n':
                    emit(' ')
                    i += 1
                continue
            if c == '/' and i + 1 < n and text[i + 1] == '*':
                stack.append(('blockcomment', 1))
                emit('  ')
                i += 2
                continue
            if c == '"':
                if text.startswith('"""', i):
                    stack.append(('rawstring', out_len))
                    emit('   ')
                    i += 3
                else:
                    stack.append(('string', out_len))
                    emit(' ')
                    i += 1
                continue
            if c == "'":
                stack.append(('char', out_len))
                emit(' ')
                i += 1
                continue
            if kind == 'template' and c == '{':
                stack[-1] = ('template', frame[1] + 1)
                emit(c)
                i += 1
                continue
            if kind == 'template' and c == '}':
                if frame[1] == 1:
                    stack.pop()
                    emit(' ')
                else:
                    stack[-1] = ('template', frame[1] - 1)
                    emit(c)
                i += 1
                continue
            emit(c)
            i += 1
            continue
        if kind == 'blockcomment':
            if c == '/' and i + 1 < n and text[i + 1] == '*':
                stack[-1] = ('blockcomment', frame[1] + 1)
                emit('  ')
                i += 2
                continue
            if c == '*' and i + 1 < n and text[i + 1] == '/':
                if frame[1] == 1:
                    stack.pop()
                else:
                    stack[-1] = ('blockcomment', frame[1] - 1)
                emit('  ')
                i += 2
                continue
            emit('\n' if c == '\n' else ' ')
            i += 1
            continue
        if kind in ('string', 'rawstring'):
            if kind == 'string' and c == '\\':
                emit('  ' if i + 1 < n else ' ')
                i += 2
                continue
            if kind == 'string' and c == '"':
                stack.pop()
                emit(' ')
                literal_spans.append((frame[1], out_len))
                i += 1
                continue
            if kind == 'string' and c == '\n':
                # Unterminated string literal: recover at the newline.
                stack.pop()
                literal_spans.append((frame[1], out_len))
                emit('\n')
                i += 1
                continue
            if kind == 'rawstring' and text.startswith('"""', i):
                stack.pop()
                emit('   ')
                literal_spans.append((frame[1], out_len))
                i += 3
                continue
            if c == '$':
                if i + 1 < n and text[i + 1] == '{':
                    stack.append(('template', 1))
                    emit('  ')
                    i += 2
                    continue
                m = TEMPLATE_NAME.match(text, i)
                if m:
                    emit(' ' + m.group(1) + ' ')
                    i = m.end()
                    continue
                emit(' ')
                i += 1
                continue
            emit('\n' if c == '\n' else ' ')
            i += 1
            continue
        # char literal
        if c == '\\':
            emit('  ' if i + 1 < n else ' ')
            i += 2
            continue
        if c == "'":
            stack.pop()
            emit(' ')
            literal_spans.append((frame[1], out_len))
            i += 1
            continue
        if c == '\n':
            stack.pop()
            literal_spans.append((frame[1], out_len))
            emit('\n')
            i += 1
            continue
        emit(' ')
        i += 1
    # Literals left open at EOF still count as literal spans.
    for frame in stack[1:]:
        if frame[0] in ('string', 'rawstring', 'char'):
            literal_spans.append((frame[1], out_len))
    return ''.join(out), literal_spans


def literal_lines(text, literal_spans):
    """Literal spans as {line_index: [(col_start, col_end), ...]}."""
    starts = [0]
    for idx, ch in enumerate(text):
        if ch == '\n':
            starts.append(idx + 1)
    per_line = {}
    for a, b in literal_spans:
        line = 0
        while line + 1 < len(starts) and starts[line + 1] <= a:
            line += 1
        while line < len(starts):
            ls = starts[line]
            le = starts[line + 1] - 1 if line + 1 < len(starts) else len(text)
            seg_a, seg_b = max(a, ls), min(b, le)
            if seg_a < seg_b:
                per_line.setdefault(line, []).append((seg_a - ls, seg_b - ls))
            if b <= le:
                break
            line += 1
    return per_line


def is_member_start(line):
    return bool(
        PROP.match(line) or FUN.match(line) or INIT.match(line)
        or CLASS.match(line) or MEMBER_EXTRA.match(line)
    )


def find_open_brace(lines, i):
    """First '{' at paren depth 0 at/after line i, or None for bodiless decls."""
    pd = 0
    j = i
    while j < len(lines):
        pd += lines[j].count('(') - lines[j].count(')')
        if pd <= 0 and '{' in lines[j]:
            return j
        if j > i and pd <= 0 and (
            is_member_start(lines[j]) or COMPANION.match(lines[j])
            or lines[j].lstrip().startswith('}')
        ):
            return None
        j += 1
    return None


def decl_header_end(code, d2, body_end):
    """Last line of a bodiless class declaration header starting at d2."""
    paren = 0
    j = d2
    while j <= body_end:
        paren += code[j].count('(') - code[j].count(')')
        if j > d2 and paren <= 0 and (
            is_member_start(code[j]) or COMPANION.match(code[j])
            or code[j].lstrip().startswith('}')
        ):
            return j - 1
        j += 1
    return body_end


def nested_ranges(code, bodies, s, e):
    """Line ranges of nested declarations inside body (s, e).

    Covers bodiless nested classes too: their primary-constructor lines sit
    at the outer body's brace depth and must not be collected as outer
    properties.
    """
    body_by_decl = {d: c for d, o, c in bodies}
    ranges = []
    for d2 in range(s + 1, e + 1):
        if not (CLASS.match(code[d2]) or COMPANION.match(code[d2])):
            continue
        if d2 in body_by_decl:
            ranges.append((d2, body_by_decl[d2]))
        else:
            ranges.append((d2, decl_header_end(code, d2, e)))
    return ranges


def ref_pattern(name):
    # A bare name, this.name, this?.name or this@Label.name reads the
    # property; other.name / other?.name does not.
    return re.compile(
        r'(?:this(?:@(?:\w+|`[^`]+`))?(?:\.|\?\.)|(?<![\w.]))' + re.escape(name) + r'\b'
    )


def ref_counts(text, m):
    """False for declaration-position and named-argument occurrences."""
    line_start = text.rfind('\n', 0, m.start()) + 1
    prefix = text[line_start:m.start()]
    if re.search(r'\b(?:val|var)\s+$', prefix):
        return False
    after = text[m.end():m.end() + 24].lstrip()
    if after.startswith(':'):
        return False
    if after.startswith('=') and not after.startswith('=='):
        depth = text.count('(', 0, m.start()) - text.count(')', 0, m.start())
        if depth > 0:
            return False
    return True


def find_ref(name, text):
    for m in ref_pattern(name).finditer(text):
        if ref_counts(text, m):
            return m
    return None


def find_bodies(lines):
    """All class/object/companion bodies as (decl_line, open_line, close_line)."""
    bodies = []
    for i, line in enumerate(lines):
        if not (CLASS.match(line) or COMPANION.match(line)):
            continue
        opened = find_open_brace(lines, i)
        if opened is None:
            continue
        depth = 0
        k = opened
        while k < len(lines):
            depth += lines[k].count('{') - lines[k].count('}')
            if k > opened and depth <= 0:
                break
            k += 1
        bodies.append((i, opened, min(k, len(lines) - 1)))
    return sorted(set(bodies))


def has_initializer(code, k, m, body_end):
    """True if the property at line k (PROP match m) runs code at construction."""
    line = code[k]
    if re.search(r'\blateinit\b', line[:m.end()]):
        return True
    rest = line[m.end():]
    eq = None
    for idx, ch in enumerate(rest):
        if ch != '=':
            continue
        nxt = rest[idx + 1] if idx + 1 < len(rest) else ''
        prv = rest[idx - 1] if idx > 0 else ''
        if nxt == '=' or prv in '=!<>':
            continue
        eq = idx
        break
    getm = re.search(r'\bget\s*\(', rest)
    if eq is not None:
        # An '=' belonging to a same-line getter is not an initializer.
        return getm is None or eq < getm.start()
    nxt = k + 1
    while nxt <= body_end and code[nxt].strip() == '':
        nxt += 1
    if nxt <= body_end:
        stripped = code[nxt].lstrip()
        if stripped.startswith('=') and not stripped.startswith('=='):
            return True
    return False


def find_getter_accessor(code, k, m, body_end, lit_lines):
    """(start_line, start_col, end_line) of a custom getter whose accessor
    sits inside property k's initializer span, or None.

    Matches `val doubled: Int get() = laterProp * 2`, block-body forms,
    and initializer-plus-getter forms (`var g: Int = 5 get() = field + x`).
    The accessor is searched across the whole initializer span at nesting
    depth 0, so it may sit on a continuation line of a multiline
    initializer. A `get()` that starts or continues the initializer
    expression is an ordinary function call (`val x = get()`,
    `val x = 5 + get()`, `val x = (get())`, `val x = run { get() }`),
    not an accessor: only a `get()` following a complete initializer
    expression at depth 0 registers as a getter. Completeness is judged
    with blanked string/char literals restored as placeholder operands,
    so a literal initializer (`var g: String = "x" get() = h`,
    `"x" + "y"`) counts as complete, and a trailing `!!` is a complete
    postfix (only a lone trailing `!`/operator rejects).
    """
    span_end = initializer_span(code, k, body_end)
    joined = '\n'.join(code[k:span_end + 1])
    starts = []
    pos = 0
    for ln in range(k, span_end + 1):
        starts.append(pos)
        pos += len(code[ln]) + 1
    lit_segs = []
    for li, ln in enumerate(range(k, span_end + 1)):
        for a, b in lit_lines.get(ln, []):
            lit_segs.append((starts[li] + a, starts[li] + b))

    def effective(segment, seg_start):
        chars = list(segment)
        for a, b in lit_segs:
            lo = max(a, seg_start)
            hi = min(b, seg_start + len(segment))
            if lo < hi:
                for j in range(lo - seg_start, hi - seg_start):
                    chars[j] = ' '
                chars[lo - seg_start] = '0'
        return ''.join(chars)

    base = m.end()
    for gm in SAME_LINE_GETTER.finditer(joined, base):
        prefix = joined[base:gm.start()]
        paren = bracket = brace = 0
        eq = None
        bad = False
        for idx, ch in enumerate(prefix):
            if ch == '(':
                paren += 1
            elif ch == ')':
                paren -= 1
            elif ch == '[':
                bracket += 1
            elif ch == ']':
                bracket -= 1
            elif ch == '{':
                brace += 1
            elif ch == '}':
                brace -= 1
            elif ch == '=' and eq is None and paren == 0 and bracket == 0 and brace == 0:
                nxt = prefix[idx + 1] if idx + 1 < len(prefix) else ''
                prv = prefix[idx - 1] if idx > 0 else ''
                if nxt != '=' and prv not in '=!<>':
                    eq = idx
            if paren < 0 or bracket < 0 or brace < 0:
                bad = True
                break
        if bad or paren != 0 or bracket != 0 or brace != 0:
            continue
        if eq is not None:
            init_expr = effective(prefix[eq + 1:], base + eq + 1).strip()
            if not init_expr:
                continue
            if CONT_END.search(init_expr):
                continue
            if init_expr.endswith('!') and not init_expr.endswith('!!'):
                continue
            if re.search(r'\b(?:if|while)\s*\([^()]*\)$', init_expr):
                continue
        line_idx = joined.count('\n', 0, gm.start())
        col = gm.start() - (joined.rfind('\n', 0, gm.start()) + 1)
        return (k + line_idx, col, min(fun_body_end(code, k), body_end))
    return None


def initializer_span(code, ln, body_end):
    """Last line (inclusive) of the initializer starting at property line ln."""
    brace = paren = bracket = 0
    k = ln
    end = ln
    while k <= body_end:
        line = code[k]
        brace += line.count('{') - line.count('}')
        paren += line.count('(') - line.count(')')
        bracket += line.count('[') - line.count(']')
        end = k
        if brace <= 0 and paren <= 0 and bracket <= 0:
            nxt = k + 1
            while nxt <= body_end and code[nxt].strip() == '':
                nxt += 1
            if nxt > body_end:
                break
            if is_member_start(code[nxt]):
                # Include blanked literal/comment lines up to the member.
                end = max(end, nxt - 1)
                break
            if CONT_END.search(line.strip()) or CONT_NEXT.match(code[nxt]):
                k = nxt
                continue
            break
        k += 1
    return end


def fun_body_end(lines, i):
    """Last line of the function declared at span line i (block or expression)."""
    paren = 0
    brace = 0
    seen_brace = False
    seen_eq = False
    j = i
    while j < len(lines):
        line = lines[j]
        for ch in line:
            if ch == '(':
                paren += 1
            elif ch == ')':
                paren -= 1
            elif paren == 0 and ch == '{' and not seen_eq:
                seen_brace = True
            elif paren == 0 and ch == '=' and not seen_brace:
                seen_eq = True
        brace += line.count('{') - line.count('}')
        if seen_brace and brace <= 0:
            return j
        if seen_eq and brace <= 0 and paren <= 0:
            nxt = j + 1
            while nxt < len(lines) and lines[nxt].strip() == '':
                nxt += 1
            if nxt >= len(lines):
                return j
            if is_member_start(lines[nxt]):
                return j
            if CONT_END.search(line.strip()) or CONT_NEXT.match(lines[nxt]):
                j = nxt
                continue
            return j
        if not seen_brace and not seen_eq and j > i and paren <= 0 and is_member_start(line):
            return j - 1
        j += 1
    return len(lines) - 1


def fun_ranges_in_span(lines):
    """Line ranges of function declarations inside an initializer span.

    Reads inside these ranges are deferred (callbacks, overrides, local
    functions) and do not happen while the initializer itself evaluates.
    """
    ranges = []
    i = 0
    while i < len(lines):
        if FUN_DECL_IN_SPAN.search(lines[i]):
            end = fun_body_end(lines, i)
            ranges.append((i, end))
            i = end + 1
        else:
            i += 1
    return ranges


def _span_immediate_search(code, ln, end, pattern, use_ref_counts, blank_from=None):
    """True if pattern matches in span ln..end at construction-immediate depth.

    A match counts when it is not inside a nested function body and either
    sits at brace depth 0 (direct argument/operand) or every enclosing
    brace block executes immediately (eager flow, scope function, control
    block, object creation). Matches inside stored lambdas are deferred.
    blank_from=(rel_line, col) blanks the reader's own same-line getter
    segment (from the accessor to the span end): a getter body is not an
    initializer read and counts only when the property is read during
    construction, via the getter closure.
    """
    lines = list(code[ln:end + 1])
    m0 = PROP.match(lines[0])
    if m0:
        g = 1 if m0.group(1) else 2
        a, b = m0.span(g)
        lines[0] = lines[0][:a] + ' ' * (b - a) + lines[0][b:]
    if blank_from is not None:
        rel_line, col = blank_from
        if 0 <= rel_line < len(lines):
            lines[rel_line] = lines[rel_line][:col] + ' ' * (len(lines[rel_line]) - col)
            for i in range(rel_line + 1, len(lines)):
                lines[i] = ' ' * len(lines[i])
    text = '\n'.join(lines)
    fun_ranges = fun_ranges_in_span(lines)

    def in_fun_range(idx):
        return any(a <= idx <= b for a, b in fun_ranges)

    # Brace-block immediacy stack, advanced lazily to each match position.
    stack = []
    pos = 0
    seg_start = 0

    def advance(to):
        nonlocal pos, seg_start
        while pos < to:
            ch = text[pos]
            if ch == '{':
                segment = text[seg_start:pos]
                stack.append(bool(IMMEDIATE_KW.search(segment)))
                seg_start = pos + 1
            elif ch == '}':
                if stack:
                    stack.pop()
                seg_start = pos + 1
            elif ch in '\n;':
                seg_start = pos + 1
            pos += 1

    for m in pattern.finditer(text):
        if use_ref_counts and not ref_counts(text, m):
            continue
        idx = text.count('\n', 0, m.start())
        if in_fun_range(idx):
            continue
        advance(m.start())
        if not stack or all(stack):
            return True
    return False


def span_reads(code, ln, end, reader_name, other_name, blank_from=None):
    """True if the initializer span ln..end reads other_name during construction."""
    return _span_immediate_search(
        code, ln, end, ref_pattern(other_name), True, blank_from
    )


def span_calls_fun(code, ln, end, fun_name, blank_from=None):
    """True if the initializer span ln..end calls fun_name during construction.

    Only bare, this. or this?. calls count (other.fun() does not), at the
    same construction-immediate depth as span_reads.
    """
    pattern = re.compile(
        r'(?:this(?:@(?:\w+|`[^`]+`))?(?:\.|\?\.)|(?<![\w.]))'
        + re.escape(fun_name) + r'\s*\('
    )
    return _span_immediate_search(code, ln, end, pattern, False, blank_from)


def span_is_eager(span_text):
    """True if an initializer span launches construction-time flow work.

    EAGER keywords anywhere in the span count. stateIn and shareIn count
    only when their own call arguments carry SharingStarted.Eagerly —
    Lazily and WhileSubscribed start collection after construction (or
    on first subscription), so a stateIn/shareIn span without Eagerly in
    its argument list is not an eager root.
    """
    if EAGER.search(span_text):
        return True
    for m in list(SHARE_IN.finditer(span_text)) + list(STATE_IN.finditer(span_text)):
        open_idx = span_text.find('(', m.end())
        if open_idx == -1:
            continue
        depth = 0
        for i in range(open_idx, len(span_text)):
            ch = span_text[i]
            if ch == '(':
                depth += 1
            elif ch == ')':
                depth -= 1
                if depth == 0:
                    if EAGERLY.search(span_text[open_idx:i]):
                        return True
                    break
    return False


def audit_body(path, code, bodies, decl, s, e, add_flag, lit_lines):
    nested = nested_ranges(code, bodies, s, e)

    def in_nested(k):
        return any(a <= k <= b for a, b in nested)

    depth = 0
    props_raw = []
    inits = []
    funs = {}
    getters = {}
    getter_decl = {}
    getter_start = {}  # name -> (line, col) of an in-span accessor
    getter_seg_owner = {}  # line -> getter name whose segment covers it
    getter_seg_col = {}  # accessor start line -> accessor column
    cur = None
    cur_prop = None
    for k in range(s, e + 1):
        line = code[k]
        if depth == 1 and not in_nested(k):
            m = PROP.match(line)
            if m:
                name = m.group(1) or m.group(2)
                if has_initializer(code, k, m, e):
                    props_raw.append((name, k))
                cur_prop = name
                gacc = find_getter_accessor(code, k, m, e, lit_lines)
                if gacc is not None:
                    sline, scol, gend = gacc
                    getters[name] = set(range(k, gend + 1))
                    getter_decl[name] = k
                    getter_start[name] = (sline, scol)
                    getter_seg_col[sline] = scol
                    for gl in range(sline, gend + 1):
                        getter_seg_owner[gl] = name
                cur = None
            elif INIT.match(line):
                inits.append(k)
                cur = None
                cur_prop = None
            elif GETTER_BODY.match(line) and cur_prop is not None:
                gend = min(fun_body_end(code, k), e)
                getters[cur_prop] = set(range(k, gend + 1))
                getter_decl[cur_prop] = k
                cur = None
            elif ACCESSOR_LINE.match(line):
                # Setter or bodiless getter: part of cur_prop's accessor
                # group. Setter bodies are not closure targets.
                cur = None
            else:
                fm = FUN.match(line)
                if fm:
                    cur = fm.group(1) or fm.group(2)
                    funs[cur] = [k]
                    cur_prop = None
                elif is_member_start(line):
                    cur = None
                    cur_prop = None
                # Other depth-1 lines (blanks, annotations, declaration
                # continuations) belong to the previous member and keep
                # the accessor association alive.
        if cur is not None and k > funs[cur][0]:
            funs[cur].append(k)
        depth += line.count('{') - line.count('}')
    if not props_raw:
        return

    def seg_line(k, included_getters, base=None):
        """Line k with same-line getter segments blanked appropriately.

        A getter segment is invisible until its getter is included in the
        reachable set (its body is not an initializer read); once included,
        only the pre-accessor prefix of its start line stays blanked, so
        initializer reads on that line do not masquerade as getter reads.
        """
        owner = getter_seg_owner.get(k)
        line = code[k] if base is None else base
        if owner is None:
            return line
        if owner in included_getters:
            if k in getter_seg_col:
                col = getter_seg_col[k]
                return ' ' * col + line[col:]
            return line
        if k in getter_seg_col:
            col = getter_seg_col[k]
            return line[:col] + ' ' * (len(line) - col)
        return ' ' * len(line)

    # Full initializer spans; eager when a flow keyword appears in the span
    # (a same-line getter's body does not make the span eager).
    props = []
    for name, ln in props_raw:
        end = initializer_span(code, ln, e)
        span_text = '\n'.join(seg_line(k, set()) for k in range(ln, end + 1))
        props.append((name, ln, end, span_is_eager(span_text), span_text))

    init_lines = set()
    for istart in inits:
        d = 0
        k = istart
        while k <= e:
            init_lines.add(k)
            d += code[k].count('{') - code[k].count('}')
            if k > istart and d <= 0:
                break
            k += 1

    # Blank each eager property's declared name on its declaration line so a
    # property never "references itself" merely by being declared; genuine
    # reads in its span (e.g. a capturing lambda) still count.
    decl_blank = {}
    for name, ln, end, eager, _ in props:
        if not eager:
            continue
        m = PROP.match(code[ln])
        if m:
            g = 1 if m.group(1) else 2
            a, b = m.span(g)
            decl_blank[ln] = code[ln][:a] + ' ' * (b - a) + code[ln][b:]

    def text_of(line_set, included_getters):
        return '\n'.join(
            seg_line(k, included_getters, decl_blank.get(k, code[k]))
            for k in sorted(line_set)
        )

    def closure(root_lines, seed_getters=()):
        reach = set(root_lines)
        # Getters whose bodies are the closure root start included, so
        # their segment text is visible; other same-line getter segments
        # stay blanked until a read of the property includes them.
        included_getters = set(seed_getters)
        while True:
            txt = text_of(reach, included_getters)
            added = False
            for fn, body in funs.items():
                if body and body[0] not in reach and re.search(r'\b' + re.escape(fn) + r'\s*\(', txt):
                    reach.update(body)
                    added = True
            # A bare/this. read of a property with a custom getter invokes
            # the getter during construction, so its body joins the
            # reachable set (transitively, like called functions).
            for gname, glines in getters.items():
                if gname not in included_getters and find_ref(gname, txt):
                    reach.update(glines)
                    included_getters.add(gname)
                    added = True
            if not added:
                return txt

    eager_lines = set()
    for name, ln, end, eager, _ in props:
        if eager:
            eager_lines.update(range(ln, end + 1))
    rtxt = closure(init_lines | eager_lines)

    # Rule 1: property declared after the first init block, read by
    # construction-reachable code.
    if inits:
        first_root = min(inits)
        for name, ln, end, eager, _ in props:
            if ln > first_root and find_ref(name, rtxt):
                add_flag(ln + 1, name, f'init@{first_root + 1}')

    # Rule 1b: property at/after an eager initializer whose transitive
    # closure reads it (covers classes with no init block).
    eager_roots = [(ln, end) for name, ln, end, eager, _ in props if eager]
    if eager_roots:
        root_texts = [
            (rln, closure(set(range(rln, rend + 1)))) for rln, rend in eager_roots
        ]
        for name, ln, end, eager, _ in props:
            for rln, txt in root_texts:
                if rln <= ln and find_ref(name, txt):
                    add_flag(ln + 1, name, f'eager@{rln + 1}')
                    break

    # Rule 2: initializer span reads a property declared later, directly
    # or through a custom getter the span invokes (the getter's transitive
    # reads — through further getters and called functions — then happen
    # while the span evaluates). The reader itself also counts as a victim
    # when the invoked getter reads it back, or when a function the span
    # calls reads it back through its transitive closure: the getter or
    # function then observes the reader before its own initializer has
    # finished (self-cycle). The reader's own same-line getter segment is
    # blanked for span reads: its body is not an initializer read.
    getter_victims = {}

    def victims_of(gname):
        if gname not in getter_victims:
            gtxt = closure(set(getters[gname]), seed_getters={gname})
            getter_victims[gname] = [
                (vname, vln) for vname, vln, vend, veager, _ in props
                if find_ref(vname, gtxt)
            ]
        return getter_victims[gname]

    for name, ln, end, eager, span_text in props:
        gstart = getter_start.get(name)
        blank_from = (gstart[0] - ln, gstart[1]) if gstart else None
        for other, oln, oend, oeager, _ in props:
            if oln > ln and span_reads(code, ln, end, name, other, blank_from):
                add_flag(ln + 1, f'{name} reads later {other}', f'later@{oln + 1}')
        for gname in getters:
            if gname == name or not span_reads(code, ln, end, name, gname, blank_from):
                continue
            for vname, vln in victims_of(gname):
                if vln > ln or vname == name:
                    add_flag(
                        ln + 1,
                        f'{name} reads later {vname}',
                        f'later@{vln + 1} via getter {gname}@{getter_decl[gname] + 1}',
                    )
        # Fun-mediated self-cycle: the span calls a class function whose
        # transitive closure reads the reader itself, so the function
        # observes the reader before its initializer has finished.
        for fname, fbody in funs.items():
            if not fbody or not span_calls_fun(code, ln, end, fname, blank_from):
                continue
            if find_ref(name, closure(set(fbody))):
                add_flag(
                    ln + 1,
                    f'{name} reads later {name}',
                    f'later@{ln + 1} via fun {fname}@{fbody[0] + 1}',
                )


def audit_file(path):
    raw = open(path, errors='ignore').read()
    sanitized, literal_spans = sanitize(raw)
    code = sanitized.split('\n')
    lit_lines = literal_lines(sanitized, literal_spans)
    flags = []
    seen = set()

    def add_flag(line, name, info):
        key = (line, name)
        if key not in seen:
            seen.add(key)
            flags.append((path, line, name, info))

    bodies = find_bodies(code)
    for decl, s, e in bodies:
        audit_body(path, code, bodies, decl, s, e, add_flag, lit_lines)
    return flags


def load_allowlist(path):
    """Return list of (path_suffix, line_or_None, property, justification)."""
    entries = []
    if not path or not os.path.exists(path):
        return entries
    for raw in open(path, errors='ignore'):
        line = raw.strip()
        if not line or line.startswith('#'):
            continue
        code, _, justification = line.partition('#')
        parts = code.split()
        if len(parts) < 2:
            continue
        loc, prop = parts[0], parts[1]
        path_suffix, _, lineno = loc.rpartition(':')
        entries.append((
            path_suffix or loc,
            int(lineno) if lineno.isdigit() else None,
            prop,
            justification.strip(),
        ))
    return entries


def is_allowlisted(flag, entries):
    path, line, name, _ = flag
    prop = name.split()[-1]  # 'x reads later y' -> y; plain name -> itself
    norm = path.replace(os.sep, '/')
    for suffix, lineno, aprop, justification in entries:
        if aprop == prop and norm.endswith(suffix.replace(os.sep, '/')):
            return (lineno, justification)
    return None


def collect_files(args):
    files = []
    for arg in args:
        if os.path.isdir(arg):
            files += sorted(glob.glob(os.path.join(arg, '**', '*.kt'), recursive=True))
        elif os.path.isfile(arg):
            files.append(arg)
        else:
            files += sorted(glob.glob(arg, recursive=True))
    return files


def main(argv):
    allowlist_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'init-order-allowlist.txt')
    sources = []
    i = 1
    while i < len(argv):
        if argv[i] == '--allowlist' and i + 1 < len(argv):
            allowlist_path = argv[i + 1]
            i += 2
        else:
            sources.append(argv[i])
            i += 1
    if not sources:
        sources = ['app/src/main/java']

    entries = load_allowlist(allowlist_path)
    files = collect_files(sources)
    if not files:
        print(f'check-init-order: no .kt files found under {sources}', file=sys.stderr)
        return 2

    flags = []
    for f in files:
        flags += audit_file(f)

    blocking = []
    suppressed = []
    for flag in flags:
        hit = is_allowlisted(flag, entries)
        if hit is None:
            blocking.append(flag)
        else:
            suppressed.append((flag, hit))

    for (p, l, n, i2), (lineno, justification) in suppressed:
        drift = '' if lineno in (None, l) else f' (allowlist line {lineno} drifted)'
        print(f'ALLOWLISTED {p}:{l} {n} ({i2}){drift} — {justification}')
    for p, l, n, i2 in blocking:
        print(f'{p}:{l} {n} ({i2})')
    print(f'FLAGS: {len(blocking)} blocking, {len(suppressed)} allowlisted, {len(files)} files scanned')
    return 1 if blocking else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
