from pathlib import Path
import os
import re

ROOT = Path("frontend/src")
DOC = Path("frontend/docs/frontend-source-guide.md")
AREAS = {
    "views": "화면", "components": "화면 구성 요소", "layouts": "화면 배치",
    "services": "서버 요청 및 응답", "stores": "공유 상태", "composables": "재사용 상태 로직",
    "constants": "공통 상수", "content": "콘텐츠 데이터", "router": "화면 경로",
    "plugins": "앱 설정", "utils": "공통 도우미", "mocks": "예시 데이터",
    "styles": "화면 스타일", "locales": "언어별 문구", "assets": "이미지 및 정적 자산",
}
STYLE_GROUPS = [
    ("배치", r"display|position|grid|flex|align-|justify-|gap|inset|top|left|right|bottom|z-index|float"),
    ("크기와 여백", r"width|height|margin|padding|size|aspect-ratio|overflow|inline-size|block-size"),
    ("색상과 배경", r"color|background|fill|stroke|opacity|filter"),
    ("테두리와 그림자", r"border|outline|box-shadow|text-shadow"),
    ("글꼴과 텍스트", r"font|line-height|letter-spacing|text-|white-space|word-|line-clamp"),
    ("움직임", r"transition|animation|transform|translate|rotate|scale"),
    ("입력과 접근성", r"cursor|pointer-events|visibility|user-select|touch-action"),
]
def area(path):
    return AREAS.get(path.relative_to(ROOT).parts[0], "앱 시작 파일")
def style_groups(text):
    props = set(re.findall(r"(?:^|[;{])\s*([\w-]+)\s*:", text, re.M))
    return [label for label, pattern in STYLE_GROUPS
            if any(re.match(r"(?:" + pattern + r")", prop) for prop in props)]
def css_links(text):
    return re.findall(r'<style\b[^>]*\bsrc=["\']([^"\']+)["\']', text)
def exports(text):
    return re.findall(r"\bexport\s+(?:default\s+)?(?:async\s+)?(?:function|class|const|let)\s+(\w+)", text)
def functions(text):
    return re.findall(r"^(?:async\s+)?function\s+(\w+)\s*\(", text, re.M)
def selector_rules(text):
    result = []
    for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", text):
        selector = re.sub(r"/\*.*?\*/", "", selector, flags=re.S).strip()
        if not selector or selector.startswith("@"): continue
        props = re.findall(r"(?:^|;)\s*([\w-]+)\s*:\s*([^;]+)", body)
        if props: result.append((selector, props))
    return result
def relative(path):
    return path.relative_to(ROOT).as_posix()
def source_role(path, text):
    caption = re.search(r"^// 1\. (.+)$", text, re.M)
    return caption.group(1) if caption else f"{area(path)} · {path.stem}"
def api_calls(text):
    return list(dict.fromkeys((method.upper(), url) for method, _, url in re.findall(
        r"\bhttp\.(get|post|put|patch|delete)\(\s*(['`\"])(.*?)\2", text, re.S)))
def main():
    files = sorted(p for p in ROOT.rglob("*") if p.is_file())
    css = {p: p.read_text(encoding="utf-8-sig") for p in files if p.suffix == ".css"}
    classes = {}
    for p, text in css.items():
        for name in set(re.findall(r"\.([a-zA-Z_][\w-]*)", text)):
            classes.setdefault(name, set()).add(p)
    lines = ["# 프론트 소스 안내", "",
             "파일별 역할과 스타일 위치를 정리한 안내입니다. 번호는 읽는 순서입니다. "
             "Vue의 scoped 스타일은 해당 화면에만 적용됩니다. 동적 값은 차트와 좌표 등에 사용됩니다.", "",
             "## 화면과 코드", ""]
    for p in files:
        if p.suffix not in (".vue", ".js"): continue
        text = p.read_text(encoding="utf-8-sig")
        lines += [f"### `{relative(p)}`", "", f"1. **역할** {source_role(p, text)}"]
        names = exports(text) if p.suffix == ".js" else functions(text)
        lines.append("2. **주요 진입점** " + (", ".join(f"`{n}`" for n in dict.fromkeys(names)) if names else "템플릿 또는 선언 중심"))
        if p.suffix == ".vue":
            links = css_links(text)
            used = set()
            for link in links:
                target = (p.parent / link).resolve()
                if target.exists():
                    target = target.relative_to(ROOT.resolve())
                    used.add(ROOT / target)
            class_names = set(re.findall(r'class=["\']([^"\']+)["\']', text))
            class_names = {c for value in class_names for c in value.split()}
            shared = set().union(*(classes.get(c, set()) for c in class_names)) if class_names else set()
            shared -= used
            lines.append("3. **화면 CSS** " + (", ".join(f"`{relative(q)}`" for q in sorted(used)) or "별도 scoped 파일 없음"))
            for q in sorted(used):
                lines.append(f"   - `{q.name}` · " + (", ".join(style_groups(css.get(q, ""))) or "공통 설정"))
            if shared:
                lines.append("4. **공통 클래스가 정의된 CSS 후보** " + ", ".join(f"`{relative(q)}`" for q in sorted(shared)))
            if ":style=" in text:
                lines.append("5. **동적 스타일** 런타임 값에 따라 위치·크기·색상 등을 바인딩합니다.")
        else:
            lines.append("3. **CSS** 직접 적용 없음. 화면 또는 연결된 컴포넌트에서 표현합니다.")
            if relative(p).startswith("services/"):
                for method, url in api_calls(text):
                    lines.append(f"   - 서버 요청 `{method} {url}`")
        lines.append("")
    lines += ["## CSS 파일", "", "각 파일에서 정의한 선택자와 주요 속성을 읽는 안내입니다. "
              "반응형 규칙은 해당 파일의 미디어 쿼리에서 확인할 수 있습니다.", ""]
    for p, text in css.items():
        groups = style_groups(text)
        lines += [f"### `{relative(p)}`", "",
                  "1. **스타일 종류** " + (", ".join(groups) or "가져오기 및 공통 설정"),
                  "2. **적용 방식** " + ("Vue의 scoped 참조 또는 개별 참조" if ".css" in p.name and p.name not in ("index.css",) else "CSS 가져오기 및 공통 설정")]
        imports = re.findall(r"@import\s+['\"]([^'\"]+)", text)
        if imports: lines.append("3. **가져오는 CSS** " + ", ".join(f"`{v}`" for v in imports))
        rules = selector_rules(text)
        if rules:
            lines.append("")
            lines.append("선택자별 속성")
            lines.append("")
            for selector, props in rules:
                selector = " ".join(selector.split()).replace("`", "'")
                declarations = "; ".join(f"{key}: {' '.join(value.split())}" for key, value in props)
                lines.append(f"- `{selector}` · `{declarations}`")
        lines.append("")
    lines += ["## 데이터와 자산", "", "JSON 번역은 코드 주석을 지원하지 않아 언어별 파일을 아래에 기록합니다. "
              "이미지와 모델은 원본 자산이며 CSS는 사용하는 화면에서 적용합니다.", ""]
    for p in files:
        if p.suffix in (".vue", ".js", ".css"): continue
        lines.append(f"- `{relative(p)}` · {area(p)}")
    lines += ["", "## 소스 밖의 프론트 파일", "",
              "설정과 테스트는 화면 CSS를 직접 적용하지 않습니다. `public` 자산은 화면에서 참조합니다.", ""]
    frontend = ROOT.parent
    extra = []
    for directory, folders, filenames in os.walk(frontend):
        folders[:] = [name for name in folders if name not in ("src", "node_modules", "dist", "docs", ".git")]
        extra.extend(Path(directory) / name for name in filenames if not name.startswith(".env"))
    for p in sorted(extra):
        name = p.relative_to(frontend).as_posix()
        kind = ("테스트" if name.startswith("tests/") else "정적 자산" if name.startswith("public/")
                else "프로젝트 설정 또는 연동 문서")
        lines.append(f"- `{name}` · {kind}")
    DOC.parent.mkdir(parents=True, exist_ok=True)
    DOC.write_text("\n".join(lines) + "\n", encoding="utf-8")
if __name__ == "__main__":
    main()
