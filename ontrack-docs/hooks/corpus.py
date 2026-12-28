"""
The documentation corpus (#2313): the markdown of every page, as mkdocs renders it, for the AI assistant
and the MCP server of Yontrack, which ship it in the backend image (/app/docs) and search and read it.

Written next to the site, in build/corpus/ (YONTRACK_DOCS_CORPUS to change it):

- pages/<path>  - the markdown of a page, macros resolved and snippets expanded, images reduced to
                  their alternative text
- index.json    - the version of the documentation and, for each page, its path, title and breadcrumb

The pages are those of the nav, and every generated page (content/generated/, but for the snippets,
which the pages include): the nav links only the index of each generated section, which links the rest.
A generated page outside the nav takes the breadcrumb of the index of its directory, the closest one in
the nav.

It runs after the macros plugin (on_page_markdown, priority -100), on the markdown the macros plugin
produced. The snippets are a Markdown extension, run when the markdown is converted, so after this
hook: they are expanded here.
"""

import json
import os
import re
import shutil

from mkdocs.plugins import event_priority

GENERATED = "content/generated/"
SNIPPETS = "content/generated/snippets/"

SNIPPET = re.compile(r'^(?P<indent>[ \t]*)--8<--[ \t]+"(?P<file>[^"]+)"[ \t]*$', re.MULTILINE)
# An image, with its optional attribute list: ![alt](src){ width="300" }
IMAGE = re.compile(r'!\[(?P<alt>[^\]]*)\]\([^)]*\)(\{[^}]*\})?')
H1 = re.compile(r'^#[ \t]+(?P<title>.+?)[ \t]*#*[ \t]*$', re.MULTILINE)

_nav = {}
_pages = {}


def _corpus_dir(config):
    custom = os.environ.get("YONTRACK_DOCS_CORPUS")
    if custom:
        return custom
    return os.path.join(os.path.dirname(config.config_file_path), "build", "corpus")


def on_pre_build(config):
    _nav.clear()
    _pages.clear()


def on_nav(nav, config, files):
    for page in nav.pages:
        breadcrumb = []
        parent = page.parent
        while parent is not None:
            if parent.title:
                breadcrumb.insert(0, parent.title)
            parent = parent.parent
        _nav[page.file.src_uri] = {"title": page.title, "breadcrumb": breadcrumb}
    return nav


def _snippets_base(config):
    options = config.mdx_configs.get("pymdownx.snippets", {})
    base = options.get("base_path", ".")
    if isinstance(base, (list, tuple)):
        base = base[0]
    return os.path.join(os.path.dirname(config.config_file_path), base)


def _expand_snippets(markdown, base):
    def replace(match):
        path = os.path.join(base, match.group("file"))
        if not os.path.isfile(path):
            # Like pymdownx.snippets: a missing snippet - the generated reference not written yet -
            # does not fail the build. docsCorpus checks that the reference is there.
            return match.group(0)
        with open(path, encoding="utf-8") as f:
            content = f.read().rstrip("\n")
        indent = match.group("indent")
        return "\n".join(indent + line if line else line for line in content.split("\n"))

    return SNIPPET.sub(replace, markdown)


def _title(markdown, src_uri):
    match = H1.search(markdown)
    if match:
        return match.group("title").strip()
    name = os.path.splitext(os.path.basename(src_uri))[0]
    return name.replace("-", " ").replace("_", " ").capitalize()


@event_priority(-100)
def on_page_markdown(markdown, page, config, files):
    src_uri = page.file.src_uri
    in_nav = src_uri in _nav
    generated = src_uri.startswith(GENERATED) and not src_uri.startswith(SNIPPETS)
    if in_nav or generated:
        text = _expand_snippets(markdown, _snippets_base(config))
        text = IMAGE.sub(lambda m: m.group("alt"), text)
        _pages[src_uri] = text
    return markdown


def _entry(src_uri, text):
    nav = _nav.get(src_uri)
    if nav is not None:
        return {"path": src_uri, "title": nav["title"] or _title(text, src_uri), "breadcrumb": nav["breadcrumb"]}
    # A generated page outside the nav: under the closest index of the nav
    directory = os.path.dirname(src_uri)
    breadcrumb = []
    while directory and directory + "/" != GENERATED:
        index = _nav.get(directory + "/index.md")
        if index is not None:
            breadcrumb = index["breadcrumb"] + [index["title"]]
            break
        directory = os.path.dirname(directory)
    return {"path": src_uri, "title": _title(text, src_uri), "breadcrumb": breadcrumb}


def on_post_build(config):
    root = _corpus_dir(config)
    if os.path.isdir(root):
        shutil.rmtree(root)
    pages_dir = os.path.join(root, "pages")
    entries = []
    for src_uri in sorted(_pages):
        text = _pages[src_uri]
        target = os.path.join(pages_dir, src_uri)
        os.makedirs(os.path.dirname(target), exist_ok=True)
        with open(target, "w", encoding="utf-8") as f:
            f.write(text)
        entries.append(_entry(src_uri, text))
    index = {
        "version": config.extra.get("yontrack_version", "dev"),
        "pages": entries,
    }
    with open(os.path.join(root, "index.json"), "w", encoding="utf-8") as f:
        json.dump(index, f, indent=2, ensure_ascii=False)
