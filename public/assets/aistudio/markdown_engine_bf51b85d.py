import html
import re

from markdown_it import MarkdownIt
from pygments import highlight
from pygments.formatters import HtmlFormatter
from pygments.lexers import get_lexer_by_name

ARABIC_CHAR_RE = re.compile(r"[\u0600-\u06FF\u0750-\u077F\u08A0-\u08FF]")
LATIN_CHAR_RE = re.compile(r"[A-Za-z]")
FIRST_STRONG_AR_RE = re.compile(r"^[\s\d\W_]*[\u0600-\u06FF\u0750-\u077F\u08A0-\u08FF]")
FIRST_STRONG_LAT_RE = re.compile(r"^[\s\d\W_]*[A-Za-z]")
BLOCK_TAG_RE = re.compile(r"<(p|h[1-6]|li|blockquote|td|th)(\s[^>]*)?>", re.IGNORECASE)
CODE_OR_MATH_RE = re.compile(
    r"(```[\s\S]*?```|~~~[\s\S]*?~~~|`[^`\n]+`|\$\$\s*\n([\s\S]*?)\n\s*\$\$|(?<!\$)\$(?!\$)([^$\n]+?)(?<!\$)\$(?!\$))"
)
ALERT_RE = re.compile(
    r'<blockquote>\s*<p dir="(?:rtl|ltr|auto)">\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\]\s*(?:<br\s*/?>)?\s*([\s\S]*?)</blockquote>',
    re.IGNORECASE,
)


def _detect_dir(text):
    sample = re.sub(r"<[^>]+>", "", str(text or ""))
    sample = html.unescape(sample).strip()
    if not sample:
        return "auto"
    if FIRST_STRONG_AR_RE.match(sample):
        return "rtl"
    if FIRST_STRONG_LAT_RE.match(sample):
        ar_count = len(ARABIC_CHAR_RE.findall(sample))
        lat_count = len(LATIN_CHAR_RE.findall(sample))
        if ar_count > lat_count * 1.4 and ar_count >= 4:
            return "rtl"
        return "ltr"
    ar_count = len(ARABIC_CHAR_RE.findall(sample))
    lat_count = len(LATIN_CHAR_RE.findall(sample))
    if ar_count > 0 and ar_count >= lat_count:
        return "rtl"
    return "ltr"


def _is_mostly_arabic(text):
    ar_count = len(ARABIC_CHAR_RE.findall(text))
    lat_count = len(LATIN_CHAR_RE.findall(text))
    return ar_count >= 3 and ar_count > lat_count


def _build_fence_html(code_text, info_string):
    lang = (info_string or "").strip().split()[0] if info_string else ""
    is_arabic = _is_mostly_arabic(code_text)
    if is_arabic:
        rendered_code = html.escape(code_text)
        pre_cls = "aifr-code-pre rtl-text-block"
        pre_dir = "rtl"
        display_lang = html.escape(lang or "Text")
    else:
        display_lang = html.escape(lang or "Code")
        pre_cls = "aifr-code-pre mono-pygments"
        pre_dir = "ltr"
        if len(code_text) > 150000:
            rendered_code = html.escape(code_text)
        else:
            try:
                lexer = get_lexer_by_name(lang) if lang else None
                if lexer is not None:
                    rendered_code = highlight(code_text, lexer, HtmlFormatter(nowrap=True))
                else:
                    rendered_code = html.escape(code_text)
            except Exception:
                rendered_code = html.escape(code_text)

    data_lang = html.escape(lang, quote=True)
    data_ar = "1" if is_arabic else "0"
    return (
        f'<div class="aifr-code-container server-code" dir="ltr" '
        f'data-lang="{data_lang}" data-arabic="{data_ar}">'
        f'<div class="aifr-code-header"><span class="aifr-code-title">{display_lang}</span>'
        f'<div class="aifr-code-actions"></div></div>'
        f'<pre class="{pre_cls}" dir="{pre_dir}"><code>{rendered_code}</code></pre>'
        f"</div>"
    )


def _create_md_instance():
    md = MarkdownIt("commonmark", {"html": False, "breaks": True, "linkify": False})
    md.enable("table")
    md.enable("strikethrough")

    def fence_rule(tokens, idx, options, env):
        tok = tokens[idx]
        return _build_fence_html(tok.content.rstrip("\n"), tok.info)

    def code_inline_rule(tokens, idx, options, env):
        return f'<span class="inline-code" dir="ltr">{html.escape(tokens[idx].content)}</span>'

    def image_rule(tokens, idx, options, env):
        alt = html.escape(tokens[idx].content or "[Image]")
        return f'<span class="inline-code">{alt}</span>'

    md.renderer.rules["fence"] = fence_rule
    md.renderer.rules["code_block"] = lambda tokens, idx, options, env: _build_fence_html(
        tokens[idx].content.rstrip("\n"), ""
    )
    md.renderer.rules["code_inline"] = code_inline_rule
    md.renderer.rules["image"] = image_rule
    return md


_MD = _create_md_instance()


def _inject_block_directions(rendered_html):
    protected = []

    def hide_code(match):
        protected.append(match.group(0))
        return f"\x00CODEBLOCK{len(protected) - 1}\x00"

    temp = re.sub(
        r'<div class="aifr-code-container server-code"[\s\S]*?</pre></div>',
        hide_code,
        rendered_html,
    )

    def add_dir(match):
        tag = match.group(1)
        attrs = match.group(2) or ""
        if "dir=" in attrs.lower():
            return match.group(0)
        end_pos = match.end()
        next_chunk = temp[end_pos : end_pos + 320]
        stop_pos = next_chunk.find(f"</{tag}>")
        inner = next_chunk[:stop_pos] if stop_pos != -1 else next_chunk
        direction = _detect_dir(inner)
        return f'<{tag}{attrs} dir="{direction}">'

    temp = BLOCK_TAG_RE.sub(add_dir, temp)
    temp = temp.replace("<table>", '<div class="aifr-table-container"><table>')
    temp = temp.replace("</table>", "</table></div>")

    def convert_alert(match):
        kind = match.group(1).upper()
        body = match.group(2)
        direction = _detect_dir(body)
        return (
            f'<div class="markdown-alert" dir="{direction}">'
            f'<div class="markdown-alert-header">{kind.title()}</div>'
            f'<p dir="{direction}">{body}</div>'
        )

    temp = ALERT_RE.sub(convert_alert, temp)

    for idx, block in enumerate(protected):
        temp = temp.replace(f"\x00CODEBLOCK{idx}\x00", block)
    return temp


def _apply_math(raw_text):
    math_slots = []

    def replacer(match):
        block_math = match.group(2)
        inline_math = match.group(3)
        if block_math is not None:
            content = html.escape(block_math.strip())
            token = f"@@AIFRMATHSLOT{len(math_slots)}@@"
            math_slots.append(f'<div class="aifr-math-block" dir="ltr">{content}</div>')
            return f"\n\n{token}\n\n"
        if inline_math is not None:
            content = html.escape(inline_math)
            token = f"@@AIFRMATHSLOT{len(math_slots)}@@"
            math_slots.append(f'<span class="aifr-math-inline" dir="ltr">{content}</span>')
            return token
        return match.group(0)

    return CODE_OR_MATH_RE.sub(replacer, raw_text), math_slots


def render_markdown(raw_text):
    text = str(raw_text or "").replace("\r\n", "\n")
    if not text.strip():
        return ""
    prepped, math_slots = _apply_math(text)
    rendered = _MD.render(prepped)
    rendered = _inject_block_directions(rendered)
    for idx, snippet in enumerate(math_slots):
        rendered = rendered.replace(f"@@AIFRMATHSLOT{idx}@@", snippet)
    return rendered


def render_markdown_batch(texts):
    return [render_markdown(t) for t in texts]
