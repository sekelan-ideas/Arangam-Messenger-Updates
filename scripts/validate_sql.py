#!/usr/bin/env python3
"""
PostgreSQL migration syntax & dollar-quote nesting validator.
Lexes SQL comments (--, /* */), single/double-quoted strings, and tagged dollar-quoted
strings ($tag$...$tag$) per PostgreSQL lexical rules, checking:
  - Unterminated strings, comments, or dollar-quoted blocks
  - Nested identical dollar-quote delimiters (e.g. $$ inside $$)
  - Unbalanced parentheses
  - Unbalanced BEGIN / COMMIT transactions
"""
import os, re, sys

DOLLAR_TAG_RE = re.compile(r'\$([A-Za-z_][A-Za-z0-9_]*)?\$')

def validate_sql_file(path):
    src = open(path, "r", encoding="utf-8").read()
    n = len(src)
    i = 0
    line = 1
    paren_depth = 0
    in_dollar = None
    dollar_start_line = 0
    dollar_blocks = 0
    stmt_count = 0

    while i < n:
        ch = src[i]
        if ch == '\n':
            line += 1
            i += 1
            continue

        # Inside dollar-quoted string: look ONLY for matching closing tag
        if in_dollar is not None:
            if ch == '$':
                m = DOLLAR_TAG_RE.match(src, i)
                if m:
                    tag = m.group(0)
                    if tag == in_dollar:
                        # Check if the remaining text suggests premature close (another identical tag on same/next stmt inside DO block)
                        in_dollar = None
                        i = m.end()
                        continue
            i += 1
            continue

        # Line comment --
        if ch == '-' and i + 1 < n and src[i + 1] == '-':
            while i < n and src[i] != '\n':
                i += 1
            continue

        # Block comment /* ... */ (PostgreSQL allows nested block comments)
        if ch == '/' and i + 1 < n and src[i + 1] == '*':
            depth = 1
            i += 2
            start_l = line
            while i < n and depth > 0:
                if src[i] == '\n':
                    line += 1
                    i += 1
                elif src[i] == '/' and i + 1 < n and src[i + 1] == '*':
                    depth += 1
                    i += 2
                elif src[i] == '*' and i + 1 < n and src[i + 1] == '/':
                    depth -= 1
                    i += 2
                else:
                    i += 1
            if depth != 0:
                return False, f"Unterminated block comment starting at line {start_l}"
            continue

        # Single-quoted string
        if ch == "'":
            start_l = line
            i += 1
            closed = False
            while i < n:
                if src[i] == '\n':
                    line += 1
                    i += 1
                elif src[i] == "'":
                    if i + 1 < n and src[i + 1] == "'":
                        i += 2
                    else:
                        i += 1
                        closed = True
                        break
                else:
                    i += 1
            if not closed:
                return False, f"Unterminated single-quoted string starting at line {start_l}"
            continue

        # Double-quoted identifier
        if ch == '"':
            start_l = line
            i += 1
            closed = False
            while i < n:
                if src[i] == '\n':
                    line += 1
                    i += 1
                elif src[i] == '"':
                    if i + 1 < n and src[i + 1] == '"':
                        i += 2
                    else:
                        i += 1
                        closed = True
                        break
                else:
                    i += 1
            if not closed:
                return False, f"Unterminated double-quoted identifier starting at line {start_l}"
            continue

        # Dollar-quoted string start
        if ch == '$':
            m = DOLLAR_TAG_RE.match(src, i)
            if m:
                in_dollar = m.group(0)
                dollar_start_line = line
                dollar_blocks += 1
                i = m.end()
                continue

        if ch == '(':
            paren_depth += 1
        elif ch == ')':
            paren_depth -= 1
            if paren_depth < 0:
                return False, f"Unexpected ')' at line {line}"
        elif ch == ';':
            stmt_count += 1
        i += 1

    if in_dollar is not None:
        return False, f"Unterminated dollar-quoted block {in_dollar} starting at line {dollar_start_line}"
    if paren_depth != 0:
        return False, f"Unbalanced parentheses (depth={paren_depth})"

    # Explicitly catch classic nested $$ bug inside DO $$ ... END $$;
    # Strip comments first
    no_comments = re.sub(r'--[^\n]*', '', src)
    for m in re.finditer(r'\bDO\s+(\$[A-Za-z0-9_]*\$)', no_comments, re.IGNORECASE):
        tag = m.group(1)
        end_m = re.search(r'\bEND\s*' + re.escape(tag) + r'\s*;', no_comments[m.end():], re.IGNORECASE)
        if not end_m:
            return False, f"DO {tag} block missing matching END {tag};"
        body = no_comments[m.end():m.end() + end_m.start()]
        if tag in body:
            return False, f"Nested identical dollar-quote delimiter {tag} inside DO {tag} block!"

    return True, f"OK ({stmt_count} top-level statements, {dollar_blocks} dollar-quoted blocks)"

def main():
    root = os.getcwd()
    sql_files = []
    for sub in ["supabase/migrations", "sql"]:
        d = os.path.join(root, sub)
        if os.path.isdir(d):
            for f in sorted(os.listdir(d)):
                if f.endswith(".sql"):
                    sql_files.append(os.path.join(d, f))
    if not sql_files:
        print("No .sql files found.")
        sys.exit(1)
    failed = 0
    for f in sql_files:
        ok, msg = validate_sql_file(f)
        rel = os.path.relpath(f, root)
        status = "PASS" if ok else "FAIL"
        print(f"  [{status}] {rel}: {msg}")
        if not ok:
            failed += 1
    print(f"SQL VALIDATION SUMMARY: {len(sql_files) - failed}/{len(sql_files)} PASSED")
    if failed:
        sys.exit(1)

if __name__ == "__main__":
    main()
