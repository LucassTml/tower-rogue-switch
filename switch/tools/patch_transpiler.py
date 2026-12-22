#!/usr/bin/env python3
"""Changes the C++ that Clearwing's transpiler writes: class initialisers run once and are safe between threads,
and the description of a method's frame is a constant instead of being built on every call.

usage: patch_transpiler.py <clearwing-vm>"""
import sys
from pathlib import Path

p = Path(sys.argv[1]) / "transpiler/src/com/thelogicmaster/clearwing/BytecodeClass.java"
s = p.read_text()
if "ClinitGuard" not in s:
    a = '''		builder.append("\\tstatic bool initialized;\\n");
		builder.append("\\tif (initialized) return;\\n");
		builder.append("\\tinitialized = true;\\n");
'''
    assert a in s
    s = s.replace(a, '''		builder.append("\\tstatic bool started;\\n\\tClinitGuard clinitGuard{ ctx, started, initialized_").append(qualifiedName).append(" };\\n");
		builder.append("\\tif (!clinitGuard.run) return;\\n");
''')
    a = 'builder.append("\\tFrameInfo frameInfo { ")'
    assert a in s
    s = s.replace(a, 'builder.append("\\tstatic constexpr FrameInfo frameInfo { ")')
    p.write_text(s)
