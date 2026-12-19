#!/usr/bin/env python3
"""Search and read the Stringers empirical research reports (zero login, no API key).

    python3 research.py grep "周卡 年卡 pricing"            # rank reports by the bilingual description index
    python3 research.py grep "hard paywall|freemium" --cat pricing --limit 5
    python3 research.py list                                # the 8 categories; add --cat verticals for titles
    python3 research.py read app-subscription-pricing       # key findings + section outline (Chinese)
    python3 research.py read app-subscription-pricing --lang en --section weekly
    python3 research.py read app-subscription-pricing --full

Index: https://stringers.io/research/index.tsv, cached at ~/.cache/stringers/research-index.tsv for
6 hours (reports for 24 hours). --refresh re-downloads; when offline the cached copy is used.
Standard library only.
"""
import argparse
import difflib
import math
import os
import re
import shutil
import ssl
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request

BASE = os.environ.get('STRINGERS_RESEARCH_BASE', 'https://stringers.io').rstrip('/')
CACHE_DIR = os.environ.get('STRINGERS_CACHE_DIR') or os.path.join(os.path.expanduser('~'), '.cache', 'stringers')
INDEX_CACHE = os.path.join(CACHE_DIR, 'research-index.tsv')
INDEX_TTL = 6 * 3600
REPORT_TTL = 24 * 3600
USER_AGENT = 'stringers-skill-research (+https://stringers.io)'  # the CDN rejects the default Python-urllib agent

TITLE_FIELDS = ('slug', 'card_title', 'card_title_en')
CAT_FIELDS = ('cat', 'cat_en', 'sub', 'sub_en')
SEARCH_FIELDS = TITLE_FIELDS + CAT_FIELDS + ('description',)
W_TITLE, W_DESC, W_CAT, W_PARTIAL = 3.0, 1.0, 0.5, 0.4
CJK = r'\u3400-\u9fff'


def die(message, code=2):
    print('research.py: ' + message, file=sys.stderr)
    sys.exit(code)


# ---------------------------------------------------------------- download + cache

def download(url):
    req = urllib.request.Request(url, headers={'User-Agent': USER_AGENT})
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            return resp.read().decode('utf-8')
    except urllib.error.URLError as exc:
        curl = shutil.which('curl')
        if not curl or not isinstance(getattr(exc, 'reason', None), ssl.SSLError):
            raise
        # a Python build without CA certificates (python.org macOS installers): let curl do TLS
        out = subprocess.run([curl, '-fsSL', '--max-time', '20', '-A', USER_AGENT, url], capture_output=True)
        if out.returncode != 0:
            raise
        return out.stdout.decode('utf-8')


def cached_fetch(url, path, ttl, refresh=False):
    """Fresh cache -> cache; otherwise download; if the download fails, fall back to a stale cache."""
    age = time.time() - os.path.getmtime(path) if os.path.isfile(path) else None
    if age is not None and age < ttl and not refresh:
        with open(path, encoding='utf-8') as f:
            return f.read()
    try:
        text = download(url)
    except Exception as exc:
        if isinstance(exc, urllib.error.HTTPError) and exc.code == 404:
            die('not found: %s' % url)
        if age is None:
            die('cannot download %s (%s) and there is no cached copy yet' % (url, exc))
        print('research.py: offline (%s) - using the copy cached %.1f h ago' % (exc, age / 3600), file=sys.stderr)
        with open(path, encoding='utf-8') as f:
            return f.read()
    os.makedirs(os.path.dirname(path), exist_ok=True)
    fd, tmp = tempfile.mkstemp(dir=os.path.dirname(path), suffix='.tmp')
    with os.fdopen(fd, 'w', encoding='utf-8') as f:
        f.write(text)
    os.replace(tmp, path)
    return text


def load_index(refresh=False):
    text = cached_fetch(BASE + '/research/index.tsv', INDEX_CACHE, INDEX_TTL, refresh)
    lines = [line for line in text.split('\n') if line.strip()]
    header = lines[0].split('\t')
    if 'slug' not in header:
        die('unexpected index format (no slug column) - retry with --refresh')
    rows = []
    for line in lines[1:]:
        row = dict(zip(header, line.split('\t')))
        if not row.get('description'):  # index published without the description column
            row['description'] = ' '.join(filter(None, (row.get('card_insight'), row.get('card_insight_en'))))
        rows.append(row)
    return rows


def filter_cat(rows, cat):
    if not cat:
        return rows
    needle = cat.lower()
    hits = [r for r in rows if any(needle in r.get(f, '').lower() for f in CAT_FIELDS)]
    if not hits:
        cats = sorted({'%s / %s' % (r.get('cat', ''), r.get('cat_en', '')) for r in rows})
        die('no category matches "%s". Categories: %s' % (cat, '; '.join(cats)))
    return hits


def urls(slug):
    return '%s/research/%s/' % (BASE, slug), '%s/en/research/%s/' % (BASE, slug)


# ---------------------------------------------------------------- grep

def split_terms(pattern):
    """Whitespace and top-level `|` both separate terms; `(a|b)` and `[a|b]` stay intact."""
    terms, buf, depth, escaped = [], '', 0, False
    for ch in pattern:
        if escaped:
            buf, escaped = buf + ch, False
        elif ch == '\\':
            buf, escaped = buf + ch, True
        elif ch in '([':
            buf, depth = buf + ch, depth + 1
        elif ch in ')]':
            buf, depth = buf + ch, max(0, depth - 1)
        elif depth == 0 and (ch == '|' or ch.isspace()):
            terms.append(buf)
            buf = ''
        else:
            buf += ch
    terms.append(buf)
    seen, out = set(), []
    for term in terms:
        if term and term.lower() not in seen:
            seen.add(term.lower())
            out.append(term)
    return out


def compile_term(term):
    if re.fullmatch(r'[A-Za-z0-9]+', term):
        # plain word: anchor its start ("ads" must not hit "downloads") and let a plural match the singular
        stem = term[:-1] + 's?' if len(term) > 3 and term[-1] in 'sS' else term
        return re.compile(r'(?<![A-Za-z0-9])' + stem, re.I)
    try:
        return re.compile(term, re.I)
    except re.error:
        return re.compile(re.escape(term), re.I)


def term_weight(rx, row):
    weight = 0.0
    if any(rx.search(row.get(f, '')) for f in TITLE_FIELDS) or rx.search(row.get('slug', '').replace('-', ' ')):
        weight += W_TITLE
    if rx.search(row.get('description', '')):
        weight += W_DESC
    if any(rx.search(row.get(f, '')) for f in CAT_FIELDS):
        weight += W_CAT
    if weight:  # tie-break: the report that says it more often wins
        weight += 0.1 * min(5, sum(len(rx.findall(row.get(f, ''))) for f in SEARCH_FIELDS))
    return weight


def cjk_pieces(term, rows):
    """Segment an unbroken CJK phrase by greedy longest match against the index text."""
    corpus = '\n'.join(row.get(f, '') for row in rows for f in SEARCH_FIELDS)
    pieces = []
    for run in re.findall('[%s]+' % CJK, term):
        i = 0
        while i < len(run) - 1:
            for size in range(min(6, len(run) - i), 1, -1):
                if run[i:i + size] in corpus:
                    pieces.append(run[i:i + size])
                    i += size
                    break
            else:
                i += 1
    return pieces


def search(rows, pattern):
    """Score = sum over terms of idf(term) x field weight (title/slug > description > category).

    Returns ([(row, score)], pieces): `pieces` lists the fragments used when an unbroken CJK
    phrase ("周卡年卡怎么定价") matched nothing as a whole and was segmented against the index.
    """
    scores = [0.0] * len(rows)
    queue = [(term, False) for term in split_terms(pattern)]
    pieces = []
    while queue:
        term, is_piece = queue.pop(0)
        weights = [term_weight(compile_term(term), row) for row in rows]
        df = sum(1 for w in weights if w)
        if not df:
            if not is_piece and re.search('[%s]{3,}' % CJK, term):
                found = cjk_pieces(term, rows)
                pieces += found
                queue += [(piece, True) for piece in found]
            continue
        idf = math.log(1 + len(rows) / df)
        for i, w in enumerate(weights):
            # a guessed fragment counts the same wherever it lands, and less than a real term
            scores[i] += idf * (W_PARTIAL * min(w, 1.0) if is_piece else w)
    ranked = sorted((i for i, s in enumerate(scores) if s > 0), key=lambda i: (-scores[i], i))
    return [(rows[i], scores[i]) for i in ranked], pieces


def cmd_grep(args):
    rows = filter_cat(load_index(args.refresh), args.cat)
    hits, pieces = search(rows, args.pattern)
    if not hits:
        print('No report matches "%s". Try 2-4 shorter keywords in Chinese or English '
              '(e.g. "周卡 年卡 pricing"), or run `list` to browse the categories.' % args.pattern)
        return 1
    shown = hits[:args.limit]
    print('%d of %d reports match "%s"%s - top %d:\n' % (
        len(hits), len(rows), args.pattern, ' in "%s"' % args.cat if args.cat else '', len(shown)))
    if pieces:
        print('(no report contains the whole phrase; matched its pieces: %s - '
              'space-separated keywords rank better)\n' % ' '.join(pieces))
    for n, (row, score) in enumerate(shown, 1):
        zh_url, en_url = urls(row['slug'])
        cat = ' / '.join(filter(None, (row.get('cat'), row.get('sub'), row.get('cat_en'), row.get('sub_en'))))
        print('%d. %s  [%s]  score %.1f' % (n, row['slug'], cat, score))
        print('   %s | %s' % (row.get('card_title', ''), row.get('card_title_en', '')))
        print('   %s' % row['description'])
        print('   zh: %s\n   en: %s\n' % (zh_url, en_url))
    print('Next: python3 %s read <slug> [--lang en] [--section <keyword>]  -> real figures, samples and method.'
          % os.path.basename(sys.argv[0]))
    return 0


# ---------------------------------------------------------------- list

def cmd_list(args):
    rows = load_index(args.refresh)
    if args.cat:
        hits = filter_cat(rows, args.cat)
        print('%d reports in "%s":\n' % (len(hits), args.cat))
        for row in hits:
            print('%s\n   %s | %s' % (row['slug'], row.get('card_title', ''), row.get('card_title_en', '')))
        return 0
    cats, subs = {}, {}
    for row in rows:
        cats.setdefault((row.get('cat', ''), row.get('cat_en', '')), []).append(row)
        if row.get('sub'):
            subs.setdefault((row.get('cat', ''), row['sub'], row.get('sub_en', '')), []).append(row)
    print('%d empirical research reports, %d categories (zh / en):\n' % (len(rows), len(cats)))
    for (cat, cat_en), items in cats.items():
        print('%-3d %s / %s' % (len(items), cat, cat_en))
        for (parent, sub, sub_en), sub_items in subs.items():
            if parent == cat:
                print('      %-2d %s / %s' % (len(sub_items), sub, sub_en))
    print('\nlist --cat <category>   -> every title + slug in one category (zh or en name, substring ok)')
    print('grep "<keywords>"       -> rank reports for a question')
    return 0


# ---------------------------------------------------------------- read

def split_frontmatter(text):
    meta = {}
    match = re.match(r'---\n(.*?)\n---\n', text, re.S)
    if match:
        for line in match.group(1).split('\n'):
            key, _, value = line.partition(':')
            meta[key.strip()] = value.strip().strip('"')
        text = text[match.end():]
    return meta, text


def headings(body):
    """[(line_no, level, title)] for ## .. #### headings (# is the report title)."""
    out = []
    for n, line in enumerate(body.split('\n')):
        match = re.match(r'(#{2,4}) +(.*)', line)
        if match:
            out.append((n, len(match.group(1)), match.group(2).strip()))
    return out


def section_span(heads, idx, total):
    start, level = heads[idx][0], heads[idx][1]
    for line_no, lvl, _title in heads[idx + 1:]:
        if lvl <= level:
            return start, line_no
    return start, total


def outline(heads):
    return '\n'.join('%s%s' % ('  ' * (lvl - 2), title) for _n, lvl, title in heads if lvl <= 3)


def cmd_read(args):
    slug = args.slug.strip().rstrip('/').split('/')[-1]  # a pasted report URL works too
    if not re.fullmatch(r'[a-z0-9][a-z0-9-]*', slug):
        die('invalid slug "%s" - run `grep` or `list --cat` to get one' % args.slug)
    known = [r['slug'] for r in load_index()]
    if slug not in known:
        close = difflib.get_close_matches(slug, known, n=3, cutoff=0.5)
        die('unknown slug "%s".%s Run `grep "<keywords>"` to find the right one.' % (
            slug, ' Did you mean: %s?' % ', '.join(close) if close else ''))
    prefix = '/en/research/' if args.lang == 'en' else '/research/'
    path = os.path.join(CACHE_DIR, 'research', args.lang, slug + '.md')
    meta, body = split_frontmatter(cached_fetch('%s%s%s/index.md' % (BASE, prefix, slug), path, REPORT_TTL, args.refresh))
    lines = body.split('\n')
    heads = headings(body)
    page = '%s%s%s/' % (BASE, prefix, slug)
    code = 0

    print('%s | %s | %s | %s' % (meta.get('report_no', slug), meta.get('category', ''),
                                 meta.get('published_at', ''), meta.get('source_basis', '')))
    if args.full:
        print(body.strip())
    elif args.outline:
        print(lines[0] if lines and lines[0].startswith('# ') else '# ' + meta.get('title', slug))
        print('\n' + outline(heads))
    elif args.section:
        rx = compile_term(args.section)
        matched = [i for i, h in enumerate(heads) if rx.search(h[2])]
        # chapter headings (## / ###) win over the many `#### Exhibit` captions
        picked = [i for i in matched if heads[i][1] <= 3] or matched
        note = ''
        if not picked:  # no heading matches: take the top-level section that mentions it most
            tops = [i for i, h in enumerate(heads) if h[1] == 2]
            counts = [(len(rx.findall('\n'.join(lines[slice(*section_span(heads, i, len(lines)))]))), -i) for i in tops]
            if counts and max(counts)[0] > 0:
                picked = [-max(counts)[1]]
                note = '(no heading matches "%s"; showing the section that mentions it most)\n' % args.section
        if not picked:
            print('No section mentions "%s". Sections:\n\n%s' % (args.section, outline(heads)))
            code = 1
        else:
            print(lines[0] + '\n' if lines and lines[0].startswith('# ') else '', end='')
            print(note, end='')
            covered = -1
            for i in picked:
                start, end = section_span(heads, i, len(lines))
                if start < covered:  # already printed as part of a parent section
                    continue
                covered = end
                print('\n'.join(lines[start:end]).strip() + '\n')
    else:  # default digest: intro + key-findings section, then the outline
        end = section_span(heads, 0, len(lines))[1] if heads else len(lines)
        print('\n'.join(lines[:end]).strip())
        rest = [h for h in heads[1:] if h[1] <= 3]
        if rest:
            print('\n---\nMore sections (read one with --section "<keyword>", everything with --full):\n')
            print(outline(rest))
    print('\n---\nWeb page with charts & screenshots (link this in your answer): %s' % page)
    other = urls(slug)[0 if args.lang == 'en' else 1]
    print('%s: %s' % ('中文版' if args.lang == 'en' else 'English', other))
    return code


def main():
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, 'reconfigure'):
            stream.reconfigure(encoding='utf-8', errors='replace')
    ap = argparse.ArgumentParser(
        description='Search and read the 84 Stringers empirical research reports (zero login).',
        epilog='Typical use: grep "<keywords>" -> read <slug> -> quote the figures and link the web page.')
    sub = ap.add_subparsers(dest='cmd')

    g = sub.add_parser('grep', help='rank reports by keyword / regex over title, slug, category and description')
    g.add_argument('pattern', help='regex ("周卡|年卡|pricing") or space-separated keywords, case-insensitive')
    g.add_argument('--cat', help='limit to a category or sub-category (zh or en, substring)')
    g.add_argument('--limit', type=int, default=10, help='max results (default 10)')
    g.set_defaults(func=cmd_grep)

    ls = sub.add_parser('list', help='category overview, or every report in --cat')
    ls.add_argument('--cat', help='category or sub-category (zh or en, substring)')
    ls.set_defaults(func=cmd_list)

    r = sub.add_parser('read', help='print a report: key findings + outline by default')
    r.add_argument('slug')
    r.add_argument('--lang', choices=('zh', 'en'), default='zh', help='report language (default zh)')
    r.add_argument('--section', help='only the section(s) whose heading matches this keyword / regex')
    r.add_argument('--full', action='store_true', help='the whole report (20-75 KB)')
    r.add_argument('--outline', action='store_true', help='only the section headings')
    r.set_defaults(func=cmd_read)

    for p in (g, ls, r):
        p.add_argument('--refresh', action='store_true', help='ignore the local cache and re-download')
    args = ap.parse_args()
    if not args.cmd:
        ap.print_help()
        return 2
    try:
        code = args.func(args)
        sys.stdout.flush()
        return code
    except BrokenPipeError:  # e.g. `research.py read <slug> --full | head`
        os.dup2(os.open(os.devnull, os.O_WRONLY), sys.stdout.fileno())
        return 0


if __name__ == '__main__':
    sys.exit(main())
