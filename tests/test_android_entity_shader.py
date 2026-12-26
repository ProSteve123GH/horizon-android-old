"""Machine-consumed WGSL contract for the Android fork's entity shader.

``crates/horizon-client-render/src/entity.wgsl`` is compiled as one WGSL
module (``Horizon entities``). If any ``out.<field>`` assignment in a function
returning ``Out`` names a field that is not declared in ``struct Out``, Naga
rejects the whole module and the game dies with a fatal wgpu error on every
backend. That happened when the 26.4.1 merge left a dead fork-only entry
point assigning ``glint_uv``/``tier`` after upstream had replaced them with
``uv_glint``/``flat_data``.

The tests below check the WGSL contract itself (declared fields versus
assigned fields, and the entry points upstream's renderer binds to), not
comments or formatting.
"""

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SHADER = ROOT / "crates/horizon-client-render/src/entity.wgsl"

STRUCT_OUT_RE = re.compile(r"struct\s+Out\s*\{")
ATTRIBUTE_RE = re.compile(r"@\w+(?:\([^()]*\))?")
FIELD_RE = re.compile(r"^\s*(\w+)\s*:")
FUNCTION_RE = re.compile(r"\bfn\s+(\w+)\s*\(")
RETURN_TYPE_RE = re.compile(r"\s*->\s*(\w+)\s*\{")
OUT_FIELD_RE = re.compile(r"\bout\.(\w+)")


def _strip_comment(line):
    return line.split("//", 1)[0]


def _matching(text, start, opening, closing):
    depth = 0
    for index in range(start, len(text)):
        if text[index] == opening:
            depth += 1
        elif text[index] == closing:
            depth -= 1
            if depth == 0:
                return index
    raise AssertionError(f"unbalanced {opening!r} in entity.wgsl")


def _struct_out_fields(text):
    match = STRUCT_OUT_RE.search(text)
    if match is None:
        raise AssertionError("entity.wgsl declares no `struct Out`")
    start = match.end() - 1
    body = text[start + 1:_matching(text, start, "{", "}")]
    fields = set()
    for line in body.splitlines():
        code = _strip_comment(line).strip()
        if not code:
            continue
        # Drop leading attributes (`@builtin(position)`, `@location(5)`,
        # `@interpolate(flat)`, ...) so the field name is what precedes `:`.
        while True:
            attribute = ATTRIBUTE_RE.match(code)
            if attribute is None:
                break
            code = code[attribute.end():].strip()
        field = FIELD_RE.match(code)
        if field is not None:
            fields.add(field.group(1))
    return fields


def _functions_returning(text, type_name):
    """Yield (name, start_offset, body) for WGSL functions returning ``type_name``."""
    result = []
    for match in FUNCTION_RE.finditer(text):
        open_paren = text.index("(", match.end() - 1)
        close_paren = _matching(text, open_paren, "(", ")")
        tail = RETURN_TYPE_RE.match(text, close_paren + 1)
        if tail is None or tail.group(1) != type_name:
            continue
        open_brace = tail.end() - 1
        close_brace = _matching(text, open_brace, "{", "}")
        result.append((match.group(1), open_brace + 1, text[open_brace + 1:close_brace]))
    return result


class EntityShaderContractTests(unittest.TestCase):
    def test_out_assignments_use_declared_fields_and_entry_points_exist(self):
        text = SHADER.read_text()
        declared = _struct_out_fields(text)
        self.assertTrue(declared, "struct Out declared no fields")

        missing = []
        checked_functions = []
        for name, body_start, body in _functions_returning(text, "Out"):
            checked_functions.append(name)
            first_line = text.count("\n", 0, body_start)
            for offset, line in enumerate(body.splitlines()):
                code = _strip_comment(line)
                for field in OUT_FIELD_RE.findall(code):
                    if field not in declared:
                        missing.append((first_line + offset + 1, field))

        self.assertIn("vs_entity", checked_functions)
        self.assertIn("vs_sky", checked_functions)
        self.assertEqual(
            missing,
            [],
            "entity.wgsl assigns undeclared `out.<field>` field(s) in a "
            "function returning Out: "
            + ", ".join(f"{field} at line {line}" for line, field in missing),
        )

        self.assertRegex(text, r"@vertex\s+fn\s+vs_sky\b")
        self.assertRegex(text, r"@vertex\s+fn\s+vs_entity\b")


if __name__ == "__main__":
    unittest.main()
